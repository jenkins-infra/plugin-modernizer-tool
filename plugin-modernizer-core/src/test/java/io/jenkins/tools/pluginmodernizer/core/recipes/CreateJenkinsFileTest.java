package io.jenkins.tools.pluginmodernizer.core.recipes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.openrewrite.groovy.Assertions.groovy;
import static org.openrewrite.maven.Assertions.pomXml;

import io.jenkins.tools.pluginmodernizer.core.extractor.ArchetypeCommonFile;
import io.jenkins.tools.pluginmodernizer.core.utils.Utils;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.openrewrite.SourceFile;
import org.openrewrite.test.RewriteTest;
import org.openrewrite.text.PlainText;

class CreateJenkinsFileTest implements RewriteTest {

    @ParameterizedTest
    @ValueSource(strings = {"pom.xml", "test-plugin/pom.xml"})
    void shouldAddJenkinsfileFromPomVersion(String pomPath) {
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
                """, spec -> spec.path(Path.of(pomPath))),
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
    void prefersTheResolvedRootVersionOverTheModuleVersion() {
        String pom = """
                <project>
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>org.example</groupId>
                    <artifactId>%s</artifactId>
                    <version>1.0</version>
                    <packaging>%s</packaging>
                    <dependencyManagement>
                        <dependencies>
                            <dependency>
                                <groupId>org.jenkins-ci.main</groupId>
                                <artifactId>jenkins-core</artifactId>
                                <version>%s</version>
                            </dependency>
                        </dependencies>
                    </dependencyManagement>
                </project>
                """;
        rewriteRun(
                spec -> spec.executionContext(Utils.getMavenExecutionContext()).recipe(new CreateJenkinsFile()),
                pomXml(pom.formatted("aggregator", "pom", "2.401.3"), spec -> spec.path("pom.xml")),
                pomXml(pom.formatted("test-plugin", "hpi", "2.452.4"), spec -> spec.path("test-plugin/pom.xml")),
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

    @ParameterizedTest
    @ValueSource(strings = {"pom.xml", "test-plugin/pom.xml"})
    void shouldNotAddJenkinsfileIfAlreadyPresent(String pomPath) {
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
                """, spec -> spec.path(Path.of(pomPath))),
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
    void checksForExistingRootJenkinsfileWhenMavenScansOnlyTheModule(@TempDir Path root) throws IOException {
        Files.createDirectory(root.resolve(".git"));
        Path module = Files.createDirectories(root.resolve("modules/test-plugin"));
        Files.createFile(module.resolve("pom.xml"));
        Path modulePom = root.relativize(module.resolve("pom.xml"));

        assertTrue(CreateJenkinsFile.rootJenkinsfileIsMissing(modulePom, module.toString(), false));

        Files.writeString(root.resolve("Jenkinsfile"), "buildPlugin()");
        assertFalse(CreateJenkinsFile.rootJenkinsfileIsMissing(modulePom, module.toString(), false));
        assertFalse(CreateJenkinsFile.rootJenkinsfileIsMissing(Path.of("other/pom.xml"), module.toString(), false));
    }

    @Test
    void checksTheMavenReactorRootWithoutGit(@TempDir Path root) throws IOException {
        Path modulePom = Path.of("modules/test-plugin/pom.xml");
        Files.createDirectories(root.resolve(modulePom).getParent());
        Files.createFile(root.resolve(modulePom));
        Files.createFile(root.resolve("pom.xml"));

        assertTrue(CreateJenkinsFile.rootJenkinsfileIsMissing(modulePom, root.toString(), true));
        assertFalse(CreateJenkinsFile.rootJenkinsfileIsMissing(modulePom, root.toString(), false));
        assertFalse(CreateJenkinsFile.rootJenkinsfileIsMissing(Path.of("other/pom.xml"), root.toString(), true));

        Files.writeString(root.resolve("Jenkinsfile"), "buildPlugin()");
        assertFalse(CreateJenkinsFile.rootJenkinsfileIsMissing(modulePom, root.toString(), true));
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
