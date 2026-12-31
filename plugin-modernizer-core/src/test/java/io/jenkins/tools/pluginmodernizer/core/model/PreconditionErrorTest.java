package io.jenkins.tools.pluginmodernizer.core.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.jenkins.tools.pluginmodernizer.core.config.Settings;
import io.jenkins.tools.pluginmodernizer.core.utils.StaticPomParser;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPathFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.w3c.dom.Document;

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
    }

    @Test
    void remediateParentPom1xDeclaresTheDefaultCoreOfTheNewParent() throws Exception {
        Path pom = tempDir.resolve("pom.xml");
        Files.writeString(pom, """
                <?xml version="1.0" encoding="UTF-8"?>
                <project>
                  <modelVersion>4.0.0</modelVersion>
                  <parent>
                    <groupId>org.jenkins-ci.plugins</groupId>
                    <artifactId>plugin</artifactId>
                    <version>1.532</version>
                  </parent>
                  <artifactId>nodenamecolumn</artifactId>
                </project>
                """);

        assertTrue(PreconditionError.PARENT_POM_1X.remediate(Plugin.build("nodenamecolumn", tempDir)));

        StaticPomParser remediated = new StaticPomParser(pom.toString());
        assertEquals(Settings.REMEDIATION_JENKINS_VERSION, remediated.getJenkinsVersion());
        assertEquals(Settings.REMEDIATION_PLUGIN_PARENT_VERSION, remediated.getParentVersion());
    }

    @Test
    void remediateParentPom1xKeepsANewerCoreInTheExistingProperties() throws Exception {
        Path pom = tempDir.resolve("pom.xml");
        Files.writeString(pom, """
                <?xml version="1.0" encoding="UTF-8"?>
                <project>
                  <modelVersion>4.0.0</modelVersion>
                  <parent>
                    <groupId>org.jenkins-ci.plugins</groupId>
                    <artifactId>plugin</artifactId>
                    <version>1.641</version>
                  </parent>
                  <artifactId>wwpass-plugin</artifactId>
                  <properties>
                    <java.level>7</java.level>
                  </properties>
                </project>
                """);

        assertTrue(PreconditionError.PARENT_POM_1X.remediate(Plugin.build("wwpass-plugin", tempDir)));

        String updated = Files.readString(pom);
        assertEquals(1, updated.split("<properties>", -1).length - 1);
        assertEquals("1.641", new StaticPomParser(pom.toString()).getJenkinsVersion());
    }

    @Test
    void remediateParentPom1xDeclaresTheCoreInEmptyProperties() throws Exception {
        Path pom = tempDir.resolve("pom.xml");
        Files.writeString(pom, """
                <?xml version="1.0" encoding="UTF-8"?>
                <project>
                  <modelVersion>4.0.0</modelVersion>
                  <parent>
                    <groupId>org.jenkins-ci.plugins</groupId>
                    <artifactId>plugin</artifactId>
                    <version>1.532</version>
                  </parent>
                  <artifactId>example</artifactId>
                  <properties/>
                  <profiles>
                    <profile>
                      <id>example</id>
                      <properties>
                        <skipTests>true</skipTests>
                      </properties>
                    </profile>
                  </profiles>
                </project>
                """);

        assertTrue(PreconditionError.PARENT_POM_1X.remediate(Plugin.build("example", tempDir)));

        assertEquals(Settings.REMEDIATION_JENKINS_VERSION, new StaticPomParser(pom.toString()).getJenkinsVersion());
    }

    @Test
    void remediateParentPom1xKeepsAnExistingJenkinsVersion() throws Exception {
        Path pom = tempDir.resolve("pom.xml");
        Files.writeString(pom, """
                <?xml version="1.0" encoding="UTF-8"?>
                <project>
                  <modelVersion>4.0.0</modelVersion>
                  <parent>
                    <groupId>org.jenkins-ci.plugins</groupId>
                    <artifactId>plugin</artifactId>
                    <version>1.580.1</version>
                  </parent>
                  <artifactId>example</artifactId>
                  <properties>
                    <jenkins.version>1.596.1</jenkins.version>
                  </properties>
                </project>
                """);

        assertTrue(PreconditionError.PARENT_POM_1X.remediate(Plugin.build("example", tempDir)));

        String updated = Files.readString(pom);
        assertEquals(1, updated.split("<jenkins.version>", -1).length - 1);
        assertEquals("1.596.1", new StaticPomParser(pom.toString()).getJenkinsVersion());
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
    void localFileRepositoriesAreNotReportedAsHttp() throws Exception {
        Path pom = tempDir.resolve("pom.xml");
        Files.writeString(pom, """
                <?xml version="1.0" encoding="UTF-8"?>
                <project>
                  <modelVersion>4.0.0</modelVersion>
                  <artifactId>example</artifactId>
                  <repositories>
                    <repository>
                      <id>relative-to-project</id>
                      <url>file:${project.basedir}/lib</url>
                    </repository>
                    <repository>
                      <id>absolute</id>
                      <url>file:///opt/lib</url>
                    </repository>
                  </repositories>
                </project>
                """);

        Document document =
                DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(pom.toFile());
        var xpath = XPathFactory.newInstance().newXPath();
        Plugin plugin = Plugin.build("example", tempDir);

        assertFalse(PreconditionError.MAVEN_REPOSITORIES_HTTP.isApplicable(plugin, document, xpath));
    }

    @Test
    void remediateHttpRepositoryNextToLocalFileRepository() throws Exception {
        Path pom = tempDir.resolve("pom.xml");
        Files.writeString(pom, """
                <?xml version="1.0" encoding="UTF-8"?>
                <project>
                  <modelVersion>4.0.0</modelVersion>
                  <artifactId>example</artifactId>
                  <repositories>
                    <repository>
                      <id>repo.jenkins-ci.org</id>
                      <url>http://repo.jenkins-ci.org/public/</url>
                    </repository>
                    <repository>
                      <id>local</id>
                      <url>file:${project.basedir}/lib</url>
                    </repository>
                  </repositories>
                </project>
                """);

        var documentBuilder = DocumentBuilderFactory.newInstance().newDocumentBuilder();
        var xpath = XPathFactory.newInstance().newXPath();
        Plugin plugin = Plugin.build("example", tempDir);

        assertTrue(PreconditionError.MAVEN_REPOSITORIES_HTTP.isApplicable(
                plugin, documentBuilder.parse(pom.toFile()), xpath));
        assertTrue(PreconditionError.MAVEN_REPOSITORIES_HTTP.remediate(plugin));
        assertFalse(PreconditionError.MAVEN_REPOSITORIES_HTTP.isApplicable(
                plugin, documentBuilder.parse(pom.toFile()), xpath));
        assertTrue(Files.readString(pom).contains("<url>file:${project.basedir}/lib</url>"));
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
