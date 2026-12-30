package io.jenkins.tools.pluginmodernizer.core.recipes;

import static org.openrewrite.groovy.Assertions.groovy;

import io.jenkins.tools.pluginmodernizer.core.extractor.ArchetypeCommonFile;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.openrewrite.test.RewriteTest;

/**
 * Test for {@link UpdateJenkinsfileForJavaVersion}.
 */
@Execution(ExecutionMode.CONCURRENT)
public class UpdateJenkinsfileForJavaVersionTest implements RewriteTest {

    @Test
    void shouldPreserveLinuxWhenLowestJdkAlreadyRunsOnWindows() {
        rewriteRun(
                spec -> spec.recipe(new UpdateJenkinsfileForJavaVersion(25, List.of(8, 11, 17))),
                // language=groovy
                groovy("""
                        buildPlugin(useContainerAgent: true, configurations: [
                          [platform: 'linux', jdk: 21],
                          [platform: 'linux', jdk: 25],
                          [platform: 'windows', jdk: 21],
                        ])
                        """, """
                        /*
                         See the documentation for more options:
                         https://github.com/jenkins-infra/pipeline-library/
                        */
                        buildPlugin(useContainerAgent: true,
                          forkCount: '1C', // Set to `false` if you need to use Docker for containerized tests
                          configurations: [
                            [platform: 'linux', jdk: 25],
                            [platform: 'linux', jdk: 21],
                            [platform: 'windows', jdk: 21],
                        ])
                        """, source -> source.path(ArchetypeCommonFile.JENKINSFILE.getPath())));
    }

    @Test
    void shouldUpgradeLegacyConfigAndAddJava25() {
        rewriteRun(
                spec -> spec.recipe(new UpdateJenkinsfileForJavaVersion(25)),
                // language=groovy
                groovy("""
                        buildPlugin(
                          dontRemoveMe: 'true',
                          forkCount: '1C',
                          jdkVersions: ['8', '11'],
                          platforms: ['linux', 'windows']
                        )
                        """, """
                        /*
                         See the documentation for more options:
                         https://github.com/jenkins-infra/pipeline-library/
                        */
                        buildPlugin(
                          dontRemoveMe: 'true',
                          forkCount: '1C', // run this number of tests in parallel for faster feedback.  If the number terminates with a 'C', the value will be multiplied by the number of available CPU cores
                          useContainerAgent: true, // Set to `false` if you need to use Docker for containerized tests
                          configurations: [
                            [platform: 'linux', jdk: 25],
                            [platform: 'linux', jdk: 11],
                            [platform: 'windows', jdk: 11],
                            [platform: 'linux', jdk: 8],
                            [platform: 'windows', jdk: 8],
                        ])
                        """, sourceSpecs -> sourceSpecs.path(ArchetypeCommonFile.JENKINSFILE.getPath())));
    }

    @Test
    void shouldRemoveOldJDKFromLegacyConfig() {
        rewriteRun(
                spec -> spec.recipe(new UpdateJenkinsfileForJavaVersion(25, List.of(8, 11, 17))),
                // language=groovy
                groovy("""
                        buildPlugin(
                          dontRemoveMe: 'true',
                          forkCount: '1C',
                          jdkVersions: ['8', '11'],
                          platforms: ['linux', 'windows']
                        )
                        """, """
                        /*
                         See the documentation for more options:
                         https://github.com/jenkins-infra/pipeline-library/
                        */
                        buildPlugin(
                          dontRemoveMe: 'true',
                          forkCount: '1C', // run this number of tests in parallel for faster feedback.  If the number terminates with a 'C', the value will be multiplied by the number of available CPU cores
                          useContainerAgent: true, // Set to `false` if you need to use Docker for containerized tests
                          configurations: [
                            [platform: 'linux', jdk: 25],
                        ])
                        """, sourceSpecs -> sourceSpecs.path(ArchetypeCommonFile.JENKINSFILE.getPath())));
    }

    @Test
    void shouldRemoveOldJDKFromRecentConfigWithWindows() {
        rewriteRun(
                spec -> spec.recipe(new UpdateJenkinsfileForJavaVersion(25, List.of(8, 11, 17))),
                // language=groovy
                groovy("""
                    /*
                     See the documentation for more options:
                     https://github.com/jenkins-infra/pipeline-library/
                    */
                    buildPlugin(
                      forkCount: '1C', // run this number of tests in parallel for faster feedback.  If the number terminates with a 'C', the value will be multiplied by the number of available CPU cores
                      useContainerAgent: true, // Set to `false` if you need to use Docker for containerized tests
                      configurations: [
                        [platform: 'linux', jdk: 21],
                        [platform: 'windows', jdk: 17],
                    ])
                    """, """
                    /*
                     See the documentation for more options:
                     https://github.com/jenkins-infra/pipeline-library/
                    */
                    buildPlugin(
                      forkCount: '1C', // run this number of tests in parallel for faster feedback.  If the number terminates with a 'C', the value will be multiplied by the number of available CPU cores
                      useContainerAgent: true, // Set to `false` if you need to use Docker for containerized tests
                      configurations: [
                        [platform: 'linux', jdk: 25],
                        [platform: 'windows', jdk: 21],
                    ])
                    """, sourceSpecs -> sourceSpecs.path(ArchetypeCommonFile.JENKINSFILE.getPath())));
    }

    @Test
    void shouldRemoveOldJDKFromRecentConfigWithoutWindows() {
        rewriteRun(
                spec -> spec.recipe(new UpdateJenkinsfileForJavaVersion(25, List.of(8, 11, 17))),
                // language=groovy
                groovy("""
                    /*
                     See the documentation for more options:
                     https://github.com/jenkins-infra/pipeline-library/
                    */
                    buildPlugin(
                      forkCount: '1C', // run this number of tests in parallel for faster feedback.  If the number terminates with a 'C', the value will be multiplied by the number of available CPU cores
                      useContainerAgent: true, // Set to `false` if you need to use Docker for containerized tests
                      configurations: [
                        [platform: 'linux', jdk: 21],
                        [platform: 'linux', jdk: 17],
                        [platform: 'linux', jdk: 25],
                    ])
                    """, """
                    /*
                     See the documentation for more options:
                     https://github.com/jenkins-infra/pipeline-library/
                    */
                    buildPlugin(
                      forkCount: '1C', // run this number of tests in parallel for faster feedback.  If the number terminates with a 'C', the value will be multiplied by the number of available CPU cores
                      useContainerAgent: true, // Set to `false` if you need to use Docker for containerized tests
                      configurations: [
                        [platform: 'linux', jdk: 25],
                        [platform: 'linux', jdk: 21],
                    ])
                    """, sourceSpecs -> sourceSpecs.path(ArchetypeCommonFile.JENKINSFILE.getPath())));
    }

    @Test
    void shouldUpgradeLegacyConfigAndAddJava25LimitJDK() {
        rewriteRun(
                spec -> spec.recipe(new UpdateJenkinsfileForJavaVersion(25, 2)),
                // language=groovy
                groovy("""
                        buildPlugin(
                          dontRemoveMe: 'true',
                          forkCount: '1C',
                          jdkVersions: ['8', '11'],
                          platforms: ['linux', 'windows']
                        )
                        """, """
                        /*
                         See the documentation for more options:
                         https://github.com/jenkins-infra/pipeline-library/
                        */
                        buildPlugin(
                          dontRemoveMe: 'true',
                          forkCount: '1C', // run this number of tests in parallel for faster feedback.  If the number terminates with a 'C', the value will be multiplied by the number of available CPU cores
                          useContainerAgent: true, // Set to `false` if you need to use Docker for containerized tests
                          configurations: [
                            [platform: 'linux', jdk: 25],
                            [platform: 'windows', jdk: 11],
                        ])
                        """, sourceSpecs -> sourceSpecs.path(ArchetypeCommonFile.JENKINSFILE.getPath())));
    }

    @Test
    void shouldAddJava25ToModernConfigurations() {
        rewriteRun(
                spec -> spec.recipe(new UpdateJenkinsfileForJavaVersion(25)),
                // language=groovy
                groovy("""
                        buildPlugin(
                          useContainerAgent: true,
                          configurations: [
                            [platform: 'linux', jdk: 17],
                            [platform: 'windows', jdk: 17]
                          ]
                        )
                        """, """
                        /*
                         See the documentation for more options:
                         https://github.com/jenkins-infra/pipeline-library/
                        */
                        buildPlugin(
                          useContainerAgent: true,
                          forkCount: '1C', // Set to `false` if you need to use Docker for containerized tests
                          configurations: [
                            [platform: 'linux', jdk: 25],
                            [platform: 'linux', jdk: 17],
                            [platform: 'windows', jdk: 17],
                        ])
                        """, sourceSpecs -> sourceSpecs.path(ArchetypeCommonFile.JENKINSFILE.getPath())));
    }

    @Test
    void shouldAddJava21ToModernConfigurations() {
        rewriteRun(
                spec -> spec.recipe(new UpdateJenkinsfileForJavaVersion(21)),
                // language=groovy
                groovy("""
                        buildPlugin(
                          useContainerAgent: true,
                          configurations: [
                            [platform: 'linux', jdk: 17],
                            [platform: 'windows', jdk: 17]
                          ]
                        )
                        """, """
                        /*
                         See the documentation for more options:
                         https://github.com/jenkins-infra/pipeline-library/
                        */
                        buildPlugin(
                          useContainerAgent: true,
                          forkCount: '1C', // Set to `false` if you need to use Docker for containerized tests
                          configurations: [
                            [platform: 'linux', jdk: 21],
                            [platform: 'linux', jdk: 17],
                            [platform: 'windows', jdk: 17],
                        ])
                        """, sourceSpecs -> sourceSpecs.path(ArchetypeCommonFile.JENKINSFILE.getPath())));
    }

    @Test
    void shouldAddJava21ToModernConfigurationsAndRemoveOldJDK() {
        rewriteRun(
                spec -> spec.recipe(new UpdateJenkinsfileForJavaVersion(21, List.of(17))),
                // language=groovy
                groovy("""
                        buildPlugin(
                          useContainerAgent: true,
                          configurations: [
                            [platform: 'linux', jdk: 11],
                            [platform: 'linux', jdk: 17],
                            [platform: 'windows', jdk: 17]
                          ]
                        )
                        """, """
                        /*
                         See the documentation for more options:
                         https://github.com/jenkins-infra/pipeline-library/
                        */
                        buildPlugin(
                          useContainerAgent: true,
                          forkCount: '1C', // Set to `false` if you need to use Docker for containerized tests
                          configurations: [
                            [platform: 'linux', jdk: 21],
                            [platform: 'windows', jdk: 11],
                        ])
                        """, sourceSpecs -> sourceSpecs.path(ArchetypeCommonFile.JENKINSFILE.getPath())));
    }

    @Test
    void shouldReplaceJava17To25InModernConfigurations() {
        rewriteRun(
                spec -> spec.recipe(new UpdateJenkinsfileForJavaVersion(25, 2)),
                // language=groovy
                groovy("""
                        buildPlugin(
                          useContainerAgent: true,
                          configurations: [
                            [platform: 'windows', jdk: 17],
                            [platform: 'linux', jdk: 21],
                          ]
                        )
                        """, """
                        /*
                         See the documentation for more options:
                         https://github.com/jenkins-infra/pipeline-library/
                        */
                        buildPlugin(
                          useContainerAgent: true,
                          forkCount: '1C', // Set to `false` if you need to use Docker for containerized tests
                          configurations: [
                            [platform: 'linux', jdk: 25],
                            [platform: 'windows', jdk: 21],
                        ])
                        """, sourceSpecs -> sourceSpecs.path(ArchetypeCommonFile.JENKINSFILE.getPath())));
    }

    @Test
    void shouldNotAddJavaVersionToModernConfigurationsAsNotLTS() {
        rewriteRun(
                spec -> spec.recipe(new UpdateJenkinsfileForJavaVersion(18)),
                // language=groovy
                groovy("""
                        buildPlugin(
                          useContainerAgent: true,
                          configurations: [
                            [platform: 'linux', jdk: 17],
                            [platform: 'windows', jdk: 17]
                          ]
                        )
                        """, sourceSpecs -> sourceSpecs.path(ArchetypeCommonFile.JENKINSFILE.getPath())));
    }

    @Test
    void shouldNotAddJavaVersionWhenAlreadyPresent() {
        rewriteRun(
                spec -> spec.recipe(new UpdateJenkinsfileForJavaVersion(25)),
                // language=groovy
                groovy("""
                        buildPlugin(
                          configurations: [
                            [platform: 'linux', jdk: 17],
                            [platform: 'linux', jdk: 25]
                          ]
                        )
                        """, sourceSpecs -> sourceSpecs.path(ArchetypeCommonFile.JENKINSFILE.getPath())));
    }

    @Test
    void shouldAddConfigurationsBlockForJavaVersionWhenMissing() {
        rewriteRun(
                spec -> spec.recipe(new UpdateJenkinsfileForJavaVersion(25)),
                // language=groovy
                groovy("""
                        buildPlugin(
                          forkCount: '2C'
                        )
                        """, """
                        /*
                         See the documentation for more options:
                         https://github.com/jenkins-infra/pipeline-library/
                        */
                        buildPlugin(
                          forkCount: '2C'
                        , // run this number of tests in parallel for faster feedback.  If the number terminates with a 'C', the value will be multiplied by the number of available CPU cores
                          useContainerAgent: true, // Set to `false` if you need to use Docker for containerized tests
                          configurations: [
                            [platform: 'linux', jdk: 25],
                        ])
                        """, sourceSpecs -> sourceSpecs.path(ArchetypeCommonFile.JENKINSFILE.getPath())));
    }

    @Test
    void shouldHandleNullTotalJdk() {
        rewriteRun(
                spec -> spec.recipe(new UpdateJenkinsfileForJavaVersion(25, (Integer) null)),
                // language=groovy
                groovy("""
                        buildPlugin(
                          configurations: [
                            [platform: 'linux', jdk: 21],
                            [platform: 'windows', jdk: 17]
                          ]
                        )
                        """, """
                        /*
                         See the documentation for more options:
                         https://github.com/jenkins-infra/pipeline-library/
                        */
                        buildPlugin(
                          forkCount: '1C', // run this number of tests in parallel for faster feedback.  If the number terminates with a 'C', the value will be multiplied by the number of available CPU cores
                          useContainerAgent: true, // Set to `false` if you need to use Docker for containerized tests
                          configurations: [
                            [platform: 'linux', jdk: 25],
                            [platform: 'linux', jdk: 21],
                            [platform: 'windows', jdk: 17],
                        ])
                        """, sourceSpecs -> sourceSpecs.path(ArchetypeCommonFile.JENKINSFILE.getPath())));
    }

    @Test
    void shouldHandleNullForkCount() {
        rewriteRun(
                spec -> spec.recipe(new UpdateJenkinsfileForJavaVersion(25)),
                // language=groovy
                groovy("""
                        buildPlugin(
                          forkCount: null,
                          configurations: [
                            [platform: 'linux', jdk: 21]
                          ]
                        )
                        """, """
                        /*
                         See the documentation for more options:
                         https://github.com/jenkins-infra/pipeline-library/
                        */
                        buildPlugin(
                          forkCount: '1C', // run this number of tests in parallel for faster feedback.  If the number terminates with a 'C', the value will be multiplied by the number of available CPU cores
                          useContainerAgent: true, // Set to `false` if you need to use Docker for containerized tests
                          configurations: [
                            [platform: 'linux', jdk: 25],
                            [platform: 'linux', jdk: 21],
                        ])
                        """, sourceSpecs -> sourceSpecs.path(ArchetypeCommonFile.JENKINSFILE.getPath())));
    }

    @Test
    void shouldLeaveModernConfigurationWithUnsupportedJdkUnchanged() {
        rewriteRun(
                spec -> spec.recipe(new UpdateJenkinsfileForJavaVersion(25, (Integer) null)),
                // language=groovy
                groovy("""
                        buildPlugin(
                          configurations: [
                            [platform: 'linux', jdk: 7]
                          ]
                        )
                        """, sourceSpecs -> sourceSpecs.path(ArchetypeCommonFile.JENKINSFILE.getPath())));
    }

    @Test
    void shouldReadJdkWrittenAsString() {
        rewriteRun(
                spec -> spec.recipe(new UpdateJenkinsfileForJavaVersion(25, List.of(8, 11, 17))),
                // language=groovy
                groovy("""
                    /*
                     See the documentation for more options:
                     https://github.com/jenkins-infra/pipeline-library/
                    */
                    buildPlugin(
                      forkCount: '1C', // run this number of tests in parallel for faster feedback.  If the number terminates with a 'C', the value will be multiplied by the number of available CPU cores
                      useContainerAgent: true, // Set to `false` if you need to use Docker for containerized tests
                      configurations: [
                        [platform: 'linux', jdk: '21'],
                        [platform: 'windows', jdk: "17"],
                    ])
                    """, """
                    /*
                     See the documentation for more options:
                     https://github.com/jenkins-infra/pipeline-library/
                    */
                    buildPlugin(
                      forkCount: '1C', // run this number of tests in parallel for faster feedback.  If the number terminates with a 'C', the value will be multiplied by the number of available CPU cores
                      useContainerAgent: true, // Set to `false` if you need to use Docker for containerized tests
                      configurations: [
                        [platform: 'linux', jdk: 25],
                        [platform: 'windows', jdk: 21],
                    ])
                    """, sourceSpecs -> sourceSpecs.path(ArchetypeCommonFile.JENKINSFILE.getPath())));
    }

    @Test
    void shouldKeepJenkinsVersionOfConfiguration() {
        rewriteRun(
                spec -> spec.recipe(new UpdateJenkinsfileForJavaVersion(25, List.of(8, 11, 17))),
                // language=groovy
                groovy("""
                    /*
                     See the documentation for more options:
                     https://github.com/jenkins-infra/pipeline-library/
                    */
                    buildPlugin(
                      forkCount: '1C', // run this number of tests in parallel for faster feedback.  If the number terminates with a 'C', the value will be multiplied by the number of available CPU cores
                      useContainerAgent: true, // Set to `false` if you need to use Docker for containerized tests
                      configurations: [
                        [platform: 'linux', jdk: 21],
                        [platform: 'windows', jdk: 21],
                        [platform: 'linux', jdk: 21, jenkins: '2.479.3'],
                    ])
                    """, """
                    /*
                     See the documentation for more options:
                     https://github.com/jenkins-infra/pipeline-library/
                    */
                    buildPlugin(
                      forkCount: '1C', // run this number of tests in parallel for faster feedback.  If the number terminates with a 'C', the value will be multiplied by the number of available CPU cores
                      useContainerAgent: true, // Set to `false` if you need to use Docker for containerized tests
                      configurations: [
                        [platform: 'linux', jdk: 25],
                        [platform: 'linux', jdk: 21],
                        [platform: 'windows', jdk: 21],
                        [platform: 'linux', jdk: 21, jenkins: '2.479.3'],
                    ])
                    """, sourceSpecs -> sourceSpecs.path(ArchetypeCommonFile.JENKINSFILE.getPath())));
    }

    @Test
    void shouldLeaveConfigurationsFromVariableUnchanged() {
        rewriteRun(
                spec -> spec.recipe(new UpdateJenkinsfileForJavaVersion(25, List.of(8, 11, 17))),
                // language=groovy
                groovy("""
                        def configurations = [
                          [platform: 'linux', jdk: 21],
                          [platform: 'windows', jdk: 21],
                        ]
                        buildPlugin(configurations: configurations)
                        """, sourceSpecs -> sourceSpecs.path(ArchetypeCommonFile.JENKINSFILE.getPath())));
    }

    @Test
    void shouldLeaveConfigurationWithVariableJdkUnchanged() {
        rewriteRun(
                spec -> spec.recipe(new UpdateJenkinsfileForJavaVersion(25, List.of(8, 11, 17))),
                // language=groovy
                groovy("""
                        def javaVersion = 21
                        buildPlugin(configurations: [
                          [platform: 'linux', jdk: javaVersion],
                          [platform: 'windows', jdk: 21],
                        ])
                        """, sourceSpecs -> sourceSpecs.path(ArchetypeCommonFile.JENKINSFILE.getPath())));
    }

    @Test
    void shouldLeaveConfigurationWithInterpolatedJenkinsVersionUnchanged() {
        rewriteRun(
                spec -> spec.recipe(new UpdateJenkinsfileForJavaVersion(25, List.of(8, 11, 17))),
                // language=groovy
                groovy("""
                        def minimumJenkins = '2.479.3'
                        buildPlugin(configurations: [
                          [platform: 'linux', jdk: 21],
                          [platform: 'linux', jdk: 21, jenkins: "${minimumJenkins}"],
                        ])
                        """, sourceSpecs -> sourceSpecs.path(ArchetypeCommonFile.JENKINSFILE.getPath())));
    }

    @Test
    void shouldLeaveLegacyConfigurationWithJenkinsVersionsUnchanged() {
        rewriteRun(
                spec -> spec.recipe(new UpdateJenkinsfileForJavaVersion(25, List.of(8, 11, 17))),
                // language=groovy
                groovy("""
                        buildPlugin(
                          platforms: ['linux'],
                          jdkVersions: [21],
                          jenkinsVersions: [null, '2.479.3']
                        )
                        """, sourceSpecs -> sourceSpecs.path(ArchetypeCommonFile.JENKINSFILE.getPath())));
    }

    @Test
    void shouldLeaveLegacyConfigurationWithUnsupportedJdkUnchanged() {
        rewriteRun(
                spec -> spec.recipe(new UpdateJenkinsfileForJavaVersion(25, (Integer) null)),
                // language=groovy
                groovy("""
                        buildPlugin(
                          platforms: ['linux'],
                          jdkVersions: [7]
                        )
                        """, sourceSpecs -> sourceSpecs.path(ArchetypeCommonFile.JENKINSFILE.getPath())));
    }

    @Test
    void shouldLeaveLegacyConfigurationWithUnknownPlatformUnchanged() {
        rewriteRun(
                spec -> spec.recipe(new UpdateJenkinsfileForJavaVersion(25, List.of(8, 11, 17))),
                // language=groovy
                groovy("""
                        buildPlugin(
                          platforms: ['linux', 'docker'],
                          jdkVersions: [21]
                        )
                        """, sourceSpecs -> sourceSpecs.path(ArchetypeCommonFile.JENKINSFILE.getPath())));
    }

    @Test
    void shouldUseDefaultPlatformsWhenOnlyJdkVersionsAreSet() {
        rewriteRun(
                spec -> spec.recipe(new UpdateJenkinsfileForJavaVersion(25, List.of(8, 11, 17))),
                // language=groovy
                groovy("""
                        buildPlugin(jdkVersions: [21])
                        """, """
                        /*
                         See the documentation for more options:
                         https://github.com/jenkins-infra/pipeline-library/
                        */
                        buildPlugin(
                          forkCount: '1C', // run this number of tests in parallel for faster feedback.  If the number terminates with a 'C', the value will be multiplied by the number of available CPU cores
                          useContainerAgent: true, // Set to `false` if you need to use Docker for containerized tests
                          configurations: [
                            [platform: 'linux', jdk: 25],
                            [platform: 'linux', jdk: 21],
                            [platform: 'windows', jdk: 21],
                        ])
                        """, sourceSpecs -> sourceSpecs.path(ArchetypeCommonFile.JENKINSFILE.getPath())));
    }

    @Test
    void shouldUseDefaultJdkWhenOnlyPlatformsAreSet() {
        rewriteRun(
                spec -> spec.recipe(new UpdateJenkinsfileForJavaVersion(25)),
                // language=groovy
                groovy("""
                        buildPlugin(platforms: ['linux', 'windows'])
                        """, """
                        /*
                         See the documentation for more options:
                         https://github.com/jenkins-infra/pipeline-library/
                        */
                        buildPlugin(
                          forkCount: '1C', // run this number of tests in parallel for faster feedback.  If the number terminates with a 'C', the value will be multiplied by the number of available CPU cores
                          useContainerAgent: true, // Set to `false` if you need to use Docker for containerized tests
                          configurations: [
                            [platform: 'linux', jdk: 25],
                            [platform: 'linux', jdk: 8],
                            [platform: 'windows', jdk: 8],
                        ])
                        """, sourceSpecs -> sourceSpecs.path(ArchetypeCommonFile.JENKINSFILE.getPath())));
    }

    @Test
    void shouldKeepJenkinsVersionWhenLimitingJdksMovesLowestToWindows() {
        rewriteRun(
                spec -> spec.recipe(new UpdateJenkinsfileForJavaVersion(25, 2)),
                // language=groovy
                groovy("""
                        buildPlugin(
                          useContainerAgent: true,
                          configurations: [
                            [platform: 'linux', jdk: 17],
                            [platform: 'linux', jdk: 21, jenkins: '2.479.3']
                          ]
                        )
                        """, """
                        /*
                         See the documentation for more options:
                         https://github.com/jenkins-infra/pipeline-library/
                        */
                        buildPlugin(
                          useContainerAgent: true,
                          forkCount: '1C', // Set to `false` if you need to use Docker for containerized tests
                          configurations: [
                            [platform: 'linux', jdk: 25],
                            [platform: 'windows', jdk: 21, jenkins: '2.479.3'],
                        ])
                        """, sourceSpecs -> sourceSpecs.path(ArchetypeCommonFile.JENKINSFILE.getPath())));
    }

    @Test
    void shouldKeepJenkinsVersionWhenRemovingJdksMovesLowestToWindows() {
        rewriteRun(
                spec -> spec.recipe(new UpdateJenkinsfileForJavaVersion(21, List.of(17))),
                // language=groovy
                groovy("""
                        buildPlugin(
                          useContainerAgent: true,
                          configurations: [
                            [platform: 'linux', jdk: 11, jenkins: '2.479.3'],
                            [platform: 'linux', jdk: 17],
                            [platform: 'windows', jdk: 17]
                          ]
                        )
                        """, """
                        /*
                         See the documentation for more options:
                         https://github.com/jenkins-infra/pipeline-library/
                        */
                        buildPlugin(
                          useContainerAgent: true,
                          forkCount: '1C', // Set to `false` if you need to use Docker for containerized tests
                          configurations: [
                            [platform: 'linux', jdk: 21],
                            [platform: 'windows', jdk: 11, jenkins: '2.479.3'],
                        ])
                        """, sourceSpecs -> sourceSpecs.path(ArchetypeCommonFile.JENKINSFILE.getPath())));
    }

    @Test
    void shouldUpdateBuildPluginInsideTimestamps() {
        rewriteRun(
                spec -> spec.recipe(new UpdateJenkinsfileForJavaVersion(25)),
                // language=groovy
                groovy("""
                        timestamps {
                          buildPlugin(
                            useContainerAgent: true,
                            configurations: [
                              [platform: 'linux', jdk: 17],
                              [platform: 'windows', jdk: 17]
                            ]
                          )
                        }
                        """, """
                        timestamps {
                          /*
                         See the documentation for more options:
                         https://github.com/jenkins-infra/pipeline-library/
                        */
                        buildPlugin(
                            useContainerAgent: true,
                          forkCount: '1C', // Set to `false` if you need to use Docker for containerized tests
                          configurations: [
                            [platform: 'linux', jdk: 25],
                            [platform: 'linux', jdk: 17],
                            [platform: 'windows', jdk: 17],
                        ])
                        }
                        """, sourceSpecs -> sourceSpecs.path(ArchetypeCommonFile.JENKINSFILE.getPath())));
    }

    @Test
    void shouldUpdateBuildPluginInsideNode() {
        rewriteRun(
                spec -> spec.recipe(new UpdateJenkinsfileForJavaVersion(25)),
                // language=groovy
                groovy("""
                        node {
                          buildPlugin(
                            useContainerAgent: true,
                            configurations: [
                              [platform: 'linux', jdk: 17],
                              [platform: 'windows', jdk: 17]
                            ]
                          )
                        }
                        """, """
                        node {
                          /*
                         See the documentation for more options:
                         https://github.com/jenkins-infra/pipeline-library/
                        */
                        buildPlugin(
                            useContainerAgent: true,
                          forkCount: '1C', // Set to `false` if you need to use Docker for containerized tests
                          configurations: [
                            [platform: 'linux', jdk: 25],
                            [platform: 'linux', jdk: 17],
                            [platform: 'windows', jdk: 17],
                        ])
                        }
                        """, sourceSpecs -> sourceSpecs.path(ArchetypeCommonFile.JENKINSFILE.getPath())));
    }

    @Test
    void shouldUpdateBuildPluginInsideTimeout() {
        rewriteRun(
                spec -> spec.recipe(new UpdateJenkinsfileForJavaVersion(25)),
                // language=groovy
                groovy("""
                        timeout(time: 1, unit: 'HOURS') {
                          buildPlugin(
                            useContainerAgent: true,
                            configurations: [
                              [platform: 'linux', jdk: 17],
                              [platform: 'windows', jdk: 17]
                            ]
                          )
                        }
                        """, """
                        timeout(time: 1, unit: 'HOURS') {
                          /*
                         See the documentation for more options:
                         https://github.com/jenkins-infra/pipeline-library/
                        */
                        buildPlugin(
                            useContainerAgent: true,
                          forkCount: '1C', // Set to `false` if you need to use Docker for containerized tests
                          configurations: [
                            [platform: 'linux', jdk: 25],
                            [platform: 'linux', jdk: 17],
                            [platform: 'windows', jdk: 17],
                        ])
                        }
                        """, sourceSpecs -> sourceSpecs.path(ArchetypeCommonFile.JENKINSFILE.getPath())));
    }

    @Test
    void shouldUpdateBuildPluginInsideMultipleNestedWrappers() {
        rewriteRun(
                spec -> spec.recipe(new UpdateJenkinsfileForJavaVersion(25)),
                // language=groovy
                groovy("""
                        timestamps {
                          timeout(time: 2, unit: 'HOURS') {
                            ansiColor('xterm') {
                              node {
                                buildPlugin(
                                  useContainerAgent: true,
                                  configurations: [
                                    [platform: 'linux', jdk: 17],
                                    [platform: 'windows', jdk: 17]
                                  ]
                                )
                              }
                            }
                          }
                        }
                        """, """
                        timestamps {
                          timeout(time: 2, unit: 'HOURS') {
                            ansiColor('xterm') {
                              node {
                                /*
                         See the documentation for more options:
                         https://github.com/jenkins-infra/pipeline-library/
                        */
                        buildPlugin(
                                  useContainerAgent: true,
                          forkCount: '1C', // Set to `false` if you need to use Docker for containerized tests
                          configurations: [
                            [platform: 'linux', jdk: 25],
                            [platform: 'linux', jdk: 17],
                            [platform: 'windows', jdk: 17],
                        ])
                              }
                            }
                          }
                        }
                        """, sourceSpecs -> sourceSpecs.path(ArchetypeCommonFile.JENKINSFILE.getPath())));
    }

    @Test
    void shouldLeaveUnrelatedMethodInvocationsUnchanged() {
        rewriteRun(
                spec -> spec.recipe(new UpdateJenkinsfileForJavaVersion(25)),
                // language=groovy
                groovy("""
                        timestamps {
                          timeout(time: 1, unit: 'HOURS') {
                            node {
                              echo 'hello'
                              sh 'mvn verify'
                            }
                          }
                        }
                        """, sourceSpecs -> sourceSpecs.path(ArchetypeCommonFile.JENKINSFILE.getPath())));
    }

    @Test
    void shouldNotChangeNestedBuildPluginAlreadyUsingTargetJdk() {
        rewriteRun(
                spec -> spec.recipe(new UpdateJenkinsfileForJavaVersion(25)),
                // language=groovy
                groovy("""
                        timestamps {
                          buildPlugin(
                            useContainerAgent: true,
                            configurations: [
                              [platform: 'linux', jdk: 25],
                              [platform: 'linux', jdk: 17]
                            ]
                          )
                        }
                        """, sourceSpecs -> sourceSpecs.path(ArchetypeCommonFile.JENKINSFILE.getPath())));
    }
}
