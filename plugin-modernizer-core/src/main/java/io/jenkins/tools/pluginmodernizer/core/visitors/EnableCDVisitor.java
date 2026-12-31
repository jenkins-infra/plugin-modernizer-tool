package io.jenkins.tools.pluginmodernizer.core.visitors;

import io.jenkins.tools.pluginmodernizer.core.extractor.ArchetypeCommonFile;
import io.jenkins.tools.pluginmodernizer.core.recipes.AddProperty;
import io.jenkins.tools.pluginmodernizer.core.recipes.EnableCD;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.openrewrite.ExecutionContext;
import org.openrewrite.Tree;
import org.openrewrite.TreeVisitor;
import org.openrewrite.maven.MavenIsoVisitor;
import org.openrewrite.text.PlainText;
import org.openrewrite.xml.ChangeTagValueVisitor;
import org.openrewrite.xml.tree.Xml;
import org.openrewrite.yaml.YamlIsoVisitor;
import org.openrewrite.yaml.tree.Yaml;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Visitor to modify POM and configuration files for CD (JEP-229) support.
 * Transforms version structure, updates Maven config, and handles workflow files.
 */
public class EnableCDVisitor extends TreeVisitor<Tree, ExecutionContext> {

    private static final Logger LOG = LoggerFactory.getLogger(EnableCDVisitor.class);

    /**
     * An entry of a YAML list, with its indentation.
     */
    private static final Pattern LIST_ENTRY = Pattern.compile("(?m)^( *)- ");

    private static final Pattern UPDATES_SECTION = Pattern.compile("(?m)^updates:[ \\t]*(?:#.*)?\\r?$");
    private static final Pattern TOP_LEVEL_KEY = Pattern.compile("(?m)^[^\\s#-][^\\r\\n:]*:");

    /**
     * Active (uncommented) Dependabot {@code github-actions} ecosystem entry, unquoted or quoted.
     */
    private static final Pattern GITHUB_ACTIONS_ECOSYSTEM =
            Pattern.compile("(?m)^\\s*(?:-\\s*)?package-ecosystem\\s*:\\s*(['\"]?)github-actions\\1\\s*(?:#.*)?$");

    private static final Set<String> RELEASE_TEMPLATES = Set.of("name-template", "tag-template", "version-template");

    private final EnableCD.ConfigState state;

    public EnableCDVisitor(EnableCD.ConfigState state) {
        this.state = state;
    }

    @Override
    public Tree visit(Tree tree, ExecutionContext ctx) {
        // Handle POM transformations
        if (tree instanceof Xml.Document) {
            Xml.Document doc = (Xml.Document) tree;
            if (ArchetypeCommonFile.POM.same(doc.getSourcePath())) {
                return new PomVisitor(state).visitNonNull(tree, ctx);
            }
        }

        // Handle maven.config updates
        if (tree instanceof PlainText) {
            PlainText plainText = (PlainText) tree;
            if (ArchetypeCommonFile.MAVEN_CONFIG.same(plainText.getSourcePath())) {
                return updateMavenConfig(plainText);
            }
        }

        // Handle dependabot.yml updates
        if (tree instanceof Yaml.Documents) {
            Yaml.Documents yamlDocs = (Yaml.Documents) tree;
            if (ArchetypeCommonFile.DEPENDABOT.same(yamlDocs.getSourcePath())) {
                return updateDependabot(yamlDocs, ctx);
            }
            // Handle release-drafter.yml updates
            if (ArchetypeCommonFile.RELEASE_DRAFTER.same(yamlDocs.getSourcePath())) {
                return new ReleaseDrafterVisitor().visitNonNull(yamlDocs, ctx);
            }
        }

        // Delete release drafter workflow if it exists
        if (tree instanceof org.openrewrite.SourceFile) {
            org.openrewrite.SourceFile sourceFile = (org.openrewrite.SourceFile) tree;
            if (ArchetypeCommonFile.RELEASE_DRAFTER_WORKFLOW.same(sourceFile.getSourcePath())
                    && state.isReleaseDrafterWorkflowExists()) {
                LOG.info("Deleting release-drafter workflow file");
                return null;
            }
        }

        return tree;
    }

    /**
     * Update maven.config to add CD format
     */
    private PlainText updateMavenConfig(PlainText mavenConfig) {
        String content = mavenConfig.getText();

        if (hasChangelistFormat(content)) {
            LOG.debug("maven.config already contains changelist.format, skipping update");
            return mavenConfig;
        }

        // Don't add if POM already uses valid CD format and CD workflow exists
        // This means the plugin is already fully configured for CD
        if (state.isPomAlreadyUsesCDFormat() && state.isCdWorkflowExists()) {
            LOG.debug("POM already uses CD format and workflow exists. Skipping maven.config update.");
            return mavenConfig;
        }

        // Add the changelist.format line
        // If content ends with newline, just append; otherwise add newline first
        String updatedContent;
        if (content.isEmpty() || content.endsWith("\n")) {
            updatedContent = content + "-Dchangelist.format=%d.v%s";
        } else {
            updatedContent = content + "\n-Dchangelist.format=%d.v%s";
        }
        LOG.debug("Adding -Dchangelist.format=%d.v%s to maven.config");

        return mavenConfig.withText(updatedContent);
    }

    private static boolean hasChangelistFormat(String content) {
        // Maven configuration contains one argument per line and supports comments and separate option values.
        Iterator<String> arguments = content.lines()
                .map(String::trim)
                .filter(line -> !line.isEmpty() && !line.startsWith("#"))
                .iterator();
        while (arguments.hasNext()) {
            String argument = arguments.next();
            String property;
            if (argument.equals("-D") || argument.equals("--define")) {
                if (!arguments.hasNext()) {
                    continue;
                }
                property = arguments.next();
            } else if (argument.startsWith("-D")) {
                property = argument.substring(2);
            } else if (argument.startsWith("--define=")) {
                property = argument.substring("--define=".length());
            } else {
                continue;
            }
            if (property.equals("changelist.format") || property.startsWith("changelist.format=")) {
                return true;
            }
        }
        return false;
    }

    /**
     * Update dependabot.yml to add github-actions ecosystem if not present
     */
    private Tree updateDependabot(Yaml.Documents dependabot, ExecutionContext ctx) {
        String content = dependabot.printAll();

        // Check if github-actions is already configured
        if (GITHUB_ACTIONS_ECOSYSTEM.matcher(content).find()) {
            LOG.debug("dependabot.yml already contains github-actions, skipping update");
            return dependabot;
        }

        LOG.debug("Adding github-actions section to dependabot.yml");

        // Insert inside updates, before any following top-level section such as registries.
        Matcher updates = UPDATES_SECTION.matcher(content);
        if (!updates.find()) {
            LOG.warn("Cannot locate the updates section in dependabot.yml, skipping update");
            return dependabot;
        }
        Matcher nextSection = TOP_LEVEL_KEY.matcher(content);
        int end = nextSection.find(updates.end()) ? nextSection.start() : content.length();

        // Indent the new entry like the existing entries of updates, which can start at column 0.
        String template = EnableCD.DEPENDABOT_UPDATE_TEMPLATE;
        Matcher entry = LIST_ENTRY.matcher(content);
        if (entry.find(updates.end()) && entry.start() < end) {
            template = template.indent(entry.group(1).length() - template.indexOf('-'));
        }
        String updatedContent = content.substring(0, end).stripTrailing() + "\n" + template + content.substring(end);

        // Return as PlainText to ensure the change is recognized by OpenRewrite
        return PlainText.builder()
                .id(dependabot.getId())
                .sourcePath(dependabot.getSourcePath())
                .text(updatedContent)
                .build();
    }

    /**
     * Update release-drafter.yml to remove custom templates (for CD compatibility)
     */
    private static class ReleaseDrafterVisitor extends YamlIsoVisitor<ExecutionContext> {
        @Override
        public Yaml.Document visitDocument(Yaml.Document document, ExecutionContext ctx) {
            if (!(document.getBlock() instanceof Yaml.Mapping mapping)) {
                return document;
            }

            var entries = new ArrayList<Yaml.Mapping.Entry>();
            Yaml.Mapping.Entry removed = null;
            for (var entry : mapping.getEntries()) {
                if (removed != null) {
                    entry = entry.withPrefix(prefixAfterRemoval(removed, entry));
                }
                if (RELEASE_TEMPLATES.contains(entry.getKey().getValue())) {
                    removed = entry;
                } else {
                    entries.add(entry);
                    removed = null;
                }
            }
            if (entries.size() == mapping.getEntries().size()) {
                return document;
            }
            var updated = mapping.withEntries(entries);
            var check = new AliasCheck();
            check.visit(updated, ctx);
            if (check.unresolved != null) {
                LOG.warn("Skipping Release Drafter cleanup because it would leave *{} unresolved", check.unresolved);
                return document;
            }
            if (removed != null) {
                var end = document.getEnd();
                document = document.withEnd(end.withPrefix(prefixAfterRemoval(removed, end)));
            }
            return document.withBlock(updated);
        }
    }

    private static class AliasCheck extends YamlIsoVisitor<ExecutionContext> {
        private final Set<Yaml.Anchor> anchors = new HashSet<>();
        private String unresolved;

        @Override
        public Yaml preVisit(Yaml yaml, ExecutionContext ctx) {
            // An alias also visits its anchor, so count only definitions on the retained nodes.
            Yaml.Anchor definition =
                    switch (yaml) {
                        case Yaml.Scalar scalar -> scalar.getAnchor();
                        case Yaml.Mapping mapping -> mapping.getAnchor();
                        case Yaml.Sequence sequence -> sequence.getAnchor();
                        default -> null;
                    };
            if (definition != null) {
                anchors.add(definition);
            } else if (yaml instanceof Yaml.Alias alias && !anchors.contains(alias.getAnchor())) {
                unresolved = alias.getAnchor().getKey();
            }
            return yaml;
        }
    }

    private static String prefixAfterRemoval(Yaml.Mapping.Entry removed, Yaml following) {
        String next = following.getPrefix();
        // OpenRewrite stores an explicit key's '?' in the entry prefix.
        String before = removed.getPrefix().replaceFirst("(?ms)^(\\h*)\\?.*\\z", "$1");
        // A block scalar can own its final newline. Otherwise the next prefix starts on the removed line.
        if (!(removed.getValue() instanceof Yaml.Scalar scalar
                && scalar.getValue().endsWith("\n"))) {
            int newline = next.indexOf('\n');
            if (newline < 0) {
                return before.replaceFirst("\\R\\h*\\z", "");
            }
            next = next.substring(newline + 1);
        }
        // Reuse the removed key's indentation once. The document end belongs at column zero.
        return (following instanceof Yaml.Document.End ? before.replaceFirst("\\h+\\z", "") : before)
                + next.stripLeading();
    }

    /**
     * Inner visitor for POM transformations
     */
    private static class PomVisitor extends MavenIsoVisitor<ExecutionContext> {

        private final EnableCD.ConfigState state;

        public PomVisitor(EnableCD.ConfigState state) {
            this.state = state;
        }

        @Override
        public Xml.Document visitDocument(Xml.Document document, ExecutionContext ctx) {
            document = super.visitDocument(document, ctx);

            Xml.Tag root = document.getRoot();

            // Check if properties section exists
            Optional<Xml.Tag> propertiesTag = root.getChild("properties");
            if (propertiesTag.isEmpty()) {
                LOG.warn("POM lacks a properties section. Cannot add CD properties. Skipping transformation.");
                state.setPomHasProperties(false);
                return document;
            }

            state.setPomHasProperties(true);

            // Check if already using valid CD format
            Optional<Xml.Tag> versionTag = root.getChild("version");
            if (versionTag.isPresent()) {
                String currentVersion = versionTag.get().getValue().orElse("");

                boolean isValidCDFormat = currentVersion.equals("${changelist}")
                        || currentVersion.equals("${revision}.${changelist}")
                        || currentVersion.equals("${revision}-${changelist}");

                if (isValidCDFormat) {
                    // Check if changelist property has SNAPSHOT value
                    Optional<Xml.Tag> changelistProp = propertiesTag.get().getChildren("changelist").stream()
                            .findFirst();
                    if (changelistProp.isPresent()) {
                        String changelistValue = changelistProp.get().getValue().orElse("");
                        if (changelistValue.contains("SNAPSHOT")) {
                            LOG.info(
                                    "POM already uses valid CD version format '{}' with SNAPSHOT changelist. Skipping transformation.",
                                    currentVersion);
                            state.setPomAlreadyUsesCDFormat(true);
                            return document;
                        }
                    }
                }

                // Transform to ${changelist} format (JEP-229 recommended)
                LOG.debug("Transforming version from '{}' to ${{changelist}}", currentVersion);
                document = (Xml.Document)
                        new ChangeTagValueVisitor<>(versionTag.get(), "${changelist}").visitNonNull(document, ctx);

                // Remove revision property since we're using simple ${changelist} format
                Optional<Xml.Tag> revisionProperty =
                        propertiesTag.get().getChildren("revision").stream().findFirst();
                if (revisionProperty.isPresent()) {
                    LOG.debug("Removing revision property (converting to simple ${{changelist}} format)");
                    doAfterVisit(new org.openrewrite.xml.RemoveContentVisitor<>(revisionProperty.get(), true, true));
                }

                // Update changelist property to 999999-SNAPSHOT
                Optional<Xml.Tag> existingChangelist =
                        propertiesTag.get().getChildren("changelist").stream().findFirst();
                if (existingChangelist.isPresent()) {
                    LOG.debug("Updating existing changelist property to 999999-SNAPSHOT");
                    document = (Xml.Document) new ChangeTagValueVisitor<>(existingChangelist.get(), "999999-SNAPSHOT")
                            .visitNonNull(document, ctx);
                } else {
                    LOG.debug("Adding changelist property with value 999999-SNAPSHOT");
                    document = (Xml.Document) new AddProperty("changelist", "999999-SNAPSHOT")
                            .getVisitor()
                            .visitNonNull(document, ctx);
                }
            }

            return document;
        }
    }
}
