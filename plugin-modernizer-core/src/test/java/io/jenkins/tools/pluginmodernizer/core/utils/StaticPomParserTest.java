package io.jenkins.tools.pluginmodernizer.core.utils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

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
        "2.346.3, 2.5.14, compileTests, true",
        "2.346.3, 2.5.14, generateTestStubs, true",
        "2.346.3, 2.5.14, addSources, false",
        "2.346.3, 4.0.0, compileTests, false",
        "2.479.1, 2.5.14, compileTests, false"
    })
    void detectsLegacyGroovyTestCompilation(String baseline, String groovy, String goal, boolean expected)
            throws Exception {
        Path pom = tempDir.resolve("pom.xml");
        Files.writeString(pom, """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                  <properties><jenkins.version>%s</jenkins.version></properties>
                  <dependencies><dependency><groupId>org.codehaus.groovy</groupId>
                    <artifactId>groovy-all</artifactId><version>%s</version></dependency></dependencies>
                  <build><plugins><plugin><groupId>org.codehaus.gmavenplus</groupId>
                    <artifactId>gmavenplus-plugin</artifactId><executions><execution>
                    <goals><goal>%s</goal></goals></execution></executions></plugin></plugins></build>
                </project>
                """.formatted(baseline, groovy, goal));
        assertEquals(expected, new StaticPomParser(pom.toString()).needsLegacyGroovyCompilation());
    }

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
}
