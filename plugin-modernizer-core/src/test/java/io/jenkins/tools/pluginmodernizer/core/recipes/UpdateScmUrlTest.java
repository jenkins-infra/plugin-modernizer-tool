package io.jenkins.tools.pluginmodernizer.core.recipes;

import static org.openrewrite.maven.Assertions.pomXml;

import io.jenkins.tools.pluginmodernizer.core.utils.Utils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.openrewrite.test.RewriteTest;

/**
 * Test for {@link UpdateScmUrl}.
 */
@Execution(ExecutionMode.CONCURRENT)
public class UpdateScmUrlTest implements RewriteTest {

    @Test
    void updateScmUrls() {
        rewriteRun(
                spec -> spec.executionContext(Utils.getMavenExecutionContext()).recipe(new UpdateScmUrl()),
                // language=xml
                pomXml("""
                <?xml version="1.0" encoding="UTF-8"?>
                <project xmlns="http://maven.apache.org/POM/4.0.0" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance" xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>org.jenkins-ci.plugins</groupId>
                    <artifactId>plugin</artifactId>
                    <version>4.88</version>
                    <packaging>hpi</packaging>
                    <name>Empty Plugin</name>
                    <properties>
                        <jenkins.version>2.440.3</jenkins.version>
                    </properties>
                    <scm>
                        <connection>scm:git:git://github.com/jenkinsci/your-plugin.git</connection>
                    </scm>
                    <repositories>
                        <repository>
                            <id>repo.jenkins-ci.org</id>
                            <url>https://repo.jenkins-ci.org/public/</url>
                        </repository>
                    </repositories>
                </project>
                """, """
                <?xml version="1.0" encoding="UTF-8"?>
                <project xmlns="http://maven.apache.org/POM/4.0.0" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance" xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>org.jenkins-ci.plugins</groupId>
                    <artifactId>plugin</artifactId>
                    <version>4.88</version>
                    <packaging>hpi</packaging>
                    <name>Empty Plugin</name>
                    <properties>
                        <jenkins.version>2.440.3</jenkins.version>
                    </properties>
                    <scm>
                        <connection>scm:git:https://github.com/jenkinsci/your-plugin.git</connection>
                    </scm>
                    <repositories>
                        <repository>
                            <id>repo.jenkins-ci.org</id>
                            <url>https://repo.jenkins-ci.org/public/</url>
                        </repository>
                    </repositories>
                </project>
                """));
    }

    @Test
    void updateScmUrlsForSSH() {
        rewriteRun(
                spec -> spec.executionContext(Utils.getMavenExecutionContext()).recipe(new UpdateScmUrl()),
                // language=xml
                pomXml("""
                <?xml version="1.0" encoding="UTF-8"?>
                <project xmlns="http://maven.apache.org/POM/4.0.0" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance" xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>org.jenkins-ci.plugins</groupId>
                    <artifactId>plugin</artifactId>
                    <version>4.88</version>
                    <packaging>hpi</packaging>
                    <name>Empty Plugin</name>
                    <properties>
                        <jenkins.version>2.440.3</jenkins.version>
                    </properties>
                    <scm>
                        <connection>scm:git:ssh://github.com/jenkinsci/your-plugin.git</connection>
                    </scm>
                    <repositories>
                        <repository>
                            <id>repo.jenkins-ci.org</id>
                            <url>https://repo.jenkins-ci.org/public/</url>
                        </repository>
                    </repositories>
                </project>
                """, """
                <?xml version="1.0" encoding="UTF-8"?>
                <project xmlns="http://maven.apache.org/POM/4.0.0" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance" xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>org.jenkins-ci.plugins</groupId>
                    <artifactId>plugin</artifactId>
                    <version>4.88</version>
                    <packaging>hpi</packaging>
                    <name>Empty Plugin</name>
                    <properties>
                        <jenkins.version>2.440.3</jenkins.version>
                    </properties>
                    <scm>
                        <connection>scm:git:https://github.com/jenkinsci/your-plugin.git</connection>
                    </scm>
                    <repositories>
                        <repository>
                            <id>repo.jenkins-ci.org</id>
                            <url>https://repo.jenkins-ci.org/public/</url>
                        </repository>
                    </repositories>
                </project>
                """));
    }

    @Test
    void keepExistingHttpsUrls() {
        rewriteRun(
                spec -> spec.executionContext(Utils.getMavenExecutionContext()).recipe(new UpdateScmUrl()),
                // language=xml
                pomXml("""
                <?xml version="1.0" encoding="UTF-8"?>
                <project xmlns="http://maven.apache.org/POM/4.0.0" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance" xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>org.jenkins-ci.plugins</groupId>
                    <artifactId>plugin</artifactId>
                    <version>4.88</version>
                    <packaging>hpi</packaging>
                    <name>Empty Plugin</name>
                    <properties>
                        <jenkins.version>2.440.3</jenkins.version>
                    </properties>
                    <scm>
                        <connection>scm:git:https://github.com/jenkinsci/your-plugin.git</connection>
                    </scm>
                    <repositories>
                        <repository>
                            <id>repo.jenkins-ci.org</id>
                            <url>https://repo.jenkins-ci.org/public/</url>
                        </repository>
                    </repositories>
                </project>
                """));
    }

    @ParameterizedTest
    @CsvSource({
        "scm:git:ssh://git@github.com/jenkinsci/your-plugin.git, scm:git:https://github.com/jenkinsci/your-plugin.git",
        "scm:git:ssh://git@github.com:jenkinsci/your-plugin.git, scm:git:https://github.com/jenkinsci/your-plugin.git",
        "scm:git:ssh://git@github.com:22/jenkinsci/your-plugin.git, scm:git:https://github.com/jenkinsci/your-plugin.git",
        "scm:git:git@github.com:jenkinsci/your-plugin.git, scm:git:https://github.com/jenkinsci/your-plugin.git",
        "scm:git:git@github.com:/jenkinsci/your-plugin.git, scm:git:https://github.com/jenkinsci/your-plugin.git",
        "scm:git:git@github.com/jenkinsci/your-plugin.git, scm:git:https://github.com/jenkinsci/your-plugin.git",
        "scm:git:git@github.com:${gitHubRepo}.git, scm:git:https://github.com/${gitHubRepo}.git",
        "scm:git:ssh://git@GitHub.com:jenkinsci/your-plugin.git, scm:git:https://github.com/jenkinsci/your-plugin.git",
        "scm:git:git@GitHub.com:jenkinsci/Your-Plugin.git, scm:git:https://github.com/jenkinsci/Your-Plugin.git"
    })
    void updateScmUrlsWithSshUser(String before, String after) {
        rewriteRun(
                spec -> spec.executionContext(Utils.getMavenExecutionContext()).recipe(new UpdateScmUrl()),
                pomXml(pomWithScm(before), pomWithScm(after)));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "scm:git:git@example.com:jenkinsci/your-plugin.git",
                "scm:git:git@github.com.example.com:jenkinsci/your-plugin.git"
            })
    void keepSshUrlsOfOtherHosts(String connection) {
        rewriteRun(
                spec -> spec.executionContext(Utils.getMavenExecutionContext()).recipe(new UpdateScmUrl()),
                pomXml(pomWithScm(connection)));
    }

    /**
     * The developer connection is used to push, so it has to keep using SSH.
     */
    private static String pomWithScm(String connection) {
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <project>
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>io.jenkins.plugins</groupId>
                    <artifactId>your-plugin</artifactId>
                    <version>1.0</version>
                    <properties>
                        <gitHubRepo>jenkinsci/your-plugin</gitHubRepo>
                    </properties>
                    <scm>
                        <connection>%s</connection>
                        <developerConnection>scm:git:git@github.com:jenkinsci/your-plugin.git</developerConnection>
                    </scm>
                </project>
                """.formatted(connection);
    }
}
