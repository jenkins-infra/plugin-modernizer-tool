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

    @Test
    void readsPluginJavaMajorFromJavaVersion() throws Exception {
        Path pom = tempDir.resolve("pom.xml");
        Files.writeString(pom, """
                <project>
                  <properties>
                    <java.version>21</java.version>
                  </properties>
                </project>
                """);
        assertEquals(21, new StaticPomParser(pom.toString()).getPluginJavaMajor());
    }

    @Test
    void prefersCompilerReleaseOverStaleJavaVersion() throws Exception {
        Path pom = tempDir.resolve("pom.xml");
        Files.writeString(pom, """
                <project>
                  <properties>
                    <java.version>8</java.version>
                    <maven.compiler.release>21</maven.compiler.release>
                  </properties>
                </project>
                """);
        assertEquals(21, new StaticPomParser(pom.toString()).getPluginJavaMajor());
    }

    @Test
    void readsPluginJavaMajorFromJavaLevelOneDotEight() throws Exception {
        Path pom = tempDir.resolve("pom.xml");
        Files.writeString(pom, """
                <project>
                  <properties>
                    <java.level>1.8</java.level>
                  </properties>
                </project>
                """);
        assertEquals(8, new StaticPomParser(pom.toString()).getPluginJavaMajor());
    }
}
