package io.jenkins.tools.pluginmodernizer.core.recipes;

import static org.openrewrite.maven.Assertions.pomXml;
import static org.openrewrite.test.SourceSpecs.text;

import io.jenkins.tools.pluginmodernizer.core.extractor.ArchetypeCommonFile;
import io.jenkins.tools.pluginmodernizer.core.utils.Utils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.openrewrite.test.RewriteTest;

/**
 * Test for {@code io.jenkins.tools.pluginmodernizer.FixJellyIssues}.
 */
@Execution(ExecutionMode.CONCURRENT)
class FixJellyIssuesTest implements RewriteTest {

    private static final String PLUGIN_POM = """
            <?xml version="1.0" encoding="UTF-8"?>
            <project xmlns="http://maven.apache.org/POM/4.0.0" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance" xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 http://maven.apache.org/maven-v4_0_0.xsd">
              <modelVersion>4.0.0</modelVersion>
              <parent>
                <groupId>org.jenkins-ci.plugins</groupId>
                <artifactId>plugin</artifactId>
                <version>4.88</version>
                <relativePath />
              </parent>
              <artifactId>report-info</artifactId>
              <version>${changelist}</version>
              <packaging>hpi</packaging>
              <description>Report info plugin</description>
              <repositories>
                <repository>
                  <id>repo.jenkins-ci.org</id>
                  <url>https://repo.jenkins-ci.org/public/</url>
                </repository>
              </repositories>
            </project>""";

    private static final String JELLY_WITHOUT_DECLARATION = """
            <div>
               Report info plugin
            </div>
            """;

    private static final String JELLY_WITH_DECLARATION_AND_NEWLINE = """
            <?jelly escape-by-default='true'?>
            <div>
               Report info plugin
            </div>""" + "\n";

    private static final String JELLY_WITH_DECLARATION_WITHOUT_NEWLINE = """
            <?jelly escape-by-default='true'?>
            <div>
               Report info plugin
            </div>""";

    /**
     * Regression test for <a href="https://github.com/jenkins-infra/plugin-modernizer-tool/issues/699">#699</a>.
     */
    @Test
    void fixJellyIssuesPreservesNewlineAtEndOfFile() {
        rewriteRun(
                spec -> spec.executionContext(Utils.getMavenExecutionContext())
                        .recipeFromResource(
                                "/META-INF/rewrite/recipes.yml", "io.jenkins.tools.pluginmodernizer.FixJellyIssues")
                        .cycles(2)
                        .expectedCyclesThatMakeChanges(1),
                // language=xml
                pomXml(PLUGIN_POM, s -> s.noTrim()),
                text(JELLY_WITHOUT_DECLARATION, JELLY_WITH_DECLARATION_AND_NEWLINE, s -> s.path(
                                ArchetypeCommonFile.INDEX_JELLY.getPath())
                        .noTrim()));
    }

    /**
     * The Jelly line goes after an XML declaration, so the file stays valid XML.
     */
    @Test
    void fixJellyIssuesKeepsTheXmlDeclarationFirst() {
        rewriteRun(
                spec -> spec.executionContext(Utils.getMavenExecutionContext())
                        .recipeFromResource(
                                "/META-INF/rewrite/recipes.yml", "io.jenkins.tools.pluginmodernizer.FixJellyIssues")
                        .cycles(2)
                        .expectedCyclesThatMakeChanges(1),
                // language=xml
                pomXml(PLUGIN_POM, s -> s.noTrim()),
                text(
                        "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<div>\n   Report info plugin\n</div>\n",
                        "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<?jelly escape-by-default='true'?>\n<div>\n"
                                + "   Report info plugin\n</div>\n",
                        s -> s.path(ArchetypeCommonFile.INDEX_JELLY.getPath()).noTrim()));
    }

    /**
     * The description is escaped when index.jelly is created, so the file is valid XML.
     */
    @Test
    void fixJellyIssuesEscapesTheDescriptionInANewIndexJelly() {
        String pom = PLUGIN_POM.replace("Report info plugin", "Build &amp; Deploy") + "\n";
        rewriteRun(
                spec -> spec.executionContext(Utils.getMavenExecutionContext())
                        .recipeFromResource(
                                "/META-INF/rewrite/recipes.yml", "io.jenkins.tools.pluginmodernizer.FixJellyIssues"),
                // language=xml
                pomXml(pom, s -> s.noTrim()),
                text(null, """
                        <?jelly escape-by-default='true'?>
                        <div>
                           Build&amp;Deploy
                        </div>
                        """, s -> s.path(ArchetypeCommonFile.INDEX_JELLY.getPath())
                        .noTrim()));
    }

    /**
     * Shows that the rewrite-jenkins {@code AddJellyXmlDeclaration} recipe alone does not guarantee a trailing newline.
     */
    @Test
    void addJellyXmlDeclarationAloneDoesNotEnsureTrailingNewline() {
        rewriteRun(
                spec -> spec.executionContext(Utils.getMavenExecutionContext())
                        .recipe(new org.openrewrite.jenkins.AddJellyXmlDeclaration()),
                // language=xml
                pomXml(PLUGIN_POM),
                text(
                        JELLY_WITHOUT_DECLARATION,
                        JELLY_WITH_DECLARATION_WITHOUT_NEWLINE,
                        s -> s.path(ArchetypeCommonFile.INDEX_JELLY.getPath())));
    }

    /**
     * Only Jelly files are changed, also if other files have no newline at the end.
     */
    @Test
    void fixJellyIssuesLeavesOtherFilesAlone() {
        rewriteRun(
                spec -> spec.executionContext(Utils.getMavenExecutionContext())
                        .recipeFromResource(
                                "/META-INF/rewrite/recipes.yml", "io.jenkins.tools.pluginmodernizer.FixJellyIssues"),
                text("body { margin: 0; }", s -> s.path("src/main/webapp/main.css")
                        .noTrim()),
                text("{}", s -> s.path("src/test/resources/data.json").noTrim()));
    }
}
