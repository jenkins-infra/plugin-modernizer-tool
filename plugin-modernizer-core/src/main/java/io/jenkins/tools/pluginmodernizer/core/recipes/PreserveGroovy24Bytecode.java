package io.jenkins.tools.pluginmodernizer.core.recipes;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Set;
import org.apache.maven.artifact.versioning.ComparableVersion;
import org.openrewrite.ExecutionContext;
import org.openrewrite.Recipe;
import org.openrewrite.TreeVisitor;
import org.openrewrite.maven.MavenIsoVisitor;
import org.openrewrite.maven.tree.Plugin;
import org.openrewrite.xml.AddToTagVisitor;
import org.openrewrite.xml.tree.Xml;

/**
 * GMavenPlus 5.1 defaults to maven.compiler.release, but the Groovy 2.4 bundled
 * with Jenkins can only target Java 8 or earlier.
 */
public class PreserveGroovy24Bytecode extends Recipe {
    private static final Set<String> COMPILER_GOALS =
            Set.of("compile", "compileTests", "generateStubs", "generateTestStubs");
    private static final ComparableVersion HONORS_COMPILER_RELEASE = new ComparableVersion("5.1.0");

    @Override
    public String getDisplayName() {
        return "Preserve the Groovy 2.4 bytecode target";
    }

    @Override
    public String getDescription() {
        return "Keep Groovy 2.4 on Java 8 bytecode when GMavenPlus starts using the Java compiler release.";
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return new MavenIsoVisitor<>() {
            @Override
            public Xml.Tag visitTag(Xml.Tag tag, ExecutionContext ctx) {
                if (!isPluginTag("org.codehaus.gmavenplus", "gmavenplus-plugin")) {
                    return super.visitTag(tag, ctx);
                }
                var pom = getResolutionResult().getPom();
                String release = pom.getValue("${maven.compiler.release}");
                if (!"hpi".equals(pom.getPackaging()) || release == null || !release.matches("9|[1-9][0-9]+")) {
                    return tag;
                }

                Plugin plugin = findPlugin(tag);
                Plugin managed = findManagedPlugin(tag);
                if (plugin == null
                        || hasOverride(plugin)
                        || (managed != null && hasOverride(managed))
                        || !(compilesGroovy(plugin) || (managed != null && compilesGroovy(managed)))) {
                    return tag;
                }
                String version = plugin.getVersion();
                if (version == null && managed != null) {
                    version = managed.getVersion();
                }
                String resolvedVersion = version == null ? null : pom.getValue(version);
                if (resolvedVersion == null
                        || new ComparableVersion(resolvedVersion).compareTo(HONORS_COMPILER_RELEASE) < 0) {
                    return tag;
                }

                // A separate Groovy dependency can change which compiler GMavenPlus loads.
                if (findDependencies("org.codehaus.groovy", "groovy-all").stream()
                                .noneMatch(d -> d.getVersion().startsWith("2.4."))
                        || !findDependencies("org.codehaus.groovy", "groovy").isEmpty()
                        || !findDependencies("org.apache.groovy", "groovy").isEmpty()) {
                    return tag;
                }

                Xml.Tag configuration = tag.getChild("configuration").orElse(null);
                if (configuration == null) {
                    return AddToTagVisitor.addToTag(
                            tag,
                            Xml.Tag.build("<configuration><targetBytecode>8</targetBytecode></configuration>"),
                            getCursor().getParentOrThrow());
                }
                if (configuration.getChild("targetBytecode").isPresent()) {
                    return tag;
                }
                return AddToTagVisitor.addToTag(
                        tag,
                        configuration,
                        Xml.Tag.build("<targetBytecode>8</targetBytecode>"),
                        getCursor().getParentOrThrow());
            }
        };
    }

    private static boolean compilesGroovy(Plugin plugin) {
        return plugin.getExecutions().stream()
                .anyMatch(e -> e.getGoals().stream().anyMatch(COMPILER_GOALS::contains));
    }

    private static boolean hasOverride(Plugin plugin) {
        return hasOverride(plugin.getConfiguration())
                || plugin.getExecutions().stream().anyMatch(execution -> hasOverride(execution.getConfiguration()));
    }

    private static boolean hasOverride(JsonNode config) {
        return config != null
                && (config.has("targetBytecode")
                        || !"PROJECT_ONLY"
                                .equals(config.path("includeClasspath").asText("PROJECT_ONLY")));
    }
}
