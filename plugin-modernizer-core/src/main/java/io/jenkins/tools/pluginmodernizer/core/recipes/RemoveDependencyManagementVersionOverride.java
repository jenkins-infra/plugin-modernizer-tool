package io.jenkins.tools.pluginmodernizer.core.recipes;

import java.util.Comparator;
import java.util.List;
import java.util.Set;
import org.apache.maven.artifact.versioning.ComparableVersion;
import org.openrewrite.ExecutionContext;
import org.openrewrite.NlsRewrite;
import org.openrewrite.Preconditions;
import org.openrewrite.Recipe;
import org.openrewrite.TreeVisitor;
import org.openrewrite.maven.MavenDownloadingException;
import org.openrewrite.maven.MavenIsoVisitor;
import org.openrewrite.maven.internal.MavenPomDownloader;
import org.openrewrite.maven.tree.ManagedDependency;
import org.openrewrite.maven.tree.MavenResolutionResult;
import org.openrewrite.maven.tree.Pom;
import org.openrewrite.maven.tree.ResolvedPom;
import org.openrewrite.xml.AddToTagVisitor;
import org.openrewrite.xml.ChangeTagValueVisitor;
import org.openrewrite.xml.RemoveContentVisitor;
import org.openrewrite.xml.tree.Content;
import org.openrewrite.xml.tree.Xml;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Remove {@code dependencyManagement} entries that override the version of a Jenkins BOM.
 * Only entries also managed by an imported BOM or the parent are removed, others (like testcontainers) are kept.
 * Versions newer than the managed one, or that cannot be resolved, are kept too.
 * An entry without a version would still take precedence over the BOM, so the whole entry is removed. Entries with
 * other settings, like a scope or exclusions, are kept with the managed version.
 * <p>
 * {@link org.openrewrite.maven.RemoveRedundantDependencyVersions} only strips versions from
 * {@code dependencies}, leaving stale {@code dependencyManagement} overrides that prevent compilation.
 */
public class RemoveDependencyManagementVersionOverride extends Recipe {

    private static final Logger LOG = LoggerFactory.getLogger(RemoveDependencyManagementVersionOverride.class);

    @Override
    public @NlsRewrite.DisplayName String getDisplayName() {
        return "Remove dependencyManagement version overrides";
    }

    @Override
    public @NlsRewrite.Description String getDescription() {
        return "Remove dependencyManagement entries that override the Jenkins BOM with an older or equal version.";
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return Preconditions.check(new IsUsingBom(true), new RemoveDependencyManagementVersionOverrideVisitor());
    }

    private static class RemoveDependencyManagementVersionOverrideVisitor extends MavenIsoVisitor<ExecutionContext> {

        private static final Set<String> COORDINATES = Set.of("groupId", "artifactId", "version", "type", "classifier");

        /**
         * The pom resolved without its own managed dependencies, so only the imported BOMs and the parent manage
         * versions. Null if it cannot be resolved.
         */
        private ResolvedPom managedElsewhere;

        @Override
        public Xml.Document visitDocument(Xml.Document document, ExecutionContext ctx) {
            managedElsewhere = resolveWithoutOverrides(ctx);
            return super.visitDocument(document, ctx);
        }

        @Override
        public Xml.Tag visitTag(Xml.Tag tag, ExecutionContext ctx) {
            if (managedElsewhere != null
                    && isManagedDependencyTag()
                    && "dependency".equals(tag.getName())
                    && !isBomImport(tag)) {
                removeOverride(tag);
            }
            return super.visitTag(tag, ctx);
        }

        private void removeOverride(Xml.Tag tag) {
            ResolvedPom pom = getResolutionResult().getPom();
            String groupId = pom.getValue(tag.getChildValue("groupId").orElse(""));
            String artifactId = pom.getValue(tag.getChildValue("artifactId").orElse(""));
            String type = pom.getValue(tag.getChildValue("type").orElse("jar"));
            String classifier =
                    tag.getChildValue("classifier").map(pom::getValue).orElse(null);
            String managedVersion = managedElsewhere.getManagedVersion(groupId, artifactId, type, classifier);
            if (managedVersion == null) {
                LOG.debug(
                        "Keeping dependencyManagement entry of {}:{}, not managed by a BOM or the parent",
                        groupId,
                        artifactId);
                return;
            }
            Xml.Tag versionTag = tag.getChild("version").orElse(null);
            String version = versionTag == null
                    ? null
                    : pom.getValue(versionTag.getValue().orElse(""));
            if (versionTag != null && (version == null || version.contains("${"))) {
                LOG.debug(
                        "Keeping dependencyManagement entry of {}:{}, its version cannot be resolved",
                        groupId,
                        artifactId);
                return;
            }
            if (version != null
                    && new ComparableVersion(version).compareTo(new ComparableVersion(managedVersion)) > 0) {
                LOG.debug(
                        "Keeping dependencyManagement version {} of {}:{}, newer than managed version {}",
                        version,
                        groupId,
                        artifactId,
                        managedVersion);
                return;
            }
            if (hasOnlyCoordinates(tag)) {
                LOG.info("Removing dependencyManagement override for {}:{}", groupId, artifactId);
                Xml.Comment comment = getClosestComment(tag);
                doAfterVisit(new RemoveContentVisitor<>(tag, true, false));
                if (comment != null) {
                    doAfterVisit(new RemoveContentVisitor<>(comment, true, false));
                }
            } else {
                if (managedVersion.equals(version)) {
                    return;
                }
                LOG.info(
                        "Using managed version {} in dependencyManagement for {}:{}",
                        managedVersion,
                        groupId,
                        artifactId);
                if (versionTag == null) {
                    addVersion(tag, managedVersion);
                } else {
                    doAfterVisit(new ChangeTagValueVisitor<>(versionTag, managedVersion));
                }
            }
            maybeUpdateModel();
        }

        /**
         * Get the comment right above the entry. Other comments may also apply to the next entries.
         */
        private Xml.Comment getClosestComment(Xml.Tag dependency) {
            Xml.Tag dependencies = getCursor().getParentTreeCursor().getValue();
            List<? extends Content> content = dependencies.getContent();
            int index = content.indexOf(dependency);
            return index > 0
                            && content.get(index - 1) instanceof Xml.Comment comment
                            && comment.getPrefix().contains("\n")
                    ? comment
                    : null;
        }

        /**
         * Add the version right after the artifactId
         */
        private void addVersion(Xml.Tag dependency, String version) {
            List<? extends Content> content = dependency.getContent();
            int artifactIdIndex =
                    content.indexOf(dependency.getChild("artifactId").orElseThrow());
            doAfterVisit(new AddToTagVisitor<>(
                    dependency,
                    Xml.Tag.build("<version>" + version + "</version>"),
                    Comparator.comparingInt(
                            element -> content.contains(element) ? content.indexOf(element) : artifactIdIndex)));
        }

        private ResolvedPom resolveWithoutOverrides(ExecutionContext ctx) {
            MavenResolutionResult result = getResolutionResult();
            Pom requested = result.getPom().getRequested();
            List<ManagedDependency> imports = requested.getDependencyManagement().stream()
                    .filter(ManagedDependency.Imported.class::isInstance)
                    .toList();
            try {
                return requested
                        .withDependencyManagement(imports)
                        .resolve(
                                result.getActiveProfiles(),
                                new MavenPomDownloader(
                                        result.getProjectPoms(),
                                        ctx,
                                        result.getMavenSettings(),
                                        result.getActiveProfiles()),
                                ctx);
            } catch (MavenDownloadingException e) {
                LOG.warn("Unable to resolve {} without its dependencyManagement overrides", requested.getGav(), e);
                return null;
            }
        }

        /**
         * Whether the entry sets nothing but an optional version, unlike entries with a scope or exclusions
         */
        private static boolean hasOnlyCoordinates(Xml.Tag dependency) {
            return dependency.getChildren().stream().map(Xml.Tag::getName).allMatch(COORDINATES::contains);
        }

        private static boolean isBomImport(Xml.Tag dependency) {
            return "pom".equals(dependency.getChildValue("type").orElse(""))
                    && "import".equals(dependency.getChildValue("scope").orElse(""));
        }
    }
}
