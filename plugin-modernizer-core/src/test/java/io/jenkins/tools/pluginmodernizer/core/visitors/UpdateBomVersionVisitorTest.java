package io.jenkins.tools.pluginmodernizer.core.visitors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.openrewrite.xml.Assertions.xml;

import io.jenkins.tools.pluginmodernizer.core.recipes.UpdateBom;
import org.junit.jupiter.api.Test;
import org.openrewrite.Recipe;
import org.openrewrite.maven.table.MavenMetadataFailures;
import org.openrewrite.test.RewriteTest;
import org.openrewrite.xml.tree.Xml;

/**
 * Tests for {@link UpdateBomVersionVisitor}.
 */
public class UpdateBomVersionVisitorTest implements RewriteTest {

    private static Recipe updateBomVisitorRecipe() {
        return RewriteTest.toRecipe(() -> new UpdateBomVersionVisitor(new MavenMetadataFailures(new UpdateBom())));
    }

    @Test
    void resolvesNestedProperties() {
        Xml.Tag properties = Xml.Tag.build("""
                <properties>
                  <jenkins.baseline>2.479</jenkins.baseline>
                  <bom>${jenkins.baseline}.x</bom>
                </properties>
                """);
        assertEquals("bom-2.479.x", UpdateBomVersionVisitor.resolveProperties("bom-${bom}", properties));
    }

    @Test
    void keepsUnknownPropertyUnresolved() {
        Xml.Tag properties = Xml.Tag.build("""
                <properties>
                  <bom>${missing}.x</bom>
                </properties>
                """);
        assertEquals("bom-${missing}.x", UpdateBomVersionVisitor.resolveProperties("bom-${bom}", properties));
    }

    @Test
    void stopsOnPropertyCycle() {
        Xml.Tag properties = Xml.Tag.build("""
                <properties>
                  <a>${b}</a>
                  <b>x${a}</b>
                </properties>
                """);
        assertEquals("bom-x${a}", UpdateBomVersionVisitor.resolveProperties("bom-${a}", properties));
    }

    @Test
    void skipsWhenVersionPropertyMissingFromProperties() {
        rewriteRun(
                spec -> spec.recipe(updateBomVisitorRecipe()),
                xml("""
                        <project>
                          <properties>
                            <jenkins.version>2.440.3</jenkins.version>
                          </properties>
                          <dependencyManagement>
                            <dependencies>
                              <dependency>
                                <groupId>io.jenkins.tools.bom</groupId>
                                <artifactId>bom-2.440.x</artifactId>
                                <version>${bom.version}</version>
                                <type>pom</type>
                                <scope>import</scope>
                              </dependency>
                            </dependencies>
                          </dependencyManagement>
                        </project>
                        """));
    }

    @Test
    void skipsWhenVersionPropertyIsEmpty() {
        rewriteRun(
                spec -> spec.recipe(updateBomVisitorRecipe()),
                xml("""
                        <project>
                          <properties>
                            <bom.version/>
                          </properties>
                          <dependencyManagement>
                            <dependencies>
                              <dependency>
                                <groupId>io.jenkins.tools.bom</groupId>
                                <artifactId>bom-2.440.x</artifactId>
                                <version>${bom.version}</version>
                                <type>pom</type>
                                <scope>import</scope>
                              </dependency>
                            </dependencies>
                          </dependencyManagement>
                        </project>
                        """));
    }

    @Test
    void skipsWhenBomVersionTagMissing() {
        rewriteRun(
                spec -> spec.recipe(updateBomVisitorRecipe()),
                xml("""
                        <project>
                          <dependencyManagement>
                            <dependencies>
                              <dependency>
                                <groupId>io.jenkins.tools.bom</groupId>
                                <artifactId>bom-2.440.x</artifactId>
                                <type>pom</type>
                                <scope>import</scope>
                              </dependency>
                            </dependencies>
                          </dependencyManagement>
                        </project>
                        """));
    }

    @Test
    void skipsWhenBomArtifactIdOrVersionTagEmpty() {
        rewriteRun(
                spec -> spec.recipe(updateBomVisitorRecipe()),
                xml("""
                        <project>
                          <dependencyManagement>
                            <dependencies>
                              <dependency>
                                <groupId>io.jenkins.tools.bom</groupId>
                                <artifactId/>
                                <version/>
                                <type>pom</type>
                                <scope>import</scope>
                              </dependency>
                            </dependencies>
                          </dependencyManagement>
                        </project>
                        """));
    }
}
