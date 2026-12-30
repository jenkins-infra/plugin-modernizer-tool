package io.jenkins.tools.pluginmodernizer.core.utils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.jenkins.tools.pluginmodernizer.core.model.ModernizerException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@Execution(ExecutionMode.CONCURRENT)
public class StaticPomParserTest {

    @TempDir
    private Path tempDir;

    @ParameterizedTest
    @CsvSource({
        "org.jenkins-ci.plugins, plugin, 1.532.2, true",
        "org.jenkins-ci.plugins, plugin, 2.12, true",
        "org.jenkins-ci.plugins, plugin, 3.57, false",
        "org.jenkins-ci.plugins, plugin, 4.51, false",
        "org.jenkins-ci.plugins, plugin, 5.28, false",
        "io.jenkins.plugins, my-aggregator, 2.0, false",
    })
    public void testHasPluginParentBelow3(String groupId, String artifactId, String version, boolean expected)
            throws Exception {
        Path pom = tempDir.resolve("pom.xml");
        Files.writeString(pom, """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                  <modelVersion>4.0.0</modelVersion>
                  <parent>
                    <groupId>%s</groupId>
                    <artifactId>%s</artifactId>
                    <version>%s</version>
                  </parent>
                  <artifactId>example</artifactId>
                </project>
                """.formatted(groupId, artifactId, version));
        assertEquals(expected, new StaticPomParser(pom.toString()).hasPluginParentBelow3());
    }

    @Test
    public void testHasPluginParentBelow3WithoutParent() throws Exception {
        Path pom = tempDir.resolve("pom.xml");
        Files.writeString(pom, """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                  <modelVersion>4.0.0</modelVersion>
                  <artifactId>example</artifactId>
                </project>
                """);
        assertFalse(new StaticPomParser(pom.toString()).hasPluginParentBelow3());
    }

    @Test
    void shouldParseAllSupportedElements() throws Exception {
        // language=xml
        String pom = """
                <project>
                    <artifactId>my-plugin</artifactId>
                    <packaging>hpi</packaging>
                    <scm>
                        <connection>scm:git:https://github.com/jenkinsci/my-plugin.git</connection>
                    </scm>
                    <properties>
                        <jenkins.version>2.479.1</jenkins.version>
                        <jenkins.baseline>2.479</jenkins.baseline>
                        <gitHubRepo>jenkinsci/my-plugin</gitHubRepo>
                    </properties>
                </project>
                """;
        Path pomPath = tempDir.resolve("pom.xml");
        Files.writeString(pomPath, pom);

        StaticPomParser parser = new StaticPomParser(pomPath.toString());
        assertEquals("my-plugin", parser.getArtifactId());
        assertEquals("hpi", parser.getPackaging());
        assertEquals("scm:git:https://github.com/jenkinsci/my-plugin.git", parser.getScmConnectionProperty());
        assertEquals("2.479.1", parser.getJenkinsVersion());
        assertEquals("2.479", parser.getBaseline());
        assertEquals("jenkinsci/my-plugin", parser.getGithubRepoProperty());
    }

    @ParameterizedTest
    @CsvSource(
            nullValues = "null",
            value = {
                "<jenkins.version>2.479.1</jenkins.version>, 2.479.1",
                "<jenkins.baseline>2.568</jenkins.baseline><jenkins.version>${jenkins.baseline}.3</jenkins.version>, 2.568.3",
                "<jenkins.version>${jenkins.baseline}.3</jenkins.version>, ${jenkins.baseline}.3",
                "<jenkins.baseline>2.568</jenkins.baseline>, null",
            })
    void shouldResolveJenkinsBaseline(String properties, String expected) throws Exception {
        Path pom = tempDir.resolve("pom.xml");
        Files.writeString(pom, "<project><properties>" + properties + "</properties></project>");
        assertEquals(expected, new StaticPomParser(pom.toString()).getResolvedJenkinsVersion());
    }

    @ParameterizedTest
    @CsvSource(
            nullValues = "null",
            value = {
                "<artifactId>root</artifactId>, pom.xml",
                "<artifactId>root</artifactId><relativePath>..</relativePath>, pom.xml",
                "<artifactId>bom</artifactId><relativePath>../bom/pom.xml</relativePath>, bom/pom.xml",
                "<artifactId>root</artifactId><relativePath/>, null",
                "<artifactId>plugin</artifactId>, null",
                "<artifactId>root</artifactId><relativePath>../missing</relativePath>, null",
                "<artifactId>broken</artifactId><relativePath>../broken</relativePath>, null",
            })
    void shouldFindLocalParentPom(String parent, String expected) throws Exception {
        Files.writeString(tempDir.resolve("pom.xml"), "<project><artifactId>root</artifactId></project>");
        Files.writeString(
                Files.createDirectory(tempDir.resolve("bom")).resolve("pom.xml"),
                "<project><artifactId>bom</artifactId></project>");
        Files.writeString(Files.createDirectory(tempDir.resolve("broken")).resolve("pom.xml"), "<project>");
        Path pom = Files.createDirectory(tempDir.resolve("module")).resolve("pom.xml");
        Files.writeString(pom, "<project><parent>" + parent + "</parent></project>");

        assertEquals(
                expected == null ? null : tempDir.resolve(expected).toAbsolutePath(),
                new StaticPomParser(pom.toString()).getLocalParentPom());
    }

    @ParameterizedTest
    @CsvSource({
        "g, 1.0, <groupId>g</groupId><version>1.0</version>, true",
        "g, 1.0, <groupId>other</groupId><version>1.0</version>, false",
        "g, 1.0, <groupId>g</groupId><version>2.0</version>, false",
        "g, 1.0, <groupId>g</groupId><version>${revision}</version>, false",
        "g, ${revision}, <groupId>g</groupId><version>${revision}</version>, true",
        "g, ${revision}${changelist}, <groupId>g</groupId><version>${revision}${changelist}</version>, true",
        "g, 1.0, <parent><groupId>g</groupId><version>1.0</version></parent>, true",
        "g, 1.0, <parent><groupId>g</groupId><version>3.0</version></parent><version>1.0</version>, true",
        "g, 1.0, <parent><groupId>other</groupId><version>1.0</version></parent>, false",
    })
    void shouldCheckCoordinatesOfLocalParentPom(String groupId, String version, String root, boolean found)
            throws Exception {
        Path rootPom = tempDir.resolve("pom.xml");
        Files.writeString(rootPom, "<project>" + root + "<artifactId>root</artifactId></project>");
        Path pom = Files.createDirectory(tempDir.resolve("module")).resolve("pom.xml");
        Files.writeString(
                pom,
                "<project><parent><groupId>" + groupId + "</groupId><artifactId>root</artifactId><version>" + version
                        + "</version></parent></project>");

        assertEquals(found ? rootPom.toAbsolutePath() : null, new StaticPomParser(pom.toString()).getLocalParentPom());
    }

    @Test
    void shouldNotFindLocalParentPomWithoutParent() throws Exception {
        Path pom = tempDir.resolve("pom.xml");
        Files.writeString(pom, "<project/>");
        assertNull(new StaticPomParser(pom.toString()).getLocalParentPom());
    }

    @Test
    void shouldNotMatchScmConnectionUnderProperties() throws Exception {
        // language=xml
        String pom = """
                <project>
                    <properties>
                        <scm>
                            <connection>scm:git:https://github.com/jenkinsci/wrong-location.git</connection>
                        </scm>
                    </properties>
                </project>
                """;
        Path pomPath = tempDir.resolve("pom.xml");
        Files.writeString(pomPath, pom);

        StaticPomParser parser = new StaticPomParser(pomPath.toString());
        assertNull(parser.getScmConnectionProperty());
    }

    @Test
    void shouldReturnNullWhenElementsMissing() throws Exception {
        // language=xml
        String pom = """
                <project>
                </project>
                """;
        Path pomPath = tempDir.resolve("pom.xml");
        Files.writeString(pomPath, pom);

        StaticPomParser parser = new StaticPomParser(pomPath.toString());
        assertNull(parser.getArtifactId());
        assertNull(parser.getPackaging());
        assertNull(parser.getScmConnectionProperty());
        assertNull(parser.getJenkinsVersion());
        assertNull(parser.getBaseline());
        assertNull(parser.getGithubRepoProperty());
    }

    @Test
    void shouldReturnNullWhenElementsAreEmptyOrBlank() throws Exception {
        // language=xml
        String pom = """
                <project>
                    <artifactId>   </artifactId>
                    <packaging></packaging>
                    <scm>
                        <connection>  </connection>
                    </scm>
                    <properties>
                        <jenkins.version></jenkins.version>
                        <jenkins.baseline>   </jenkins.baseline>
                        <gitHubRepo></gitHubRepo>
                    </properties>
                </project>
                """;
        Path pomPath = tempDir.resolve("pom.xml");
        Files.writeString(pomPath, pom);

        StaticPomParser parser = new StaticPomParser(pomPath.toString());
        assertNull(parser.getArtifactId());
        assertNull(parser.getPackaging());
        assertNull(parser.getScmConnectionProperty());
        assertNull(parser.getJenkinsVersion());
        assertNull(parser.getBaseline());
        assertNull(parser.getGithubRepoProperty());
    }

    @Test
    void shouldThrowWhenPomFileDoesNotExist() {
        Path missing = tempDir.resolve("missing-pom.xml");
        assertThrows(ModernizerException.class, () -> new StaticPomParser(missing.toString()));
    }
}
