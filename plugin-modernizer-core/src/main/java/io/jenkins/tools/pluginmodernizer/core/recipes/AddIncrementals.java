package io.jenkins.tools.pluginmodernizer.core.recipes;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import io.jenkins.tools.pluginmodernizer.core.config.Settings;
import io.jenkins.tools.pluginmodernizer.core.extractor.ArchetypeCommonFile;
import io.jenkins.tools.pluginmodernizer.core.visitors.AddIncrementalsVisitor;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.intellij.lang.annotations.Language;
import org.openrewrite.ExecutionContext;
import org.openrewrite.ScanningRecipe;
import org.openrewrite.SourceFile;
import org.openrewrite.Tree;
import org.openrewrite.TreeVisitor;
import org.openrewrite.text.PlainText;
import org.openrewrite.text.PlainTextParser;
import org.openrewrite.xml.ChangeTagValueVisitor;
import org.openrewrite.xml.XmlParser;
import org.openrewrite.xml.tree.Xml;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Recipe to enable incrementals in a Jenkins plugin.
 * Transforms the POM to use Git-based versioning and creates required .mvn files.
 */
@SuppressFBWarnings(value = "VA_FORMAT_STRING_USES_NEWLINE", justification = "Newline is used for formatting")
public class AddIncrementals extends ScanningRecipe<AddIncrementals.ConfigState> {

    private static final Logger LOG = LoggerFactory.getLogger(AddIncrementals.class);

    @Language("xml")
    private static final String MAVEN_EXTENSIONS_TEMPLATE = """
            <?xml version="1.0" encoding="UTF-8"?>
            <extensions xmlns="http://maven.apache.org/EXTENSIONS/1.0.0" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance" xsi:schemaLocation="http://maven.apache.org/EXTENSIONS/1.0.0 http://maven.apache.org/xsd/core-extensions-1.0.0.xsd">
              <extension>
                <groupId>io.jenkins.tools.incrementals</groupId>
                <artifactId>git-changelist-maven-extension</artifactId>
                <version>%s</version>
              </extension>
            </extensions>
            """;

    private static final List<String> MAVEN_CONFIG_LINES =
            List.of("-Pconsume-incrementals", "-Pmight-produce-incrementals");

    @Language("txt")
    private static final String MAVEN_CONFIG_TEMPLATE = String.join("\n", MAVEN_CONFIG_LINES) + "\n";

    @Override
    public String getDisplayName() {
        return "Add incrementals";
    }

    @Override
    public String getDescription() {
        return "Enables incrementals by transforming POM version structure and creating .mvn configuration files.";
    }

    @Override
    public ConfigState getInitialValue(ExecutionContext ctx) {
        return new ConfigState();
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getScanner(ConfigState state) {
        return new TreeVisitor<>() {
            @Override
            public Tree visit(Tree tree, ExecutionContext ctx) {
                if (tree instanceof SourceFile sourceFile) {
                    if (ArchetypeCommonFile.MAVEN_CONFIG.same(sourceFile.getSourcePath())) {
                        LOG.debug(".mvn/maven.config already exists. Marking as present.");
                        state.setMavenConfigExists(true);
                    }
                    if (ArchetypeCommonFile.MAVEN_EXTENSIONS.same(sourceFile.getSourcePath())) {
                        LOG.debug(".mvn/extensions.xml already exists. Marking as present.");
                        state.setMavenExtensionsExists(true);
                    }
                    if (sourceFile instanceof Xml.Document pom
                            && sourceFile.getSourcePath().endsWith("pom.xml")) {
                        state.addProject(pom.getRoot());
                    }
                    if (ArchetypeCommonFile.POM.same(sourceFile.getSourcePath())) {
                        LOG.debug("POM file found. Will be processed by visitor.");
                        state.setPomExists(true);
                        if (sourceFile instanceof Xml.Document document && document.getRoot() != null) {
                            String version =
                                    document.getRoot().getChildValue("version").orElse("");
                            state.setPomUsesIncrementals(
                                    version.contains("${revision}") || version.contains("${changelist}"));
                        }
                    }
                }
                return tree;
            }
        };
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor(ConfigState state) {
        TreeVisitor<?, ExecutionContext> pomVisitor = new AddIncrementalsVisitor();
        return new TreeVisitor<Tree, ExecutionContext>() {
            @Override
            public Tree visit(Tree tree, ExecutionContext ctx) {
                if (tree instanceof PlainText mavenConfig
                        && ArchetypeCommonFile.MAVEN_CONFIG.same(mavenConfig.getSourcePath())) {
                    return state.isPomUsesIncrementals() ? mavenConfig : updateMavenConfig(mavenConfig);
                }
                if (tree instanceof SourceFile sourceFile && pomVisitor.isAcceptable(sourceFile, ctx)) {
                    return updateParentVersion(pomVisitor.visit(tree, ctx), state, ctx);
                }
                return tree;
            }
        };
    }

    /**
     * Update the parent version of a module if this recipe changes the version of the parent. Maven can't find the
     * parent otherwise.
     */
    private static Tree updateParentVersion(Tree tree, ConfigState state, ExecutionContext ctx) {
        if (!(tree instanceof Xml.Document pom)) {
            return tree;
        }
        Xml.Tag parent = pom.getRoot().getChild("parent").orElse(null);
        if (parent == null || !state.isVersionChanged(coordinates(parent, null))) {
            return tree;
        }
        LOG.debug("Updating the parent version of {}", pom.getSourcePath());
        return new ChangeTagValueVisitor<>(
                        parent.getChild("version").orElseThrow(), AddIncrementalsVisitor.INCREMENTALS_VERSION)
                .visitNonNull(pom, ctx);
    }

    /**
     * Get the coordinates of a project or parent tag
     * @param tag The tag
     * @param parent The parent tag that has the values missing from the tag, or null
     * @return The group ID, artifact ID and version
     */
    private static String coordinates(Xml.Tag tag, Xml.Tag parent) {
        return Stream.of("groupId", "artifactId", "version")
                .map(name -> tag.getChildValue(name)
                        .or(() -> parent == null ? Optional.empty() : parent.getChildValue(name))
                        .orElse(""))
                .collect(Collectors.joining(":"));
    }

    /**
     * Append the incrementals profiles missing from an existing maven.config, keeping its other lines
     */
    private static PlainText updateMavenConfig(PlainText mavenConfig) {
        String content = mavenConfig.getText();
        Set<String> existingLines = content.lines().map(String::trim).collect(Collectors.toSet());
        List<String> missingLines = MAVEN_CONFIG_LINES.stream()
                .filter(line -> !existingLines.contains(line))
                .toList();
        if (missingLines.isEmpty()) {
            LOG.debug(".mvn/maven.config already contains the incrementals profiles");
            return mavenConfig;
        }
        LOG.debug("Adding {} to .mvn/maven.config", missingLines);
        StringBuilder updated = new StringBuilder(content);
        if (!content.isEmpty() && !content.endsWith("\n")) {
            updated.append('\n');
        }
        missingLines.forEach(line -> updated.append(line).append('\n'));
        return mavenConfig.withText(updated.toString());
    }

    @Override
    public Collection<SourceFile> generate(ConfigState state, ExecutionContext ctx) {
        if (!state.isPomExists()) {
            LOG.warn("No pom.xml found. Cannot generate .mvn files.");
            return Collections.emptyList();
        }

        Collection<SourceFile> generatedFiles = new ArrayList<>();

        if (!state.isMavenConfigExists()) {
            LOG.debug("Generating .mvn/maven.config");
            generatedFiles.addAll(PlainTextParser.builder()
                    .build()
                    .parse(MAVEN_CONFIG_TEMPLATE)
                    .map(brandNewFile ->
                            (SourceFile) brandNewFile.withSourcePath(ArchetypeCommonFile.MAVEN_CONFIG.getPath()))
                    .collect(Collectors.toList()));
        }

        if (!state.isMavenExtensionsExists()) {
            LOG.debug("Generating .mvn/extensions.xml");
            String extensionsXml = String.format(MAVEN_EXTENSIONS_TEMPLATE, Settings.getIncrementalExtensionVersion());
            generatedFiles.addAll(XmlParser.builder()
                    .build()
                    .parse(extensionsXml)
                    .map(brandNewFile ->
                            (SourceFile) brandNewFile.withSourcePath(ArchetypeCommonFile.MAVEN_EXTENSIONS.getPath()))
                    .collect(Collectors.toList()));
        }

        return generatedFiles;
    }

    /**
     * Configuration state for the recipe
     */
    public static class ConfigState {
        private boolean mavenConfigExists = false;
        private boolean mavenExtensionsExists = false;
        private boolean pomExists = false;
        private boolean pomUsesIncrementals = false;

        /**
         * The coordinates of the projects whose version is changed
         */
        private final Set<String> changedProjects = new HashSet<>();

        /**
         * The coordinates of the projects that have the version of their parent, with the ones of the parent
         */
        private final Map<String, String> inheritedVersions = new HashMap<>();

        /**
         * Add a project of the plugin
         * @param project The root tag of its POM
         */
        void addProject(Xml.Tag project) {
            Xml.Tag parent = project.getChild("parent").orElse(null);
            String coordinates = coordinates(project, parent);
            if (AddIncrementalsVisitor.changesVersion(project)) {
                changedProjects.add(coordinates);
            } else if (parent != null && project.getChild("version").isEmpty()) {
                inheritedVersions.put(coordinates, coordinates(parent, null));
            }
        }

        /**
         * Check if the version of a project is changed, by itself or through its parents
         * @param coordinates The coordinates of the project
         * @return true if the version is changed
         */
        boolean isVersionChanged(String coordinates) {
            Set<String> visited = new HashSet<>();
            String current = coordinates;
            while (current != null && visited.add(current)) {
                if (changedProjects.contains(current)) {
                    return true;
                }
                current = inheritedVersions.get(current);
            }
            return false;
        }

        public boolean isMavenConfigExists() {
            return mavenConfigExists;
        }

        public void setMavenConfigExists(boolean value) {
            mavenConfigExists = value;
        }

        public boolean isMavenExtensionsExists() {
            return mavenExtensionsExists;
        }

        public void setMavenExtensionsExists(boolean value) {
            mavenExtensionsExists = value;
        }

        public boolean isPomExists() {
            return pomExists;
        }

        public void setPomExists(boolean value) {
            pomExists = value;
        }

        public boolean isPomUsesIncrementals() {
            return pomUsesIncrementals;
        }

        public void setPomUsesIncrementals(boolean value) {
            pomUsesIncrementals = value;
        }
    }
}
