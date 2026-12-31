package io.jenkins.tools.pluginmodernizer.core.recipes;

import io.jenkins.tools.pluginmodernizer.core.model.DetachedPlugins;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.apache.maven.artifact.versioning.ComparableVersion;
import org.openrewrite.ExecutionContext;
import org.openrewrite.Option;
import org.openrewrite.ScanningRecipe;
import org.openrewrite.SourceFile;
import org.openrewrite.TreeVisitor;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.tree.J;
import org.openrewrite.maven.AddDependency;
import org.openrewrite.maven.MavenIsoVisitor;
import org.openrewrite.xml.tree.Xml;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class AddDetachedPluginDependency extends ScanningRecipe<Map<Path, Set<String>>> {

    /**
     * Logger
     */
    private static final Logger LOG = LoggerFactory.getLogger(AddDetachedPluginDependency.class);

    /**
     * The jenkins version.
     */
    @Option(displayName = "Version", description = "Jenkins version.", example = "2.440.3")
    String jenkinsVersion;

    /**
     * Constructor.
     * @param jenkinsVersion The Jenkins version.
     */
    public AddDetachedPluginDependency(String jenkinsVersion) {
        this.jenkinsVersion = jenkinsVersion;
    }

    @Override
    public String getDisplayName() {
        return "Add missing detached plugins as dependencies";
    }

    @Override
    public String getDescription() {
        return "Detects usage of detached plugins and automatically adds them to pom.xml.";
    }

    @Override
    public Map<Path, Set<String>> getInitialValue(ExecutionContext ctx) {
        return new HashMap<>();
    }

    /**
     * Detect usage of detached plugins.
     */
    @Override
    public TreeVisitor<?, ExecutionContext> getScanner(Map<Path, Set<String>> acc) {
        return new JavaIsoVisitor<>() {
            @Override
            public J.Import visitImport(J.Import importStmt, ExecutionContext ctx) {
                String importedClass = importStmt.getTypeName();

                for (DetachedPlugins plugin : DetachedPlugins.values()) {
                    if (plugin.provides(importedClass)) {
                        // Only add if jenkins version past lastCoreRelease
                        if (new ComparableVersion(jenkinsVersion)
                                        .compareTo(new ComparableVersion(plugin.getLastCoreRelease()))
                                > 0) {
                            LOG.debug("Detected usage of detached plugin: {}", plugin.getPluginId());
                            SourceFile sourceFile = (SourceFile) getCursor().firstEnclosingOrThrow(SourceFile.class);
                            acc.computeIfAbsent(modulePath(sourceFile.getSourcePath()), ignored -> new HashSet<>())
                                    .add(plugin.getPluginId());
                        }
                    }
                }
                return super.visitImport(importStmt, ctx);
            }
        };
    }

    /**
     * Add dependencies to pom.xml if they were detected.
     */
    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor(Map<Path, Set<String>> acc) {
        return new MavenIsoVisitor<>() {
            @Override
            public Xml.Document visitDocument(Xml.Document document, ExecutionContext ctx) {
                Set<String> pluginIds = acc.getOrDefault(modulePath(document.getSourcePath()), Set.of());
                for (String pluginId : pluginIds) {
                    // A detached plugin must not depend on itself
                    if (pluginId.equals(getResolutionResult().getPom().getArtifactId())) {
                        continue;
                    }
                    DetachedPlugins plugin = detachedPlugin(pluginId);
                    document = (Xml.Document) new AddDependency(
                                    plugin.getGroupId(),
                                    plugin.getPluginId(),
                                    "RELEASE",
                                    null,
                                    null,
                                    null,
                                    null,
                                    null,
                                    null,
                                    null,
                                    null,
                                    null)
                            .getVisitor()
                            .visitNonNull(document, ctx);
                }
                return super.visitDocument(document, ctx);
            }
        };
    }

    static DetachedPlugins detachedPlugin(String pluginId) {
        return DetachedPlugins.valueOf(pluginId.toUpperCase(Locale.ROOT).replace("-", "_"));
    }

    private static Path modulePath(Path sourcePath) {
        if (sourcePath == null) {
            return Path.of("");
        }
        if (sourcePath.endsWith("pom.xml")) {
            Path parent = sourcePath.getParent();
            return parent == null ? Path.of("") : parent;
        }
        for (int i = sourcePath.getNameCount() - 1; i >= 0; i--) {
            if ("src".equals(sourcePath.getName(i).toString())
                    && i + 1 < sourcePath.getNameCount()
                    && Set.of("main", "test", "it")
                            .contains(sourcePath.getName(i + 1).toString())) {
                return i == 0 ? Path.of("") : sourcePath.subpath(0, i);
            }
        }
        Path parent = sourcePath.getParent();
        return parent == null ? Path.of("") : parent;
    }
}
