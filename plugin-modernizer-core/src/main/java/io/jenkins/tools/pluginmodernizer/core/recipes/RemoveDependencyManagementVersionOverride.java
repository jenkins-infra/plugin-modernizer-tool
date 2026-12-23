package io.jenkins.tools.pluginmodernizer.core.recipes;

import java.util.List;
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
import org.openrewrite.xml.RemoveContentVisitor;
import org.openrewrite.xml.tree.Xml;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Remove explicit versions from {@code dependencyManagement} entries when a Jenkins BOM is used.
 * Only versions also managed by an imported BOM or the parent are removed, others (like testcontainers) are kept.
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
        return "Remove explicit versions from dependencyManagement entries managed by the Jenkins BOM.";
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return Preconditions.check(new IsUsingBom(true), new RemoveDependencyManagementVersionOverrideVisitor());
    }

    private static class RemoveDependencyManagementVersionOverrideVisitor extends MavenIsoVisitor<ExecutionContext> {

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
                tag.getChild("version").ifPresent(versionTag -> {
                    ResolvedPom pom = getResolutionResult().getPom();
                    String groupId = pom.getValue(tag.getChildValue("groupId").orElse(""));
                    String artifactId =
                            pom.getValue(tag.getChildValue("artifactId").orElse(""));
                    String type = pom.getValue(tag.getChildValue("type").orElse("jar"));
                    String classifier =
                            tag.getChildValue("classifier").map(pom::getValue).orElse(null);
                    if (managedElsewhere.getManagedVersion(groupId, artifactId, type, classifier) == null) {
                        LOG.debug(
                                "Keeping dependencyManagement version of {}:{}, not managed by a BOM or the parent",
                                groupId,
                                artifactId);
                        return;
                    }
                    LOG.info("Removing dependencyManagement version override for {}:{}", groupId, artifactId);
                    doAfterVisit(new RemoveContentVisitor<>(versionTag, true, true));
                    maybeUpdateModel();
                });
            }
            return super.visitTag(tag, ctx);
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

        private static boolean isBomImport(Xml.Tag dependency) {
            return "pom".equals(dependency.getChildValue("type").orElse(""))
                    && "import".equals(dependency.getChildValue("scope").orElse(""));
        }
    }
}
