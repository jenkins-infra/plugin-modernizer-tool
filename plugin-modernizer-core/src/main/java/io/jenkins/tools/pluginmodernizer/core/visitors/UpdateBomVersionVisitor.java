package io.jenkins.tools.pluginmodernizer.core.visitors;

import io.jenkins.tools.pluginmodernizer.core.config.RecipesConsts;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.openrewrite.ExecutionContext;
import org.openrewrite.maven.MavenDownloadingException;
import org.openrewrite.maven.MavenIsoVisitor;
import org.openrewrite.maven.internal.MavenPomDownloader;
import org.openrewrite.maven.table.MavenMetadataFailures;
import org.openrewrite.maven.tree.GroupArtifact;
import org.openrewrite.maven.tree.MavenMetadata;
import org.openrewrite.maven.tree.MavenResolutionResult;
import org.openrewrite.semver.LatestRelease;
import org.openrewrite.semver.Semver;
import org.openrewrite.xml.ChangeTagValueVisitor;
import org.openrewrite.xml.tree.Xml;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A visitor that updates the BOM version in a maven pom file.
 */
public class UpdateBomVersionVisitor extends MavenIsoVisitor<ExecutionContext> {

    /**
     * LOGGER.
     */
    private static final Logger LOG = LoggerFactory.getLogger(UpdateBomVersionVisitor.class);

    /**
     * A property placeholder like ${jenkins.baseline}
     */
    private static final Pattern PROPERTY_REFERENCE = Pattern.compile("\\$\\{([^}]+)}");

    /**
     * A single whole-value property placeholder like ${bom.version}
     */
    private static final Pattern SINGLE_PROPERTY_REFERENCE = Pattern.compile("^\\$\\{([^}]+)}$");

    /**
     * The metadata failures from recipe
     */
    private final transient MavenMetadataFailures metadataFailures;

    /**
     * The version comparator for the bom
     */
    private final transient LatestRelease latestBomReleaseComparator =
            new LatestRelease(RecipesConsts.VERSION_METADATA_PATTERN);

    /**
     * Old bom version comparator that where not using JEP-229
     */
    private final transient LatestRelease oldBomReleaseComparator =
            new LatestRelease(RecipesConsts.OLD_BOM_VERSION_PATTERN);

    /**
     * Constructor
     */
    public UpdateBomVersionVisitor(MavenMetadataFailures metadataFailures) {
        this.metadataFailures = metadataFailures;
    }

    @Override
    public Xml.Document visitDocument(Xml.Document document, ExecutionContext ctx) {
        document = super.visitDocument(document, ctx);

        // Resolve artifact id
        Xml.Tag bomTag = getBomTag(document);
        if (bomTag == null) {
            LOG.info("Using bom, but not on the current pom (maybe on parent?)");
            return document;
        }
        Xml.Tag artifactIdTag = bomTag.getChild("artifactId").orElse(null);
        Xml.Tag versionTag = bomTag.getChild("version").orElse(null);
        if (artifactIdTag == null || versionTag == null) {
            LOG.warn("BOM dependency is missing artifactId or version, skipping update");
            return document;
        }
        String artifactId = artifactIdTag.getValue().map(String::trim).orElse("");
        String version = versionTag.getValue().map(String::trim).orElse("");
        if (artifactId.isEmpty() || version.isEmpty()) {
            LOG.warn("BOM dependency has empty artifactId or version, skipping update");
            return document;
        }
        Xml.Tag properties = document.getRoot().getChild("properties").orElse(null);
        if (properties == null && (artifactId.contains("${") || version.contains("${"))) {
            LOG.warn("Cannot resolve BOM coordinates because the POM has no properties section");
            return document;
        }
        Xml.Tag versionProperty = null;
        if (version.contains("${")) {
            Matcher matcher = SINGLE_PROPERTY_REFERENCE.matcher(version);
            if (!matcher.matches()) {
                LOG.warn("Cannot resolve BOM version {}", version);
                return document;
            }
            String propertyName = matcher.group(1);
            versionProperty = properties.getChild(propertyName).orElse(null);
            if (versionProperty == null) {
                LOG.warn("Cannot resolve BOM version property {}", propertyName);
                return document;
            }
            version = versionProperty.getValue().map(String::trim).orElse("");
            if (version.isEmpty() || version.contains("${")) {
                LOG.warn("Cannot resolve BOM version property {}", propertyName);
                return document;
            }
        }
        LOG.debug("Updating bom version from {} to latest.release", version);
        if (artifactId.contains("${")) {
            String resolvedArtifactId = resolveProperties(artifactId, properties);
            if (resolvedArtifactId.contains("${")) {
                LOG.warn("Cannot resolve BOM artifactId {}", artifactId);
                return document;
            }
            artifactId = resolvedArtifactId;
        }

        String newBomVersion = getLatestBomVersion(artifactId, version, ctx);
        if (newBomVersion == null) {
            LOG.debug("No newer version available for {}", artifactId);
            return document;
        }
        LOG.debug("Newer version available for {}: {}", artifactId, newBomVersion);

        // Change the property
        if (versionProperty != null) {
            return (Xml.Document)
                    new ChangeTagValueVisitor<>(versionProperty, newBomVersion).visitNonNull(document, ctx);
        }
        return (Xml.Document) new ChangeTagValueVisitor<>(versionTag, newBomVersion).visitNonNull(document, ctx);
    }

    /**
     * Replace property placeholders anywhere in a value (bom-${bom}, bom-${jenkins.baseline}.x).
     * Properties are read from the document, not the resolved pom, because an earlier recipe
     * of the same run may have changed them (e.g. jenkins.baseline).
     * @param value The value with placeholders
     * @param properties The properties tag of the document
     * @return The value with every known property replaced
     */
    public static String resolveProperties(String value, Xml.Tag properties) {
        return resolveProperties(value, properties, new HashSet<>());
    }

    /**
     * Replace property placeholders, skipping a property already being resolved so that
     * properties referring to each other in a cycle stay unresolved instead of looping.
     * @param value The value with placeholders
     * @param properties The properties tag of the document
     * @param resolving The names of the properties being resolved
     * @return The value with every known property replaced
     */
    private static String resolveProperties(String value, Xml.Tag properties, Set<String> resolving) {
        Matcher matcher = PROPERTY_REFERENCE.matcher(value);
        StringBuilder result = new StringBuilder();
        while (matcher.find()) {
            String name = matcher.group(1);
            String replacement = matcher.group();
            if (!resolving.contains(name)) {
                String propertyValue = properties.getChildValue(name).orElse(null);
                if (propertyValue != null) {
                    resolving.add(name);
                    replacement = resolveProperties(propertyValue, properties, resolving);
                    resolving.remove(name);
                }
            }
            matcher.appendReplacement(result, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(result);
        return result.toString();
    }

    /**
     * Find the newer bom version
     * @param artifactId The artifact id
     * @param currentVersion The current version
     * @param ctx The execution context
     * @return The newer bom version
     */
    public String getLatestBomVersion(String artifactId, String currentVersion, ExecutionContext ctx) {
        try {
            return getLatestBomVersion(artifactId, currentVersion, getResolutionResult(), ctx);
        } catch (MavenDownloadingException e) {
            LOG.warn("Failed to download metadata for {}", artifactId, e);
            return null;
        }
    }

    /**
     * Get the bom tag from the document
     * @param document The document
     * @return The bom tag
     */
    public static Xml.Tag getBomTag(Xml.Document document) {
        return document.getRoot()
                .getChild("dependencyManagement")
                .flatMap(dm -> dm.getChild("dependencies"))
                .flatMap(deps -> deps.getChildren("dependency").stream()
                        .filter(dep -> dep.getChildValue("groupId")
                                .map(RecipesConsts.PLUGINS_BOM_GROUP_ID::equals)
                                .orElse(false))
                        .findFirst())
                .orElse(null);
    }

    /**
     * Get the latest bom version
     * @param artifactId The artifact id
     * @param currentVersion The current version
     * @param mrr The maven resolution result
     * @param ctx The execution context
     * @return The latest
     */
    private String getLatestBomVersion(
            String artifactId, String currentVersion, MavenResolutionResult mrr, ExecutionContext ctx)
            throws MavenDownloadingException {

        // Since 'incrementals' repository is always enabled with -Pconsume-incrementals
        // the only way to exclude incrementals bom version is to exclude the repository
        MavenMetadata mavenMetadata = metadataFailures.insertRows(ctx, () -> (new MavenPomDownloader(ctx))
                .downloadMetadata(
                        new GroupArtifact(RecipesConsts.PLUGINS_BOM_GROUP_ID, artifactId),
                        null,
                        mrr.getPom().getRepositories().stream()
                                .filter(r -> !Objects.equals(r.getId(), RecipesConsts.INCREMENTAL_REPO_ID))
                                .toList()));

        // Keep track of version found
        List<String> versions = new ArrayList<>();
        List<String> oldVersions = new ArrayList<>();
        for (String v : mavenMetadata.getVersioning().getVersions()) {
            if (latestBomReleaseComparator.isValid(currentVersion, v)) {
                versions.add(v);
            }
            if (oldBomReleaseComparator.isValid(currentVersion, v)) {
                oldVersions.add(v);
            }
        }

        // Take latest version available. Allow to downgrade from incrementals to release
        if (!Semver.isVersion(currentVersion) && !versions.isEmpty() || (!versions.contains(currentVersion))) {
            versions.sort(latestBomReleaseComparator);
            oldVersions.sort(oldBomReleaseComparator);
            if (!versions.isEmpty()) {
                return versions.get(versions.size() - 1);
            }
            if (!oldVersions.isEmpty()) {
                return oldVersions.get(oldVersions.size() - 1);
            }
            return currentVersion;
        } else {
            return latestBomReleaseComparator.upgrade(currentVersion, versions).orElse(null);
        }
    }
}
