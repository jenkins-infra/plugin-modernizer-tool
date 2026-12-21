package io.jenkins.tools.pluginmodernizer.core.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.jenkins.tools.pluginmodernizer.core.config.Settings;
import io.jenkins.tools.pluginmodernizer.core.utils.StaticPomParser;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.w3c.dom.Document;
import org.xml.sax.InputSource;

/**
 * Test for {@link PreconditionError}.
 */
@Execution(ExecutionMode.CONCURRENT)
public class PreconditionErrorTest {

    @TempDir
    Path tempDir;

    @Test
    void detectAndRemediateParentPom1xAddsRelativePath() throws Exception {
        Path pom = tempDir.resolve("pom.xml");
        Files.writeString(pom, """
                <?xml version="1.0" encoding="UTF-8"?>
                <project>
                  <modelVersion>4.0.0</modelVersion>
                  <parent>
                    <groupId>org.jenkins-ci.plugins</groupId>
                    <artifactId>plugin</artifactId>
                    <version>1.399</version>
                  </parent>
                  <artifactId>AnchorChain</artifactId>
                </project>
                """);

        Document document =
                DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(pom.toFile());
        var xpath = XPathFactory.newInstance().newXPath();

        Plugin plugin = Plugin.build("AnchorChain", tempDir);
        assertTrue(PreconditionError.PARENT_POM_1X.isApplicable(plugin, document, xpath));

        assertTrue(PreconditionError.PARENT_POM_1X.remediate(plugin));

        String updated = Files.readString(pom);
        assertTrue(updated.contains("<version>" + Settings.REMEDIATION_PLUGIN_PARENT_VERSION + "</version>"));
        assertTrue(updated.contains("<relativePath />") || updated.contains("<relativePath/>"));
        assertFalse(updated.contains("<version>1.399</version>"));
        // 1.399 is older than the remediation parent can build against, so its default core is declared
        assertEquals(Settings.REMEDIATION_JENKINS_VERSION, new StaticPomParser(pom.toString()).getJenkinsVersion());
    }

    @Test
    void remediateParentPom1xKeepsANewerCoreInExistingProperties() throws Exception {
        Path pom = tempDir.resolve("pom.xml");
        Files.writeString(pom, """
                <?xml version="1.0" encoding="UTF-8"?>
                <project>
                  <modelVersion>4.0.0</modelVersion>
                  <parent>
                    <groupId>org.jenkins-ci.plugins</groupId>
                    <artifactId>plugin</artifactId>
                    <version>1.651.3</version>
                    <relativePath />
                  </parent>
                  <artifactId>example</artifactId>
                  <properties>
                    <java.level>7</java.level>
                  </properties>
                  <profiles>
                    <profile>
                      <id>other</id>
                      <properties>
                        <skipTests>true</skipTests>
                      </properties>
                    </profile>
                  </profiles>
                </project>
                """);

        Plugin plugin = Plugin.build("example", tempDir);
        assertTrue(PreconditionError.PARENT_POM_1X.remediate(plugin));

        String updated = Files.readString(pom);
        assertEquals(1, updated.split("<jenkins.version>", -1).length - 1);
        assertEquals("1.651.3", new StaticPomParser(pom.toString()).getJenkinsVersion());
        assertTrue(updated.contains("<id>other</id>\n      <properties>\n        <skipTests>"));
    }

    @Test
    void remediateParentPom1xKeepsDeclaredJenkinsVersion() throws Exception {
        Path pom = tempDir.resolve("pom.xml");
        Files.writeString(pom, """
                <?xml version="1.0" encoding="UTF-8"?>
                <project>
                  <modelVersion>4.0.0</modelVersion>
                  <parent>
                    <groupId>org.jenkins-ci.plugins</groupId>
                    <artifactId>plugin</artifactId>
                    <version>1.580</version>
                    <relativePath />
                  </parent>
                  <artifactId>example</artifactId>
                  <properties>
                    <jenkins.version>1.642.4</jenkins.version>
                  </properties>
                </project>
                """);

        Plugin plugin = Plugin.build("example", tempDir);
        assertTrue(PreconditionError.PARENT_POM_1X.remediate(plugin));

        assertEquals("1.642.4", new StaticPomParser(pom.toString()).getJenkinsVersion());
        assertEquals(1, Files.readString(pom).split("<jenkins.version>", -1).length - 1);
    }

    @Test
    void addJenkinsVersionPropertySkipsPluginConfigurationProperties() throws Exception {
        String updated = PreconditionError.addJenkinsVersionProperty("""
                <project>
                  <parent>
                    <version>2.37</version>
                  </parent>
                  <build>
                    <plugins>
                      <plugin>
                        <artifactId>maven-surefire-plugin</artifactId>
                        <configuration>
                          <properties>
                            <property>
                              <name>listener</name>
                            </property>
                          </properties>
                        </configuration>
                      </plugin>
                    </plugins>
                  </build>
                </project>
                """, "1.625.3");

        assertEquals("1.625.3", jenkinsVersion(updated));
        assertEquals(1, count(updated, "/project/properties"));
        assertEquals(0, count(updated, "//configuration/properties/jenkins.version"));
    }

    @Test
    void addJenkinsVersionPropertySkipsCommentedOutProperties() throws Exception {
        String updated = PreconditionError.addJenkinsVersionProperty("""
                <project>
                  <parent>
                    <version>2.37</version>
                  </parent>
                  <!--
                  <properties>
                    <jenkins.version>1.400</jenkins.version>
                  </properties>
                  -->
                  <artifactId>example</artifactId>
                </project>
                """, "1.625.3");

        assertEquals("1.625.3", jenkinsVersion(updated));
        assertEquals(1, count(updated, "/project/properties"));
        assertTrue(updated.contains("<jenkins.version>1.400</jenkins.version>"));
    }

    @Test
    void addJenkinsVersionPropertyIgnoresAJenkinsVersionOnlyInAProfile() throws Exception {
        String updated = PreconditionError.addJenkinsVersionProperty("""
                <project>
                  <parent>
                    <version>2.37</version>
                  </parent>
                  <profiles>
                    <profile>
                      <properties>
                        <jenkins.version>2.0</jenkins.version>
                      </properties>
                    </profile>
                  </profiles>
                  <properties>
                    <java.level>7</java.level>
                  </properties>
                </project>
                """, "1.625.3");

        assertEquals("1.625.3", jenkinsVersion(updated));
        assertEquals(1, count(updated, "/project/properties"));
        assertEquals(1, count(updated, "/project/properties/java.level"));
        assertTrue(updated.contains("<jenkins.version>2.0</jenkins.version>"));
    }

    @Test
    void addJenkinsVersionPropertyExpandsEmptyProjectProperties() throws Exception {
        String updated = PreconditionError.addJenkinsVersionProperty("""
                <project>
                  <parent>
                    <version>2.37</version>
                  </parent>
                  <properties/>
                </project>
                """, "1.625.3");

        assertFalse(updated.contains("<properties/>"));
        assertEquals(1, count(updated, "/project/properties"));
        assertEquals("1.625.3", jenkinsVersion(updated));
    }

    @Test
    void addJenkinsVersionPropertyKeepsProjectJenkinsVersion() {
        String pom = """
                <project>
                  <properties>
                    <!-- core -->
                    <jenkins.version>1.642.4</jenkins.version>
                  </properties>
                </project>
                """;

        assertEquals(pom, PreconditionError.addJenkinsVersionProperty(pom, "1.625.3"));
    }

    @Test
    void addJenkinsVersionPropertyCreatesProjectPropertiesWhenOnlyAProfileHasSome() throws Exception {
        String updated = PreconditionError.addJenkinsVersionProperty("""
                <project>
                  <parent>
                    <version>2.37</version>
                  </parent>
                  <profiles>
                    <profile>
                      <properties>
                        <skipTests>true</skipTests>
                      </properties>
                    </profile>
                  </profiles>
                </project>
                """, "1.625.3");

        assertEquals("1.625.3", jenkinsVersion(updated));
        assertEquals(1, count(updated, "/project/properties"));
        assertEquals(1, count(updated, "/project/profiles/profile/properties/skipTests"));
    }

    @Test
    void addJenkinsVersionPropertyHandlesAnAttributeWithAGreaterThanSign() throws Exception {
        String updated = PreconditionError.addJenkinsVersionProperty("""
                <project>
                  <parent>
                    <version>2.37</version>
                  </parent>
                  <build>
                    <plugins>
                      <plugin>
                        <artifactId>maven-antrun-plugin</artifactId>
                        <configuration>
                          <target>
                            <echo message="copy -> target"/>
                          </target>
                        </configuration>
                      </plugin>
                    </plugins>
                  </build>
                  <properties>
                    <java.level>7</java.level>
                  </properties>
                </project>
                """, "1.625.3");

        assertEquals("1.625.3", jenkinsVersion(updated));
        assertEquals(1, count(updated, "/project/properties"));
        assertTrue(updated.contains("<echo message=\"copy -> target\"/>"));
    }

    @Test
    void addJenkinsVersionPropertyKeepsCrlfLineEndings() throws Exception {
        String pom = "<project>\r\n  <parent>\r\n    <version>2.37</version>\r\n  </parent>\r\n"
                + "  <properties>\r\n    <java.level>7</java.level>\r\n  </properties>\r\n</project>\r\n";

        String updated = PreconditionError.addJenkinsVersionProperty(pom, "1.625.3");

        assertEquals("1.625.3", jenkinsVersion(updated));
        assertFalse(updated.matches("(?s).*[^\r]\n.*"), "Mixed line endings in:\n" + updated);
    }

    @Test
    void addJenkinsVersionPropertyKeepsTabIndentation() throws Exception {
        String pom = "<project>\n\t<parent>\n\t\t<version>2.37</version>\n\t</parent>\n"
                + "\t<properties>\n\t\t<java.level>7</java.level>\n\t</properties>\n</project>\n";

        String updated = PreconditionError.addJenkinsVersionProperty(pom, "1.625.3");

        assertEquals("1.625.3", jenkinsVersion(updated));
        assertTrue(updated.contains("\n\t\t<jenkins.version>1.625.3</jenkins.version>"), updated);
    }

    private String jenkinsVersion(String pom) throws Exception {
        Path file = Files.createTempFile(tempDir, "pom", ".xml");
        Files.writeString(file, pom);
        return new StaticPomParser(file.toString()).getJenkinsVersion();
    }

    private static int count(String pom, String path) throws Exception {
        Document document =
                DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new InputSource(new StringReader(pom)));
        return ((Double) XPathFactory.newInstance()
                        .newXPath()
                        .evaluate("count(" + path + ")", document, XPathConstants.NUMBER))
                .intValue();
    }

    @Test
    void detectHttpPluginRepositories() throws Exception {
        Path pom = tempDir.resolve("pom.xml");
        Files.writeString(pom, """
                <?xml version="1.0" encoding="UTF-8"?>
                <project>
                  <modelVersion>4.0.0</modelVersion>
                  <parent>
                    <groupId>org.jenkins-ci.plugins</groupId>
                    <artifactId>plugin</artifactId>
                    <version>4.88</version>
                    <relativePath />
                  </parent>
                  <artifactId>example</artifactId>
                  <pluginRepositories>
                    <pluginRepository>
                      <id>repo.jenkins-ci.org</id>
                      <url>http://repo.jenkins-ci.org/public/</url>
                    </pluginRepository>
                  </pluginRepositories>
                </project>
                """);

        Document document =
                DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(pom.toFile());
        var xpath = XPathFactory.newInstance().newXPath();

        Plugin plugin = Plugin.build("example", tempDir);
        assertTrue(PreconditionError.MAVEN_REPOSITORIES_HTTP.isApplicable(plugin, document, xpath));
        assertTrue(PreconditionError.MAVEN_REPOSITORIES_HTTP.remediate(plugin));
        assertTrue(Files.readString(pom).contains("<url>https://repo.jenkins-ci.org/public/</url>"));
    }

    @Test
    void detectAndRemediateMissingMavenConfig() throws Exception {
        Path pom = tempDir.resolve("pom.xml");
        Files.writeString(pom, """
                <?xml version="1.0" encoding="UTF-8"?>
                <project>
                  <modelVersion>4.0.0</modelVersion>
                  <artifactId>example</artifactId>
                </project>
                """);

        Document document =
                DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(pom.toFile());
        var xpath = XPathFactory.newInstance().newXPath();
        Plugin plugin = Plugin.build("example", tempDir);

        assertTrue(PreconditionError.MISSING_MAVEN_CONFIG.isApplicable(plugin, document, xpath));
        assertTrue(PreconditionError.MISSING_MAVEN_CONFIG.remediate(plugin));

        Path mavenConfig = tempDir.resolve(".mvn/maven.config");
        assertTrue(Files.isRegularFile(mavenConfig));
        assertTrue(Files.readString(mavenConfig).isEmpty());
        assertFalse(PreconditionError.MISSING_MAVEN_CONFIG.isApplicable(plugin, document, xpath));
    }

    @Test
    void existingMavenConfigIsNotAPreconditionError() throws Exception {
        Path pom = tempDir.resolve("pom.xml");
        Files.writeString(pom, "<project><modelVersion>4.0.0</modelVersion></project>");
        Files.createDirectories(tempDir.resolve(".mvn"));
        Files.writeString(tempDir.resolve(".mvn/maven.config"), "-Pconsume-incrementals\n");

        Document document =
                DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(pom.toFile());
        var xpath = XPathFactory.newInstance().newXPath();
        Plugin plugin = Plugin.build("example", tempDir);

        assertFalse(PreconditionError.MISSING_MAVEN_CONFIG.isApplicable(plugin, document, xpath));
    }
}
