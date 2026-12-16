package io.jenkins.tools.pluginmodernizer.core.recipes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.openrewrite.groovy.Assertions.groovy;
import static org.openrewrite.maven.Assertions.pomXml;

import io.jenkins.tools.pluginmodernizer.core.extractor.ArchetypeCommonFile;
import io.jenkins.tools.pluginmodernizer.core.utils.Utils;
import java.util.Collection;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.openrewrite.SourceFile;
import org.openrewrite.test.RewriteTest;
import org.openrewrite.text.PlainText;

class CreateJenkinsFileTest implements RewriteTest {

    @Test
    void shouldAddJenkinsfileFromPomVersion() {
        rewriteRun(
                spec -> spec.executionContext(Utils.getMavenExecutionContext()).recipe(new CreateJenkinsFile()),
                // language=xml
                pomXml("""
                <?xml version="1.0" encoding="UTF-8"?>
                <project xmlns="http://maven.apache.org/POM/4.0.0" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
                    <modelVersion>4.0.0</modelVersion>
                    <parent>
                      <groupId>org.jenkins-ci.plugins</groupId>
                      <artifactId>plugin</artifactId>
                      <version>4.87</version>
                      <relativePath />
                    </parent>
                    <artifactId>plugin</artifactId>
                    <version>4.75</version>
                    <packaging>hpi</packaging>
                    <name>Test Plugin</name>
                    <properties>
                        <jenkins.version>2.452.4</jenkins.version>
                    </properties>
                    <repositories>
                        <repository>
                            <id>repo.jenkins-ci.org</id>
                            <url>https://repo.jenkins-ci.org/public/</url>
                        </repository>
                    </repositories>
                </project>
                """),
                groovy(null, """
            /*
            See the documentation for more options:
            https://github.com/jenkins-infra/pipeline-library/
            */
            buildPlugin(
                forkCount: '1C', // Run a JVM per core in tests
                useContainerAgent: true, // Set to `false` if you need to use Docker for containerized tests
                configurations: [
                    [platform: 'linux', jdk: 21],
                    [platform: 'windows', jdk: 17]
                ]
            )""", spec -> spec.path(ArchetypeCommonFile.JENKINSFILE.getPath())));
    }

    @Test
    void shouldNotAddJenkinsfileIfAlreadyPresent() {
        rewriteRun(
                spec -> spec.executionContext(Utils.getMavenExecutionContext()).recipe(new CreateJenkinsFile()),
                // language=xml
                pomXml("""
                <?xml version="1.0" encoding="UTF-8"?>
                <project xmlns="http://maven.apache.org/POM/4.0.0" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
                    <modelVersion>4.0.0</modelVersion>
                    <parent>
                      <groupId>org.jenkins-ci.plugins</groupId>
                      <artifactId>plugin</artifactId>
                      <version>4.87</version>
                      <relativePath />
                    </parent>
                    <artifactId>plugin</artifactId>
                    <version>4.75</version>
                    <packaging>hpi</packaging>
                    <properties>
                        <jenkins.version>2.452.4</jenkins.version>
                    </properties>
                    <repositories>
                      <repository>
                          <id>repo.jenkins-ci.org</id>
                          <url>https://repo.jenkins-ci.org/public/</url>
                      </repository>
                    </repositories>
                </project>
                """),
                groovy("buildPlugin()", sourceSpecs -> sourceSpecs.path(ArchetypeCommonFile.JENKINSFILE.getPath())));
    }

    @Test
    void shouldCapJdksToPluginJavaVersion() {
        rewriteRun(
                spec -> spec.executionContext(Utils.getMavenExecutionContext()).recipe(new CreateJenkinsFile()),
                pomXml("""
                <?xml version="1.0" encoding="UTF-8"?>
                <project xmlns="http://maven.apache.org/POM/4.0.0" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
                    <modelVersion>4.0.0</modelVersion>
                    <parent>
                      <groupId>org.jenkins-ci.plugins</groupId>
                      <artifactId>plugin</artifactId>
                      <version>4.87</version>
                      <relativePath />
                    </parent>
                    <artifactId>legacy-plugin</artifactId>
                    <version>1.0.0</version>
                    <packaging>hpi</packaging>
                    <properties>
                        <jenkins.version>2.452.4</jenkins.version>
                        <java.version>8</java.version>
                    </properties>
                    <repositories>
                        <repository>
                            <id>repo.jenkins-ci.org</id>
                            <url>https://repo.jenkins-ci.org/public/</url>
                        </repository>
                    </repositories>
                </project>
                """),
                groovy(null, """
            /*
            See the documentation for more options:
            https://github.com/jenkins-infra/pipeline-library/
            */
            buildPlugin(
                forkCount: '1C', // Run a JVM per core in tests
                useContainerAgent: true, // Set to `false` if you need to use Docker for containerized tests
                configurations: [
                    [platform: 'linux', jdk: 11],
                    [platform: 'windows', jdk: 8]
                ]
            )""", spec -> spec.path(ArchetypeCommonFile.JENKINSFILE.getPath())));
    }

    @Test
    void resolveBuildJavaVersionFromProperties() {
        assertEquals(8, CreateJenkinsFile.resolveBuildJavaVersion(Map.of("java.version", "8")));
        assertEquals(17, CreateJenkinsFile.resolveBuildJavaVersion(Map.of("maven.compiler.release", "17")));
        assertEquals(0, CreateJenkinsFile.resolveBuildJavaVersion(Map.of()));
        assertEquals(8, CreateJenkinsFile.resolvePluginJavaVersionForJdkCap(Map.of("java.version", "8")));
        assertEquals(17, CreateJenkinsFile.resolvePluginJavaVersionForJdkCap(Map.of("java.level", "17")));
        assertEquals(0, CreateJenkinsFile.resolvePluginJavaVersionForJdkCap(Map.of("maven.compiler.release", "11")));
    }

    @Test
    void shouldNotAddJenkinsfileIfNoJenkinsVersion() {
        rewriteRun(
                spec -> spec.executionContext(Utils.getMavenExecutionContext()).recipe(new CreateJenkinsFile()),
                // language=xml
                pomXml("""
                <?xml version="1.0" encoding="UTF-8"?>
                <project xmlns="http://maven.apache.org/POM/4.0.0" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>org.jenkins-ci.plugins</groupId>
                    <artifactId>plugin</artifactId>
                    <version>4.75</version>
                    <packaging>hpi</packaging>
                </project>
                """));
    }

    @Test
    void shouldHandleDifferentJenkinsVersions() {
        rewriteRun(
                spec -> spec.executionContext(Utils.getMavenExecutionContext()).recipe(new CreateJenkinsFile()),
                // language=xml
                pomXml("""
            <?xml version="1.0" encoding="UTF-8"?>
            <project xmlns="http://maven.apache.org/POM/4.0.0"
                     xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                     xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
                <modelVersion>4.0.0</modelVersion>
                <parent>
                  <groupId>org.jenkins-ci.plugins</groupId>
                  <artifactId>plugin</artifactId>
                  <version>4.87</version>
                  <relativePath />
                </parent>
                <artifactId>test-plugin</artifactId>
                <version>1.0.0</version>
                <packaging>hpi</packaging>
                <properties>
                    <jenkins.version>2.401.3</jenkins.version>
                </properties>
                <repositories>
                  <repository>
                      <id>repo.jenkins-ci.org</id>
                      <url>https://repo.jenkins-ci.org/public/</url>
                  </repository>
                </repositories>
            </project>
            """),
                groovy(null, """
            /*
            See the documentation for more options:
            https://github.com/jenkins-infra/pipeline-library/
            */
            buildPlugin(
                forkCount: '1C', // Run a JVM per core in tests
                useContainerAgent: true, // Set to `false` if you need to use Docker for containerized tests
                configurations: [
                    [platform: 'linux', jdk: 17],
                    [platform: 'windows', jdk: 11]
                ]
            )""", spec -> spec.path(ArchetypeCommonFile.JENKINSFILE.getPath())));
    }

    @Test
    void shouldHandleOlderJenkinsVersions() {
        rewriteRun(
                spec -> spec.executionContext(Utils.getMavenExecutionContext()).recipe(new CreateJenkinsFile()),
                // language=xml
                pomXml("""
            <?xml version="1.0" encoding="UTF-8"?>
            <project xmlns="http://maven.apache.org/POM/4.0.0"
                     xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                     xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
                <modelVersion>4.0.0</modelVersion>
                <parent>
                  <groupId>org.jenkins-ci.plugins</groupId>
                  <artifactId>plugin</artifactId>
                  <version>4.87</version>
                  <relativePath />
                </parent>
                <artifactId>test-plugin</artifactId>
                <version>1.0.0</version>
                <packaging>hpi</packaging>
                <properties>
                    <jenkins.version>2.164.3</jenkins.version>
                </properties>
                <repositories>
                  <repository>
                      <id>repo.jenkins-ci.org</id>
                      <url>https://repo.jenkins-ci.org/public/</url>
                  </repository>
              </repositories>
            </project>
            """),
                groovy(null, """
            /*
            See the documentation for more options:
            https://github.com/jenkins-infra/pipeline-library/
            */
            buildPlugin(
                forkCount: '1C', // Run a JVM per core in tests
                useContainerAgent: true, // Set to `false` if you need to use Docker for containerized tests
                configurations: [
                    [platform: 'linux', jdk: 11],
                    [platform: 'windows', jdk: 8]
                ]
            )""", spec -> spec.path(ArchetypeCommonFile.JENKINSFILE.getPath())));
    }

    @Test
    void shouldUseSameJdkForBothPlatformsWhenOnlyOneIsSupported() {
        CreateJenkinsFile recipe = new CreateJenkinsFile();
        CreateJenkinsFile.ConfigState state = new CreateJenkinsFile.ConfigState();
        state.setJenkinsVersion("2.164.0");

        Collection<SourceFile> files = recipe.generate(state, Utils.getMavenExecutionContext());

        assertEquals(1, files.size());
        PlainText jenkinsfile = (PlainText) files.iterator().next();
        assertEquals(ArchetypeCommonFile.JENKINSFILE.getPath(), jenkinsfile.getSourcePath());
        String content = jenkinsfile.getText();
        assertTrue(content.contains("[platform: 'linux', jdk: 8]"), content);
        assertTrue(content.contains("[platform: 'windows', jdk: 8]"), content);
    }
}
