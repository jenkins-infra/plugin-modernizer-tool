package io.jenkins.tools.pluginmodernizer.core.recipes;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import io.jenkins.tools.pluginmodernizer.core.config.Settings;
import io.jenkins.tools.pluginmodernizer.core.extractor.ArchetypeCommonFile;
import io.jenkins.tools.pluginmodernizer.core.visitors.AddIncrementalsVisitor;
import io.jenkins.tools.pluginmodernizer.core.visitors.EnableCDVisitor;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.stream.Collectors;
import org.intellij.lang.annotations.Language;
import org.openrewrite.ExecutionContext;
import org.openrewrite.ScanningRecipe;
import org.openrewrite.SourceFile;
import org.openrewrite.Tree;
import org.openrewrite.TreeVisitor;
import org.openrewrite.text.PlainText;
import org.openrewrite.text.PlainTextParser;
import org.openrewrite.xml.XmlParser;
import org.openrewrite.xml.tree.Xml;
import org.openrewrite.yaml.YamlParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Recipe to enable CD (JEP-229) in a Jenkins plugin.
 * Sets up continuous delivery workflow, updates Maven configuration, and transforms POM.
 */
public class EnableCD extends ScanningRecipe<EnableCD.ConfigState> {

    private static final Logger LOG = LoggerFactory.getLogger(EnableCD.class);

    @Language("yaml")
    private static final String CD_WORKFLOW_TEMPLATE = """
        # Note: additional setup is required, see https://www.jenkins.io/redirect/continuous-delivery-of-plugins
        #
        # Please find additional hints for individual trigger use case
        # configuration options inline this script below.
        #
        ---
        name: cd
        on:
          workflow_dispatch:
            inputs:
              validate_only:
                required: false
                type: boolean
                description: |
                  Run validation with release drafter only
                  → Skip the release job
                # Note: Change this default to true,
                #       if the checkbox should be checked by default.
                default: false
          # If you don't want any automatic trigger in general, then
          # the following check_run trigger lines should all be commented.
          # Note: Consider the use case #2 config for 'validate_only' below
          #       as an alternative option!
          check_run:
            types:
              - completed

        permissions:
          checks: read
          contents: write

        jobs:
          maven-cd:
            uses: jenkins-infra/github-reusable-workflows/.github/workflows/maven-cd.yml@v1
            with:
              # Comment / uncomment the validate_only config appropriate to your preference:
              #
              # Use case #1 (automatic release):
              #   - Let any successful Jenkins build trigger another release,
              #     if there are merged pull requests of interest
              #   - Perform a validation only run with drafting a release note,
              #     if manually triggered AND inputs.validate_only has been checked.
              #
              validate_only: ${{ inputs.validate_only == true }}
              #
              # Alternative use case #2 (no automatic release):
              #   - Same as use case #1 - but:
              #     - Let any check_run trigger a validate_only run.
              #       => enforce the release job to be skipped.
              #
              #validate_only: ${{ inputs.validate_only == true || github.event_name == 'check_run' }}
            secrets:
              MAVEN_USERNAME: ${{ secrets.MAVEN_USERNAME }}
              MAVEN_TOKEN: ${{ secrets.MAVEN_TOKEN }}
        """;

    @Language("yaml")
    public static final String DEPENDABOT_UPDATE_TEMPLATE = """
          - package-ecosystem: github-actions
            directory: /
            schedule:
              interval: monthly
        """;

    @Override
    public String getDisplayName() {
        return "Enable CD (JEP-229)";
    }

    @Override
    public String getDescription() {
        return "Enables continuous delivery (CD) using JEP-229 for automated plugin releases from pull requests.";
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
                    if (ArchetypeCommonFile.WORKFLOW_CD.same(sourceFile.getSourcePath())) {
                        LOG.debug(".github/workflows/cd.yaml already exists. Marking as present.");
                        state.setCdWorkflowExists(true);
                    }
                    if (ArchetypeCommonFile.MAVEN_CONFIG.same(sourceFile.getSourcePath())) {
                        LOG.debug(".mvn/maven.config already exists. Will be updated.");
                        state.setMavenConfigExists(true);
                    }
                    if (ArchetypeCommonFile.MAVEN_EXTENSIONS.same(sourceFile.getSourcePath())) {
                        LOG.debug(".mvn/extensions.xml already exists. Keeping it.");
                        state.setMavenExtensionsExists(true);
                        state.setChangelistExtensionDeclared(declaresChangelistExtension(sourceFile));
                    }
                    if (ArchetypeCommonFile.DEPENDABOT.same(sourceFile.getSourcePath())) {
                        LOG.debug(".github/dependabot.yml already exists. Will be updated.");
                        state.setDependabotExists(true);
                    }
                    if (ArchetypeCommonFile.RELEASE_DRAFTER_WORKFLOW.same(sourceFile.getSourcePath())) {
                        LOG.debug("Release drafter workflow exists. Will be deleted.");
                        state.setReleaseDrafterWorkflowExists(true);
                    }
                    if (ArchetypeCommonFile.POM.same(sourceFile.getSourcePath())) {
                        LOG.debug("POM file found. Will be processed by visitor.");
                        state.setPomExists(true);

                        // Check if POM has properties section
                        if (sourceFile instanceof Xml.Document) {
                            Xml.Document doc = (Xml.Document) sourceFile;
                            Xml.Tag root = doc.getRoot();
                            if (root != null && root.getChild("properties").isPresent()) {
                                LOG.debug("POM has properties section.");
                                state.setPomHasProperties(true);

                                // Check if already using CD format
                                root.getChild("version").ifPresent(versionTag -> {
                                    String currentVersion =
                                            versionTag.getValue().orElse("");

                                    boolean isValidCDFormat = currentVersion.equals("${changelist}")
                                            || currentVersion.equals("${revision}.${changelist}")
                                            || currentVersion.equals("${revision}-${changelist}");

                                    if (isValidCDFormat) {
                                        LOG.debug("POM version '{}' already uses valid CD format.", currentVersion);

                                        // Verify changelist property exists with SNAPSHOT value
                                        root.getChild("properties").ifPresent(props -> {
                                            if (!props.getChildren("changelist").isEmpty()) {
                                                String changelistValue = props.getChildren("changelist")
                                                        .get(0)
                                                        .getValue()
                                                        .orElse("");
                                                if (changelistValue.contains("SNAPSHOT")) {
                                                    LOG.debug(
                                                            "POM has valid CD format with SNAPSHOT changelist. Marking as already using CD.");
                                                    state.setPomAlreadyUsesCDFormat(true);
                                                }
                                            }
                                        });
                                    }
                                });
                            } else {
                                LOG.debug("POM lacks properties section.");
                                state.setPomHasProperties(false);
                            }
                        }
                    }
                }
                return tree;
            }
        };
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor(ConfigState state) {
        TreeVisitor<Tree, ExecutionContext> cdVisitor = new EnableCDVisitor(state);
        return new TreeVisitor<Tree, ExecutionContext>() {
            @Override
            public Tree visit(Tree tree, ExecutionContext ctx) {
                // A plugin without the changelist extension also lacks the incrementals profiles.
                // might-produce-incrementals flattens the deployed POM so it carries the real version.
                if (state.needsIncrementalsSetup()
                        && tree instanceof PlainText mavenConfig
                        && ArchetypeCommonFile.MAVEN_CONFIG.same(mavenConfig.getSourcePath())) {
                    tree = AddIncrementals.updateMavenConfig(mavenConfig);
                }
                Tree visited = cdVisitor.visit(tree, ctx);
                // The incrementals publisher and the released POM need the commit hash in the SCM tag
                if (state.needsIncrementalsSetup()
                        && visited instanceof Xml.Document pom
                        && ArchetypeCommonFile.POM.same(pom.getSourcePath())) {
                    visited = AddIncrementalsVisitor.useScmTagProperty(pom, ctx);
                }
                return visited;
            }
        };
    }

    /**
     * Whether an existing .mvn/extensions.xml declares the git-changelist extension
     */
    private static boolean declaresChangelistExtension(SourceFile extensions) {
        return extensions instanceof Xml.Document document
                && document.getRoot().getChildren("extension").stream()
                        .anyMatch(extension -> hasValue(extension, "groupId", "io.jenkins.tools.incrementals")
                                && hasValue(extension, "artifactId", "git-changelist-maven-extension"));
    }

    private static boolean hasValue(Xml.Tag tag, String child, String value) {
        return tag.getChildValue(child).filter(value::equals).isPresent();
    }

    @Override
    @SuppressFBWarnings(value = "VA_FORMAT_STRING_USES_NEWLINE", justification = "Newline is used for formatting")
    public Collection<SourceFile> generate(ConfigState state, ExecutionContext ctx) {
        if (!state.isPomExists()) {
            LOG.warn("No pom.xml found. Cannot generate CD workflow files.");
            return Collections.emptyList();
        }

        if (!state.isPomHasProperties()) {
            LOG.warn("POM lacks a properties section. Cannot generate CD workflow files.");
            return Collections.emptyList();
        }

        if (state.isMavenExtensionsExists() && !state.isChangelistExtensionDeclared()) {
            LOG.warn(
                    ".mvn/extensions.xml does not declare git-changelist-maven-extension. Add it, or CD releases will be built as 999999-SNAPSHOT.");
        }

        Collection<SourceFile> generatedFiles = new ArrayList<>();

        // Generate CD workflow if it doesn't exist
        if (!state.isCdWorkflowExists()) {
            LOG.debug("Generating .github/workflows/cd.yaml");
            generatedFiles.addAll(YamlParser.builder()
                    .build()
                    .parse(CD_WORKFLOW_TEMPLATE)
                    .map(brandNewFile ->
                            (SourceFile) brandNewFile.withSourcePath(ArchetypeCommonFile.WORKFLOW_CD.getPath()))
                    .collect(Collectors.toList()));
        }

        // Generate maven.config if it doesn't exist
        if (!state.isMavenConfigExists()) {
            LOG.debug("Generating .mvn/maven.config");
            String mavenConfig = (state.needsIncrementalsSetup() ? AddIncrementals.MAVEN_CONFIG_TEMPLATE : "")
                    + "-Dchangelist.format=%d.v%s";
            generatedFiles.addAll(PlainTextParser.builder()
                    .build()
                    .parse(mavenConfig)
                    .map(brandNewFile ->
                            (SourceFile) brandNewFile.withSourcePath(ArchetypeCommonFile.MAVEN_CONFIG.getPath()))
                    .collect(Collectors.toList()));
        }

        // The release version is computed by the git-changelist extension. Without it, -Dset.changelist
        // has no effect and the release is built as 999999-SNAPSHOT.
        if (state.needsIncrementalsSetup()) {
            LOG.debug("Generating .mvn/extensions.xml");
            String extensionsXml =
                    String.format(AddIncrementals.MAVEN_EXTENSIONS_TEMPLATE, Settings.getIncrementalExtensionVersion());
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
        private boolean cdWorkflowExists = false;
        private boolean mavenConfigExists = false;
        private boolean mavenExtensionsExists = false;
        private boolean changelistExtensionDeclared = false;
        private boolean dependabotExists = false;
        private boolean releaseDrafterWorkflowExists = false;
        private boolean pomExists = false;
        private boolean pomHasProperties = false;
        private boolean pomAlreadyUsesCDFormat = false;

        public boolean isCdWorkflowExists() {
            return cdWorkflowExists;
        }

        public void setCdWorkflowExists(boolean value) {
            cdWorkflowExists = value;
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

        public boolean isChangelistExtensionDeclared() {
            return changelistExtensionDeclared;
        }

        public void setChangelistExtensionDeclared(boolean value) {
            changelistExtensionDeclared = value;
        }

        /**
         * Whether the plugin will get CD but lacks the incrementals setup that CD releases need.
         * The extension and the incrementals profiles are then added together, as AddIncrementals does.
         */
        public boolean needsIncrementalsSetup() {
            return pomExists && pomHasProperties && !mavenExtensionsExists;
        }

        public boolean isDependabotExists() {
            return dependabotExists;
        }

        public void setDependabotExists(boolean value) {
            dependabotExists = value;
        }

        public boolean isReleaseDrafterWorkflowExists() {
            return releaseDrafterWorkflowExists;
        }

        public void setReleaseDrafterWorkflowExists(boolean value) {
            releaseDrafterWorkflowExists = value;
        }

        public boolean isPomExists() {
            return pomExists;
        }

        public void setPomExists(boolean value) {
            pomExists = value;
        }

        public boolean isPomHasProperties() {
            return pomHasProperties;
        }

        public void setPomHasProperties(boolean value) {
            pomHasProperties = value;
        }

        public boolean isPomAlreadyUsesCDFormat() {
            return pomAlreadyUsesCDFormat;
        }

        public void setPomAlreadyUsesCDFormat(boolean value) {
            pomAlreadyUsesCDFormat = value;
        }
    }
}
