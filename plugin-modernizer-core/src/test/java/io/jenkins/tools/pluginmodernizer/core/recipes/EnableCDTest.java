package io.jenkins.tools.pluginmodernizer.core.recipes;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.openrewrite.maven.Assertions.pomXml;
import static org.openrewrite.test.SourceSpecs.text;
import static org.openrewrite.xml.Assertions.xml;
import static org.openrewrite.yaml.Assertions.yaml;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.AppenderBase;
import io.jenkins.tools.pluginmodernizer.core.config.Settings;
import io.jenkins.tools.pluginmodernizer.core.extractor.ArchetypeCommonFile;
import io.jenkins.tools.pluginmodernizer.core.utils.Utils;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.openrewrite.test.RewriteTest;
import org.slf4j.LoggerFactory;

/**
 * Test for {@link EnableCD}
 */
@Execution(ExecutionMode.CONCURRENT)
class EnableCDTest implements RewriteTest {

    @ParameterizedTest
    @ValueSource(
            strings = {
                "# Example: -Dchangelist.format=%d.v%s",
                "-Dchangelist.format.backup=previous",
                "-Dexample=-Dchangelist.format"
            })
    void shouldAddChangelistFormatWhenOnlyMentioned(String config) {
        rewriteRun(
                spec -> spec.recipe(new EnableCD()),
                text(
                        config,
                        config + "\n-Dchangelist.format=%d.v%s",
                        spec -> spec.path(ArchetypeCommonFile.MAVEN_CONFIG.getPath())));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "-Dchangelist.format=%d.v%s",
                "-Dchangelist.format=%d.custom.%s",
                "--define=changelist.format=%d.custom.%s",
                "-D\nchangelist.format=%d.custom.%s",
                "--define\nchangelist.format=%d.custom.%s",
                "# Example\n-Dchangelist.format=%d.v%s\n-Dexample=retained"
            })
    void shouldPreserveActiveChangelistFormat(String config) {
        rewriteRun(
                spec -> spec.recipe(new EnableCD()),
                text(config, spec -> spec.path(ArchetypeCommonFile.MAVEN_CONFIG.getPath())));
    }

    private static final String EXPECTED_CD_WORKFLOW = """
        # Note: additional setup is required, see https://www.jenkins.io/redirect/continuous-delivery-of-plugins
        #
        # Please find additional hints for individual trigger use case
        # configuration options inline this script below.
        #
        ---
        name: cd
        on:
          workflow_dispatch:
            inputs:
              validate_only:
                required: false
                type: boolean
                description: |
                  Run validation with release drafter only
                  → Skip the release job
                # Note: Change this default to true,
                #       if the checkbox should be checked by default.
                default: false
          # If you don't want any automatic trigger in general, then
          # the following check_run trigger lines should all be commented.
          # Note: Consider the use case #2 config for 'validate_only' below
          #       as an alternative option!
          check_run:
            types:
              - completed

        permissions:
          checks: read
          contents: write

        jobs:
          maven-cd:
            uses: jenkins-infra/github-reusable-workflows/.github/workflows/maven-cd.yml@v1
            with:
              # Comment / uncomment the validate_only config appropriate to your preference:
              #
              # Use case #1 (automatic release):
              #   - Let any successful Jenkins build trigger another release,
              #     if there are merged pull requests of interest
              #   - Perform a validation only run with drafting a release note,
              #     if manually triggered AND inputs.validate_only has been checked.
              #
              validate_only: ${{ inputs.validate_only == true }}
              #
              # Alternative use case #2 (no automatic release):
              #   - Same as use case #1 - but:
              #     - Let any check_run trigger a validate_only run.
              #       => enforce the release job to be skipped.
              #
              #validate_only: ${{ inputs.validate_only == true || github.event_name == 'check_run' }}
            secrets:
              MAVEN_USERNAME: ${{ secrets.MAVEN_USERNAME }}
              MAVEN_TOKEN: ${{ secrets.MAVEN_TOKEN }}
        """;

    private static final String EXPECTED_MAVEN_CONFIG =
            "-Pconsume-incrementals\n-Pmight-produce-incrementals\n-Dchangelist.format=%d.v%s";

    private static final String EXPECTED_MAVEN_EXTENSIONS = """
        <?xml version="1.0" encoding="UTF-8"?>
        <extensions xmlns="http://maven.apache.org/EXTENSIONS/1.0.0" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance" xsi:schemaLocation="http://maven.apache.org/EXTENSIONS/1.0.0 http://maven.apache.org/xsd/core-extensions-1.0.0.xsd">
          <extension>
            <groupId>io.jenkins.tools.incrementals</groupId>
            <artifactId>git-changelist-maven-extension</artifactId>
            <version>%s</version>
          </extension>
        </extensions>
        """.formatted(Settings.getIncrementalExtensionVersion());

    @Test
    void shouldEnableCDForBasicPlugin() {
        rewriteRun(
                spec -> spec.executionContext(Utils.getMavenExecutionContext()).recipe(new EnableCD()),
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
                      <artifactId>test-plugin</artifactId>
                      <version>1.0.0-SNAPSHOT</version>
                      <packaging>hpi</packaging>
                      <name>Test Plugin</name>
                      <url>https://github.com/jenkinsci/test-plugin</url>
                      <scm>
                        <connection>scm:git:https://github.com/jenkinsci/test-plugin.git</connection>
                        <developerConnection>scm:git:git@github.com:jenkinsci/test-plugin.git</developerConnection>
                        <tag>HEAD</tag>
                        <url>https://github.com/jenkinsci/test-plugin</url>
                      </scm>
                      <properties>
                        <jenkins.version>2.452.4</jenkins.version>
                      </properties>
                      <repositories>
                        <repository>
                          <id>repo.jenkins-ci.org</id>
                          <url>https://repo.jenkins-ci.org/public/</url>
                        </repository>
                      </repositories>
                      <pluginRepositories>
                        <pluginRepository>
                          <id>repo.jenkins-ci.org</id>
                          <url>https://repo.jenkins-ci.org/public/</url>
                        </pluginRepository>
                      </pluginRepositories>
                    </project>
                    """, """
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
                      <artifactId>test-plugin</artifactId>
                      <version>${changelist}</version>
                      <packaging>hpi</packaging>
                      <name>Test Plugin</name>
                      <url>https://github.com/jenkinsci/test-plugin</url>
                      <scm>
                        <connection>scm:git:https://github.com/jenkinsci/test-plugin.git</connection>
                        <developerConnection>scm:git:git@github.com:jenkinsci/test-plugin.git</developerConnection>
                        <tag>${scmTag}</tag>
                        <url>https://github.com/jenkinsci/test-plugin</url>
                      </scm>
                      <properties>
                        <jenkins.version>2.452.4</jenkins.version>
                        <changelist>999999-SNAPSHOT</changelist>
                        <scmTag>HEAD</scmTag>
                      </properties>
                      <repositories>
                        <repository>
                          <id>repo.jenkins-ci.org</id>
                          <url>https://repo.jenkins-ci.org/public/</url>
                        </repository>
                      </repositories>
                      <pluginRepositories>
                        <pluginRepository>
                          <id>repo.jenkins-ci.org</id>
                          <url>https://repo.jenkins-ci.org/public/</url>
                        </pluginRepository>
                      </pluginRepositories>
                    </project>
                    """),
                text(null, EXPECTED_MAVEN_CONFIG, spec -> spec.path(ArchetypeCommonFile.MAVEN_CONFIG.getPath())),
                yaml(null, EXPECTED_CD_WORKFLOW, spec -> spec.path(ArchetypeCommonFile.WORKFLOW_CD.getPath())),
                xml(
                        null,
                        EXPECTED_MAVEN_EXTENSIONS,
                        spec -> spec.path(ArchetypeCommonFile.MAVEN_EXTENSIONS.getPath())));
    }

    @Test
    void shouldEnableCDWithRevisionPrefix() {
        rewriteRun(
                spec -> spec.executionContext(Utils.getMavenExecutionContext()).recipe(new EnableCD()),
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
                      <artifactId>test-plugin</artifactId>
                      <version>2.5.3-SNAPSHOT</version>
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
                      <pluginRepositories>
                        <pluginRepository>
                          <id>repo.jenkins-ci.org</id>
                          <url>https://repo.jenkins-ci.org/public/</url>
                        </pluginRepository>
                      </pluginRepositories>
                    </project>
                    """, """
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
                      <artifactId>test-plugin</artifactId>
                      <version>${changelist}</version>
                      <packaging>hpi</packaging>
                      <name>Test Plugin</name>
                      <properties>
                        <jenkins.version>2.452.4</jenkins.version>
                        <changelist>999999-SNAPSHOT</changelist>
                      </properties>
                      <repositories>
                        <repository>
                          <id>repo.jenkins-ci.org</id>
                          <url>https://repo.jenkins-ci.org/public/</url>
                        </repository>
                      </repositories>
                      <pluginRepositories>
                        <pluginRepository>
                          <id>repo.jenkins-ci.org</id>
                          <url>https://repo.jenkins-ci.org/public/</url>
                        </pluginRepository>
                      </pluginRepositories>
                    </project>
                    """),
                text(null, EXPECTED_MAVEN_CONFIG, spec -> spec.path(ArchetypeCommonFile.MAVEN_CONFIG.getPath())),
                yaml(null, EXPECTED_CD_WORKFLOW, spec -> spec.path(ArchetypeCommonFile.WORKFLOW_CD.getPath())),
                xml(
                        null,
                        EXPECTED_MAVEN_EXTENSIONS,
                        spec -> spec.path(ArchetypeCommonFile.MAVEN_EXTENSIONS.getPath())));
    }

    @Test
    void shouldNotModifyIfAlreadyUsingCD() {
        rewriteRun(
                spec -> spec.executionContext(Utils.getMavenExecutionContext()).recipe(new EnableCD()),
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
                      <artifactId>test-plugin</artifactId>
                      <version>${changelist}</version>
                      <packaging>hpi</packaging>
                      <name>Test Plugin</name>
                      <properties>
                        <changelist>999999-SNAPSHOT</changelist>
                        <jenkins.version>2.452.4</jenkins.version>
                      </properties>
                      <repositories>
                        <repository>
                          <id>repo.jenkins-ci.org</id>
                          <url>https://repo.jenkins-ci.org/public/</url>
                        </repository>
                      </repositories>
                      <pluginRepositories>
                        <pluginRepository>
                          <id>repo.jenkins-ci.org</id>
                          <url>https://repo.jenkins-ci.org/public/</url>
                        </pluginRepository>
                      </pluginRepositories>
                    </project>
                    """),
                yaml("existing: content", spec -> spec.path(ArchetypeCommonFile.WORKFLOW_CD.getPath())),
                text("existing content", spec -> spec.path(ArchetypeCommonFile.MAVEN_CONFIG.getPath())),
                xml(EXPECTED_MAVEN_EXTENSIONS, spec -> spec.path(ArchetypeCommonFile.MAVEN_EXTENSIONS.getPath())));
    }

    @Test
    void shouldUpdateExistingMavenConfig() {
        rewriteRun(
                spec -> spec.executionContext(Utils.getMavenExecutionContext()).recipe(new EnableCD()),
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
                      <artifactId>test-plugin</artifactId>
                      <version>1.0-SNAPSHOT</version>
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
                      <pluginRepositories>
                        <pluginRepository>
                          <id>repo.jenkins-ci.org</id>
                          <url>https://repo.jenkins-ci.org/public/</url>
                        </pluginRepository>
                      </pluginRepositories>
                    </project>
                    """, """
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
                      <artifactId>test-plugin</artifactId>
                      <version>${changelist}</version>
                      <packaging>hpi</packaging>
                      <properties>
                        <jenkins.version>2.452.4</jenkins.version>
                        <changelist>999999-SNAPSHOT</changelist>
                      </properties>
                      <repositories>
                        <repository>
                          <id>repo.jenkins-ci.org</id>
                          <url>https://repo.jenkins-ci.org/public/</url>
                        </repository>
                      </repositories>
                      <pluginRepositories>
                        <pluginRepository>
                          <id>repo.jenkins-ci.org</id>
                          <url>https://repo.jenkins-ci.org/public/</url>
                        </pluginRepository>
                      </pluginRepositories>
                    </project>
                    """),
                text(
                        "-Pconsume-incrementals\n-Pmight-produce-incrementals\n",
                        "-Pconsume-incrementals\n-Pmight-produce-incrementals\n-Dchangelist.format=%d.v%s",
                        spec -> spec.path(ArchetypeCommonFile.MAVEN_CONFIG.getPath())),
                yaml(null, EXPECTED_CD_WORKFLOW, spec -> spec.path(ArchetypeCommonFile.WORKFLOW_CD.getPath())),
                xml(
                        null,
                        EXPECTED_MAVEN_EXTENSIONS,
                        spec -> spec.path(ArchetypeCommonFile.MAVEN_EXTENSIONS.getPath())));
    }

    @Test
    void shouldFillEmptyMavenConfig() {
        rewriteRun(
                spec -> spec.executionContext(Utils.getMavenExecutionContext()).recipe(new EnableCD()),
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
                      <artifactId>test-plugin</artifactId>
                      <version>1.0-SNAPSHOT</version>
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
                      <pluginRepositories>
                        <pluginRepository>
                          <id>repo.jenkins-ci.org</id>
                          <url>https://repo.jenkins-ci.org/public/</url>
                        </pluginRepository>
                      </pluginRepositories>
                    </project>
                    """, """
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
                      <artifactId>test-plugin</artifactId>
                      <version>${changelist}</version>
                      <packaging>hpi</packaging>
                      <properties>
                        <jenkins.version>2.452.4</jenkins.version>
                        <changelist>999999-SNAPSHOT</changelist>
                      </properties>
                      <repositories>
                        <repository>
                          <id>repo.jenkins-ci.org</id>
                          <url>https://repo.jenkins-ci.org/public/</url>
                        </repository>
                      </repositories>
                      <pluginRepositories>
                        <pluginRepository>
                          <id>repo.jenkins-ci.org</id>
                          <url>https://repo.jenkins-ci.org/public/</url>
                        </pluginRepository>
                      </pluginRepositories>
                    </project>
                    """),
                text("", EXPECTED_MAVEN_CONFIG, spec -> spec.path(ArchetypeCommonFile.MAVEN_CONFIG.getPath())
                        .noTrim()),
                yaml(null, EXPECTED_CD_WORKFLOW, spec -> spec.path(ArchetypeCommonFile.WORKFLOW_CD.getPath())),
                xml(
                        null,
                        EXPECTED_MAVEN_EXTENSIONS,
                        spec -> spec.path(ArchetypeCommonFile.MAVEN_EXTENSIONS.getPath())));
    }

    private static final String SCM_WITHOUT_TAG = """
          <scm>
            <connection>scm:git:https://github.com/jenkinsci/test-plugin.git</connection>
          </scm>
        """;

    private static final String SCM_WITH_TAG_PROPERTY = """
          <scm>
            <connection>scm:git:https://github.com/jenkinsci/test-plugin.git</connection>
            <tag>${scmTag}</tag>
          </scm>
        """;

    private static final String PLAIN_PLUGIN_POM = """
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
          <artifactId>test-plugin</artifactId>
          <version>1.0-SNAPSHOT</version>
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
          <pluginRepositories>
            <pluginRepository>
              <id>repo.jenkins-ci.org</id>
              <url>https://repo.jenkins-ci.org/public/</url>
            </pluginRepository>
          </pluginRepositories>
        </project>
        """;

    private static final String PLAIN_PLUGIN_POM_WITH_CD = """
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
          <artifactId>test-plugin</artifactId>
          <version>${changelist}</version>
          <packaging>hpi</packaging>
          <name>Test Plugin</name>
          <properties>
            <jenkins.version>2.452.4</jenkins.version>
            <changelist>999999-SNAPSHOT</changelist>
          </properties>
          <repositories>
            <repository>
              <id>repo.jenkins-ci.org</id>
              <url>https://repo.jenkins-ci.org/public/</url>
            </repository>
          </repositories>
          <pluginRepositories>
            <pluginRepository>
              <id>repo.jenkins-ci.org</id>
              <url>https://repo.jenkins-ci.org/public/</url>
            </pluginRepository>
          </pluginRepositories>
        </project>
        """;

    @Test
    void shouldKeepExistingMavenExtensions() {
        rewriteRun(
                spec -> spec.executionContext(Utils.getMavenExecutionContext()).recipe(new EnableCD()),
                pomXml(PLAIN_PLUGIN_POM, PLAIN_PLUGIN_POM_WITH_CD),
                // language=xml
                xml("""
                    <?xml version="1.0" encoding="UTF-8"?>
                    <extensions>
                      <extension>
                        <groupId>io.jenkins.tools.incrementals</groupId>
                        <artifactId>git-changelist-maven-extension</artifactId>
                        <version>1.8</version>
                      </extension>
                    </extensions>
                    """, spec -> spec.path(ArchetypeCommonFile.MAVEN_EXTENSIONS.getPath())),
                text(
                        "-Pconsume-incrementals\n-Pmight-produce-incrementals\n",
                        EXPECTED_MAVEN_CONFIG,
                        spec -> spec.path(ArchetypeCommonFile.MAVEN_CONFIG.getPath())),
                yaml(null, EXPECTED_CD_WORKFLOW, spec -> spec.path(ArchetypeCommonFile.WORKFLOW_CD.getPath())));
    }

    @Test
    void shouldAddIncrementalsProfilesToExistingMavenConfig() {
        rewriteRun(
                spec -> spec.executionContext(Utils.getMavenExecutionContext()).recipe(new EnableCD()),
                pomXml(PLAIN_PLUGIN_POM, PLAIN_PLUGIN_POM_WITH_CD),
                text(
                        "-Dexample=retained\n",
                        "-Dexample=retained\n" + EXPECTED_MAVEN_CONFIG,
                        spec -> spec.path(ArchetypeCommonFile.MAVEN_CONFIG.getPath())),
                yaml(null, EXPECTED_CD_WORKFLOW, spec -> spec.path(ArchetypeCommonFile.WORKFLOW_CD.getPath())),
                xml(
                        null,
                        EXPECTED_MAVEN_EXTENSIONS,
                        spec -> spec.path(ArchetypeCommonFile.MAVEN_EXTENSIONS.getPath())));
    }

    @Test
    void shouldAddScmTagWhenScmSectionHasNoTag() {
        rewriteRun(
                spec -> spec.executionContext(Utils.getMavenExecutionContext()).recipe(new EnableCD()),
                pomXml(
                        PLAIN_PLUGIN_POM.replace("<properties>", SCM_WITHOUT_TAG + "<properties>"),
                        PLAIN_PLUGIN_POM_WITH_CD
                                .replace("<properties>", SCM_WITH_TAG_PROPERTY + "<properties>")
                                .replace(
                                        "<changelist>999999-SNAPSHOT</changelist>\n",
                                        "<changelist>999999-SNAPSHOT</changelist>\n    <scmTag>HEAD</scmTag>\n")),
                text(null, EXPECTED_MAVEN_CONFIG, spec -> spec.path(ArchetypeCommonFile.MAVEN_CONFIG.getPath())),
                yaml(null, EXPECTED_CD_WORKFLOW, spec -> spec.path(ArchetypeCommonFile.WORKFLOW_CD.getPath())),
                xml(
                        null,
                        EXPECTED_MAVEN_EXTENSIONS,
                        spec -> spec.path(ArchetypeCommonFile.MAVEN_EXTENSIONS.getPath())));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "com.gradle:develocity-maven-extension",
                // Same artifactId, but not the Jenkins extension
                "com.example:git-changelist-maven-extension"
            })
    // The cases share the EnableCD logger, so they must not run at the same time
    @ResourceLock("EnableCD logger")
    void shouldWarnWhenExistingMavenExtensionsLackChangelistExtension(String extension) {
        String[] coordinates = extension.split(":");
        ch.qos.logback.classic.Logger logger = (ch.qos.logback.classic.Logger) LoggerFactory.getLogger(EnableCD.class);
        // Other tests log to the same logger while this one runs
        List<ILoggingEvent> events = new CopyOnWriteArrayList<>();
        AppenderBase<ILoggingEvent> appender = new AppenderBase<>() {
            @Override
            protected void append(ILoggingEvent event) {
                events.add(event);
            }
        };
        appender.start();
        logger.addAppender(appender);
        try {
            rewriteRun(
                    spec -> spec.executionContext(Utils.getMavenExecutionContext())
                            .recipe(new EnableCD()),
                    pomXml(PLAIN_PLUGIN_POM, PLAIN_PLUGIN_POM_WITH_CD),
                    // language=xml
                    xml(
                            """
                        <?xml version="1.0" encoding="UTF-8"?>
                        <extensions>
                          <extension>
                            <groupId>%s</groupId>
                            <artifactId>%s</artifactId>
                            <version>2.0</version>
                          </extension>
                        </extensions>
                        """.formatted(coordinates[0], coordinates[1]),
                            spec -> spec.path(ArchetypeCommonFile.MAVEN_EXTENSIONS.getPath())),
                    text(
                            null,
                            "-Dchangelist.format=%d.v%s",
                            spec -> spec.path(ArchetypeCommonFile.MAVEN_CONFIG.getPath())),
                    yaml(null, EXPECTED_CD_WORKFLOW, spec -> spec.path(ArchetypeCommonFile.WORKFLOW_CD.getPath())));
            assertTrue(events.stream()
                    .anyMatch(event -> event.getLevel() == Level.WARN
                            && event.getFormattedMessage()
                                    .contains("does not declare git-changelist-maven-extension")));
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    @Test
    void shouldSkipIfNoPropertiesSection() {
        rewriteRun(
                spec -> spec.executionContext(Utils.getMavenExecutionContext()).recipe(new EnableCD()),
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
                      <artifactId>test-plugin</artifactId>
                      <version>1.0-SNAPSHOT</version>
                      <packaging>hpi</packaging>
                      <repositories>
                        <repository>
                          <id>repo.jenkins-ci.org</id>
                          <url>https://repo.jenkins-ci.org/public/</url>
                        </repository>
                      </repositories>
                      <pluginRepositories>
                        <pluginRepository>
                          <id>repo.jenkins-ci.org</id>
                          <url>https://repo.jenkins-ci.org/public/</url>
                        </pluginRepository>
                      </pluginRepositories>
                    </project>
                    """));
    }

    @Test
    void shouldDeleteReleaseDrafterWorkflow() {
        rewriteRun(
                spec -> spec.executionContext(Utils.getMavenExecutionContext()).recipe(new EnableCD()),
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
                      <artifactId>test-plugin</artifactId>
                      <version>1.0-SNAPSHOT</version>
                      <packaging>hpi</packaging>
                      <properties>
                        <jenkins.version>2.440.3</jenkins.version>
                      </properties>
                      <repositories>
                        <repository>
                          <id>repo.jenkins-ci.org</id>
                          <url>https://repo.jenkins-ci.org/public/</url>
                        </repository>
                      </repositories>
                      <pluginRepositories>
                        <pluginRepository>
                          <id>repo.jenkins-ci.org</id>
                          <url>https://repo.jenkins-ci.org/public/</url>
                        </pluginRepository>
                      </pluginRepositories>
                    </project>
                    """, """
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
                      <artifactId>test-plugin</artifactId>
                      <version>${changelist}</version>
                      <packaging>hpi</packaging>
                      <properties>
                        <jenkins.version>2.440.3</jenkins.version>
                        <changelist>999999-SNAPSHOT</changelist>
                      </properties>
                      <repositories>
                        <repository>
                          <id>repo.jenkins-ci.org</id>
                          <url>https://repo.jenkins-ci.org/public/</url>
                        </repository>
                      </repositories>
                      <pluginRepositories>
                        <pluginRepository>
                          <id>repo.jenkins-ci.org</id>
                          <url>https://repo.jenkins-ci.org/public/</url>
                        </pluginRepository>
                      </pluginRepositories>
                    </project>
                    """),
                // language=yaml
                yaml("""
                    name: Release Drafter
                    on:
                      push:
                        branches:
                          - master
                    jobs:
                      update_release_draft:
                        runs-on: ubuntu-latest
                        steps:
                          - uses: release-drafter/release-drafter@v5
                    """, null, spec -> spec.path(ArchetypeCommonFile.RELEASE_DRAFTER_WORKFLOW.getPath())),
                text(null, EXPECTED_CD_WORKFLOW, spec -> spec.path(ArchetypeCommonFile.WORKFLOW_CD.getPath())),
                text(null, EXPECTED_MAVEN_CONFIG, spec -> spec.path(ArchetypeCommonFile.MAVEN_CONFIG.getPath())),
                xml(
                        null,
                        EXPECTED_MAVEN_EXTENSIONS,
                        spec -> spec.path(ArchetypeCommonFile.MAVEN_EXTENSIONS.getPath())));
    }

    @Test
    void shouldAddGithubActionsBeforeTopLevelRegistries() {
        rewriteRun(
                spec -> spec.recipe(new EnableCD()),
                // language=yaml
                yaml("""
                    version: 2
                    updates:
                      - package-ecosystem: maven
                        directory: /
                        registries: [internal]
                        schedule:
                          interval: weekly
                    registries:
                      internal:
                        type: maven-repository
                        url: https://example.org/maven
                    """, """
                    version: 2
                    updates:
                      - package-ecosystem: maven
                        directory: /
                        registries: [internal]
                        schedule:
                          interval: weekly
                      - package-ecosystem: github-actions
                        directory: /
                        schedule:
                          interval: monthly
                    registries:
                      internal:
                        type: maven-repository
                        url: https://example.org/maven
                    """, spec -> spec.path(ArchetypeCommonFile.DEPENDABOT.getPath())));
    }

    @Test
    void shouldAddGithubActionsToDependabotEntriesAtColumnZero() {
        rewriteRun(
                spec -> spec.recipe(new EnableCD()),
                // language=yaml
                yaml("""
                    version: 2
                    updates:
                    - package-ecosystem: maven
                      directory: /
                      schedule:
                        interval: monthly
                    """, """
                    version: 2
                    updates:
                    - package-ecosystem: maven
                      directory: /
                      schedule:
                        interval: monthly
                    - package-ecosystem: github-actions
                      directory: /
                      schedule:
                        interval: monthly

                    """, spec -> spec.path(ArchetypeCommonFile.DEPENDABOT.getPath())));
    }

    @Test
    void shouldAddGithubActionsToIndentedDependabotEntries() {
        rewriteRun(
                spec -> spec.recipe(new EnableCD()),
                // language=yaml
                yaml("""
                    version: 2
                    updates:
                      - package-ecosystem: maven
                        directory: /
                        schedule:
                          interval: monthly
                    """, """
                    version: 2
                    updates:
                      - package-ecosystem: maven
                        directory: /
                        schedule:
                          interval: monthly
                      - package-ecosystem: github-actions
                        directory: /
                        schedule:
                          interval: monthly

                    """, spec -> spec.path(ArchetypeCommonFile.DEPENDABOT.getPath())));
    }

    @Test
    void shouldConvertRevisionChangelistToChangelist() {
        rewriteRun(
                spec -> spec.executionContext(Utils.getMavenExecutionContext()).recipe(new EnableCD()),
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
                      <artifactId>test-plugin</artifactId>
                      <version>${revision}${changelist}</version>
                      <packaging>hpi</packaging>
                      <name>Test Plugin</name>
                      <properties>
                        <jenkins.version>2.452.4</jenkins.version>
                        <revision>1.1.42</revision>
                        <changelist>-SNAPSHOT</changelist>
                      </properties>
                      <repositories>
                        <repository>
                          <id>repo.jenkins-ci.org</id>
                          <url>https://repo.jenkins-ci.org/public/</url>
                        </repository>
                      </repositories>
                      <pluginRepositories>
                        <pluginRepository>
                          <id>repo.jenkins-ci.org</id>
                          <url>https://repo.jenkins-ci.org/public/</url>
                        </pluginRepository>
                      </pluginRepositories>
                    </project>
                    """, """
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
                      <artifactId>test-plugin</artifactId>
                      <version>${changelist}</version>
                      <packaging>hpi</packaging>
                      <name>Test Plugin</name>
                      <properties>
                        <jenkins.version>2.452.4</jenkins.version>
                        <changelist>999999-SNAPSHOT</changelist>
                      </properties>
                      <repositories>
                        <repository>
                          <id>repo.jenkins-ci.org</id>
                          <url>https://repo.jenkins-ci.org/public/</url>
                        </repository>
                      </repositories>
                      <pluginRepositories>
                        <pluginRepository>
                          <id>repo.jenkins-ci.org</id>
                          <url>https://repo.jenkins-ci.org/public/</url>
                        </pluginRepository>
                      </pluginRepositories>
                    </project>
                    """),
                text(null, EXPECTED_MAVEN_CONFIG, spec -> spec.path(ArchetypeCommonFile.MAVEN_CONFIG.getPath())),
                yaml(null, EXPECTED_CD_WORKFLOW, spec -> spec.path(ArchetypeCommonFile.WORKFLOW_CD.getPath())),
                xml(
                        null,
                        EXPECTED_MAVEN_EXTENSIONS,
                        spec -> spec.path(ArchetypeCommonFile.MAVEN_EXTENSIONS.getPath())));
    }

    @Test
    void shouldNotModifyPluginAlreadyUsingRevisionDashChangelist() {
        // Test for API plugins like asm-api that use ${revision}-${changelist} format
        // This is a valid CD format and should NOT be modified
        rewriteRun(
                spec -> spec.executionContext(Utils.getMavenExecutionContext()).recipe(new EnableCD()),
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
                      <artifactId>asm-api</artifactId>
                      <version>${revision}-${changelist}</version>
                      <packaging>hpi</packaging>
                      <name>ASM API Plugin</name>
                      <properties>
                        <revision>9.9.1</revision>
                        <changelist>999999-SNAPSHOT</changelist>
                        <jenkins.version>2.452.4</jenkins.version>
                      </properties>
                      <repositories>
                        <repository>
                          <id>repo.jenkins-ci.org</id>
                          <url>https://repo.jenkins-ci.org/public/</url>
                        </repository>
                      </repositories>
                      <pluginRepositories>
                        <pluginRepository>
                          <id>repo.jenkins-ci.org</id>
                          <url>https://repo.jenkins-ci.org/public/</url>
                        </pluginRepository>
                      </pluginRepositories>
                    </project>
                    """),
                text(null, EXPECTED_MAVEN_CONFIG, spec -> spec.path(ArchetypeCommonFile.MAVEN_CONFIG.getPath())),
                yaml(null, EXPECTED_CD_WORKFLOW, spec -> spec.path(ArchetypeCommonFile.WORKFLOW_CD.getPath())),
                xml(
                        null,
                        EXPECTED_MAVEN_EXTENSIONS,
                        spec -> spec.path(ArchetypeCommonFile.MAVEN_EXTENSIONS.getPath())));
    }

    @Test
    void shouldNotModifyPluginAlreadyUsingRevisionDotChangelist() {
        // Test for plugins that use ${revision}.${changelist} format
        // This is a valid CD format and should NOT be modified
        rewriteRun(
                spec -> spec.executionContext(Utils.getMavenExecutionContext()).recipe(new EnableCD()),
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
                      <artifactId>test-plugin</artifactId>
                      <version>${revision}.${changelist}</version>
                      <packaging>hpi</packaging>
                      <name>Test Plugin</name>
                      <properties>
                        <revision>1.0</revision>
                        <changelist>999999-SNAPSHOT</changelist>
                        <jenkins.version>2.452.4</jenkins.version>
                      </properties>
                      <repositories>
                        <repository>
                          <id>repo.jenkins-ci.org</id>
                          <url>https://repo.jenkins-ci.org/public/</url>
                        </repository>
                      </repositories>
                      <pluginRepositories>
                        <pluginRepository>
                          <id>repo.jenkins-ci.org</id>
                          <url>https://repo.jenkins-ci.org/public/</url>
                        </pluginRepository>
                      </pluginRepositories>
                    </project>
                    """),
                text(null, EXPECTED_MAVEN_CONFIG, spec -> spec.path(ArchetypeCommonFile.MAVEN_CONFIG.getPath())),
                yaml(null, EXPECTED_CD_WORKFLOW, spec -> spec.path(ArchetypeCommonFile.WORKFLOW_CD.getPath())),
                xml(
                        null,
                        EXPECTED_MAVEN_EXTENSIONS,
                        spec -> spec.path(ArchetypeCommonFile.MAVEN_EXTENSIONS.getPath())));
    }

    @Test
    void shouldRemoveTemplatesFromReleaseDrafterPreservingFileIdentity() {
        rewriteRun(
                spec -> spec.recipe(new EnableCD()),
                // language=yaml
                yaml("""
                    name-template: '$RESOLVED_VERSION'
                    tag-template: '$RESOLVED_VERSION'
                    version-template: '$MAJOR.$MINOR.$PATCH'
                    categories:
                      - title: '🚀 New features and improvements'
                        labels:
                          - 'enhancement'
                    """, """
                    categories:
                      - title: '🚀 New features and improvements'
                        labels:
                          - 'enhancement'
                    """, spec -> spec.path(ArchetypeCommonFile.RELEASE_DRAFTER.getPath())));
    }

    @Test
    void shouldNotModifyReleaseDrafterWhenTemplatesAreOnlyInComments() {
        rewriteRun(
                spec -> spec.recipe(new EnableCD()),
                // language=yaml
                yaml("""
                    # name-template: '$RESOLVED_VERSION'
                    # tag-template: '$RESOLVED_VERSION'
                    categories:
                      - title: 'Bug fixes'
                        labels:
                          - 'bug'
                    """, spec -> spec.path(ArchetypeCommonFile.RELEASE_DRAFTER.getPath())));
    }

    @Test
    void shouldNotDuplicateSingleQuotedGithubActionsInDependabot() {
        rewriteRun(
                spec -> spec.recipe(new EnableCD()),
                // language=yaml
                yaml("""
                    version: 2
                    updates:
                      - package-ecosystem: 'maven'
                        directory: '/'
                        schedule:
                          interval: 'monthly'
                      - package-ecosystem: 'github-actions'
                        directory: '/'
                        schedule:
                          interval: 'monthly'
                    """, spec -> spec.path(ArchetypeCommonFile.DEPENDABOT.getPath())));
    }

    @Test
    void shouldAddGithubActionsWhenOnlyCommentedOutInDependabot() {
        rewriteRun(
                spec -> spec.recipe(new EnableCD()),
                // language=yaml
                yaml("""
                    version: 2
                    updates:
                      - package-ecosystem: maven
                        directory: /
                        schedule:
                          interval: monthly
                      # - package-ecosystem: github-actions
                    """, """
                    version: 2
                    updates:
                      - package-ecosystem: maven
                        directory: /
                        schedule:
                          interval: monthly
                      # - package-ecosystem: github-actions
                      - package-ecosystem: github-actions
                        directory: /
                        schedule:
                          interval: monthly

                    """, spec -> spec.path(ArchetypeCommonFile.DEPENDABOT.getPath())));
    }
}
