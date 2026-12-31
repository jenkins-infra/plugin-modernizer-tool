package io.jenkins.tools.pluginmodernizer.core.recipes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.openrewrite.java.Assertions.mavenProject;
import static org.openrewrite.java.Assertions.srcMainResources;
import static org.openrewrite.maven.Assertions.pomXml;
import static org.openrewrite.test.SourceSpecs.text;

import io.jenkins.tools.pluginmodernizer.core.extractor.ArchetypeCommonFile;
import io.jenkins.tools.pluginmodernizer.core.utils.Utils;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.openrewrite.ExecutionContext;
import org.openrewrite.SourceFile;
import org.openrewrite.TreeVisitor;
import org.openrewrite.maven.MavenParser;
import org.openrewrite.test.RewriteTest;
import org.openrewrite.text.PlainText;
import org.openrewrite.xml.XmlParser;

/**
 * Test for {@link EnsureIndexJelly}.
 */
@Execution(ExecutionMode.CONCURRENT)
public class EnsureIndexJellyTest implements RewriteTest {

    @Test
    void shouldNotReplaceJellyFile() {
        rewriteRun(
                spec -> spec.executionContext(Utils.getMavenExecutionContext()).recipe(new EnsureIndexJelly()),
                text("jelly", sourceSpecs -> {
                    sourceSpecs.path(ArchetypeCommonFile.INDEX_JELLY.getPath());
                }));
    }

    @Test
    void createFromDescriptionWithAmpersand() {
        rewriteRun(
                spec -> spec.executionContext(Utils.getMavenExecutionContext()).recipe(new EnsureIndexJelly()),
                pomXml("""
                          <project>
                              <parent>
                                  <groupId>org.jenkins-ci.plugins</groupId>
                                  <artifactId>plugin</artifactId>
                                  <version>4.88</version>
                              </parent>
                              <artifactId>zap-pipeline</artifactId>
                              <description>Build &amp; Deploy</description>
                              <version>1.0.0-SNAPSHOT</version>
                              <repositories>
                                  <repository>
                                      <id>repo.jenkins-ci.org</id>
                                      <url>https://repo.jenkins-ci.org/public/</url>
                                  </repository>
                              </repositories>
                          </project>
                          """),
                text(null, """
                          <?jelly escape-by-default='true'?>
                          <div>
                             Build&amp;Deploy
                          </div>
                          """, s -> s.path(ArchetypeCommonFile.INDEX_JELLY.getPath())));
    }

    @Test
    void createFromDescriptionWithSpacedAmpersand() {
        rewriteRun(
                spec -> spec.executionContext(Utils.getMavenExecutionContext()).recipe(new EnsureIndexJelly()),
                pomXml("""
                          <project>
                              <parent>
                                  <groupId>org.jenkins-ci.plugins</groupId>
                                  <artifactId>plugin</artifactId>
                                  <version>4.88</version>
                              </parent>
                              <artifactId>zap-pipeline</artifactId>
                              <description>Control OWASP ZAP through Pipeline &amp; more</description>
                              <version>1.0.0-SNAPSHOT</version>
                              <repositories>
                                  <repository>
                                      <id>repo.jenkins-ci.org</id>
                                      <url>https://repo.jenkins-ci.org/public/</url>
                                  </repository>
                              </repositories>
                          </project>
                          """),
                text(null, """
                          <?jelly escape-by-default='true'?>
                          <div>
                             Control OWASP ZAP through Pipeline&amp;more
                          </div>
                          """, s -> s.path(ArchetypeCommonFile.INDEX_JELLY.getPath())));
    }

    @Test
    void escapeJellyTextEscapesXmlSpecialCharacters() {
        assertEquals("A &amp; B", EnsureIndexJelly.escapeJellyText("A & B"));
        assertEquals("&lt;tag&gt;", EnsureIndexJelly.escapeJellyText("<tag>"));
    }

    @Test
    void createFromDescription() {
        rewriteRun(
                spec -> spec.executionContext(Utils.getMavenExecutionContext()).recipe(new EnsureIndexJelly()),
                // language=xml
                pomXml("""
                          <project>
                              <parent>
                                  <groupId>org.jenkins-ci.plugins</groupId>
                                  <artifactId>plugin</artifactId>
                                  <version>4.88</version>
                              </parent>
                              <artifactId>empty</artifactId>
                              <description>The empty plugin</description>
                              <version>1.0.0-SNAPSHOT</version>
                              <repositories>
                                  <repository>
                                      <id>repo.jenkins-ci.org</id>
                                      <url>https://repo.jenkins-ci.org/public/</url>
                                  </repository>
                              </repositories>
                          </project>
                          """),
                text(null, """
                          <?jelly escape-by-default='true'?>
                          <div>
                             The empty plugin
                          </div>
                          """, s -> s.path(ArchetypeCommonFile.INDEX_JELLY.getPath())));
    }

    @Test
    void createNoCreateIfNotAPlugin() {
        rewriteRun(
                spec -> spec.executionContext(Utils.getMavenExecutionContext()).recipe(new EnsureIndexJelly()),
                // language=xml
                pomXml("""
                          <project>
                              <artifactId>not-plugin</artifactId>
                              <description>Not a plugin</description>
                              <groupId>org.example</groupId>
                              <version>1.0.0-SNAPSHOT</version>
                          </project>
                          """));
    }

    @Test
    void createFromArtifactIdEmptyDescription() {
        rewriteRun(
                spec -> spec.executionContext(Utils.getMavenExecutionContext()).recipe(new EnsureIndexJelly()),
                // language=xml
                pomXml("""
                          <project>
                              <parent>
                                  <groupId>org.jenkins-ci.plugins</groupId>
                                  <artifactId>plugin</artifactId>
                                  <version>4.88</version>
                              </parent>
                              <artifactId>empty</artifactId>
                              <description />
                              <version>1.0.0-SNAPSHOT</version>
                              <repositories>
                                  <repository>
                                      <id>repo.jenkins-ci.org</id>
                                      <url>https://repo.jenkins-ci.org/public/</url>
                                  </repository>
                              </repositories>
                          </project>
                          """),
                text(null, """
                          <?jelly escape-by-default='true'?>
                          <div>
                             empty
                          </div>
                          """, s -> s.path(ArchetypeCommonFile.INDEX_JELLY.getPath())));
    }

    @Test
    void createFromArtifactIdNoDescription() {
        rewriteRun(
                spec -> spec.executionContext(Utils.getMavenExecutionContext()).recipe(new EnsureIndexJelly()),
                // language=xml
                pomXml("""
                          <project>
                              <parent>
                                  <groupId>org.jenkins-ci.plugins</groupId>
                                  <artifactId>plugin</artifactId>
                                  <version>4.88</version>
                              </parent>
                              <artifactId>empty</artifactId>
                              <version>1.0.0-SNAPSHOT</version>
                              <repositories>
                                  <repository>
                                      <id>repo.jenkins-ci.org</id>
                                      <url>https://repo.jenkins-ci.org/public/</url>
                                  </repository>
                              </repositories>
                          </project>
                          """),
                text(null, """
                          <?jelly escape-by-default='true'?>
                          <div>
                             empty
                          </div>
                          """, s -> s.path("src/main/resources/index.jelly")));
    }

    @Test
    void shouldCreateMultipleNestedIndexJellies() {
        rewriteRun(
                spec -> spec.executionContext(Utils.getMavenExecutionContext()).recipe(new EnsureIndexJelly()),
                mavenProject(
                        "parent",
                        // language=xml
                        pomXml("""
              <project>
                  <groupId>org.example</groupId>
                  <artifactId>my-root</artifactId>
                  <version>0.1</version>
                  <packaging>pom</packaging>
                  <modules>
                      <module>plugin</module>
                      <module>other-plugin</module>
                      <module>not-a-plugin</module>
                  </modules>
              </project>
              """),
                        mavenProject(
                                "plugin",
                                pomXml("""
                <project>
                    <parent>
                        <groupId>org.jenkins-ci.plugins</groupId>
                        <artifactId>plugin</artifactId>
                        <version>4.86</version>
                    </parent>
                    <artifactId>plugin</artifactId>
                    <version>1.0.0-SNAPSHOT</version>
                    <repositories>
                        <repository>
                            <id>repo.jenkins-ci.org</id>
                            <url>https://repo.jenkins-ci.org/public/</url>
                        </repository>
                    </repositories>
                </project>
                """),
                                srcMainResources(text(
                                        null,
                                        """
                                                  <?jelly escape-by-default='true'?>
                                                  <div>
                                                     plugin
                                                  </div>
                                                  """,
                                        s -> s.path(ArchetypeCommonFile.INDEX_JELLY
                                                .getPath()
                                                .getFileName()
                                                .toString())))),
                        mavenProject(
                                "other-plugin",
                                pomXml("""
                <project>
                    <parent>
                        <groupId>org.jenkins-ci.plugins</groupId>
                        <artifactId>plugin</artifactId>
                        <version>4.88</version>
                    </parent>
                    <artifactId>other-plugin</artifactId>
                    <version>1.0.0-SNAPSHOT</version>
                    <repositories>
                        <repository>
                            <id>repo.jenkins-ci.org</id>
                            <url>https://repo.jenkins-ci.org/public/</url>
                        </repository>
                    </repositories>
                </project>
                """),
                                srcMainResources(text(null, """
                                                  <?jelly escape-by-default='true'?>
                                                  <div>
                                                     other-plugin
                                                  </div>
                                                  """, s -> s.path("index.jelly")))),
                        mavenProject("non-plugin", pomXml("""
                <project>
                    <groupId>org.example</groupId>
                    <artifactId>not-a-plugin</artifactId>
                    <version>1.0.0-SNAPSHOT</version>
                </project>
                """))));
    }

    @Test
    void shouldNotLeakPluginMetadataToFollowingUnresolvedPomFixture() {
        ExecutionContext ctx = Utils.getMavenExecutionContext();
        SourceFile pluginPom = MavenParser.builder()
                .build()
                .parse(ctx, """
                        <project>
                            <parent>
                                <groupId>org.jenkins-ci.plugins</groupId>
                                <artifactId>plugin</artifactId>
                                <version>4.88</version>
                            </parent>
                            <artifactId>empty</artifactId>
                            <description>The empty plugin</description>
                            <version>1.0.0-SNAPSHOT</version>
                            <repositories>
                                <repository>
                                    <id>repo.jenkins-ci.org</id>
                                    <url>https://repo.jenkins-ci.org/public/</url>
                                </repository>
                            </repositories>
                        </project>
                        """)
                .map(sf -> (SourceFile) sf.withSourcePath(ArchetypeCommonFile.POM.getPath()))
                .findFirst()
                .orElseThrow();
        SourceFile fixturePom = XmlParser.builder()
                .build()
                .parse("""
                        <project>
                            <groupId>org.example</groupId>
                            <artifactId>fixture</artifactId>
                            <version>1.0.0-SNAPSHOT</version>
                        </project>
                        """)
                .map(sf -> (SourceFile) sf.withSourcePath(Path.of("src/test/resources/sample/pom.xml")))
                .findFirst()
                .orElseThrow();

        EnsureIndexJelly recipe = new EnsureIndexJelly();
        EnsureIndexJelly.ShouldCreate acc = recipe.getInitialValue(ctx);
        TreeVisitor<?, ExecutionContext> scanner = recipe.getScanner(acc);
        // Scanning plugin POM before an unresolved fixture POM mirrors Maven reactor scan order
        scanner.visit(pluginPom, ctx);
        scanner.visit(fixturePom, ctx);

        Collection<SourceFile> generated = recipe.generate(acc, ctx);
        assertEquals(
                List.of(ArchetypeCommonFile.INDEX_JELLY.getPath()),
                generated.stream().map(SourceFile::getSourcePath).toList());
    }

    @Test
    void shouldNotCreateIndexJellyForPomPackagingAggregatorWithPluginParent() {
        rewriteRun(
                spec -> spec.executionContext(Utils.getMavenExecutionContext()).recipe(new EnsureIndexJelly()),
                mavenProject(
                        "parent",
                        // language=xml
                        pomXml("""
                                <project>
                                    <parent>
                                        <groupId>org.jenkins-ci.plugins</groupId>
                                        <artifactId>plugin</artifactId>
                                        <version>4.88</version>
                                    </parent>
                                    <artifactId>my-parent</artifactId>
                                    <version>1.0.0-SNAPSHOT</version>
                                    <packaging>pom</packaging>
                                    <modules>
                                        <module>plugin</module>
                                    </modules>
                                    <repositories>
                                        <repository>
                                            <id>repo.jenkins-ci.org</id>
                                            <url>https://repo.jenkins-ci.org/public/</url>
                                        </repository>
                                    </repositories>
                                </project>
                                """),
                        mavenProject(
                                "plugin", pomXml("""
                                        <project>
                                            <parent>
                                                <groupId>org.jenkins-ci.plugins</groupId>
                                                <artifactId>plugin</artifactId>
                                                <version>4.88</version>
                                            </parent>
                                            <artifactId>my-plugin</artifactId>
                                            <version>1.0.0-SNAPSHOT</version>
                                            <packaging>hpi</packaging>
                                            <repositories>
                                                <repository>
                                                    <id>repo.jenkins-ci.org</id>
                                                    <url>https://repo.jenkins-ci.org/public/</url>
                                                </repository>
                                            </repositories>
                                        </project>
                                        """), srcMainResources(text(null, """
                                        <?jelly escape-by-default='true'?>
                                        <div>
                                           my-plugin
                                        </div>
                                        """, s -> s.path("index.jelly"))))));
    }

    @Test
    void shouldIgnoreNonXmlPomFileAfterPluginPom() {
        ExecutionContext ctx = Utils.getMavenExecutionContext();
        SourceFile pluginPom = MavenParser.builder()
                .build()
                .parse(ctx, """
                        <project>
                            <parent>
                                <groupId>org.jenkins-ci.plugins</groupId>
                                <artifactId>plugin</artifactId>
                                <version>4.88</version>
                            </parent>
                            <artifactId>empty</artifactId>
                            <description>The empty plugin</description>
                            <version>1.0.0-SNAPSHOT</version>
                            <repositories>
                                <repository>
                                    <id>repo.jenkins-ci.org</id>
                                    <url>https://repo.jenkins-ci.org/public/</url>
                                </repository>
                            </repositories>
                        </project>
                        """)
                .map(sf -> (SourceFile) sf.withSourcePath(ArchetypeCommonFile.POM.getPath()))
                .findFirst()
                .orElseThrow();
        SourceFile plainTextPom = PlainText.builder()
                .sourcePath(Path.of("src/test/resources/template/pom.xml"))
                .text("<project><artifactId>${name}</project>")
                .build();

        EnsureIndexJelly recipe = new EnsureIndexJelly();
        EnsureIndexJelly.ShouldCreate acc = recipe.getInitialValue(ctx);
        TreeVisitor<?, ExecutionContext> scanner = recipe.getScanner(acc);
        scanner.visit(pluginPom, ctx);
        scanner.visit(plainTextPom, ctx);

        Collection<SourceFile> generated = recipe.generate(acc, ctx);
        assertEquals(
                List.of(ArchetypeCommonFile.INDEX_JELLY.getPath()),
                generated.stream().map(SourceFile::getSourcePath).toList());
    }
}
