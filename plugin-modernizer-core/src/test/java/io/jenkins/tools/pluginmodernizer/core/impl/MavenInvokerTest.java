package io.jenkins.tools.pluginmodernizer.core.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.jenkins.tools.pluginmodernizer.core.config.Config;
import io.jenkins.tools.pluginmodernizer.core.config.Settings;
import io.jenkins.tools.pluginmodernizer.core.model.JDK;
import io.jenkins.tools.pluginmodernizer.core.model.ModernizerException;
import io.jenkins.tools.pluginmodernizer.core.model.Plugin;
import io.jenkins.tools.pluginmodernizer.core.model.Recipe;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import org.apache.maven.artifact.versioning.ComparableVersion;
import org.apache.maven.executor.Executor;
import org.apache.maven.executor.ExecutorException;
import org.apache.maven.executor.ExecutorRequest;
import org.apache.maven.executor.ExecutorResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.openrewrite.CsvDataTableStore;
import org.openrewrite.InMemoryExecutionContext;
import org.openrewrite.table.SourcesFileResults;
import org.slf4j.LoggerFactory;

/**
 * Test for {@link MavenInvoker}.
 */
@ExtendWith(MockitoExtension.class)
@Execution(ExecutionMode.CONCURRENT)
public class MavenInvokerTest {

    @Mock
    private Config config;

    @Mock
    private MavenExecutorFactory executorFactory;

    @Mock
    private Executor executor;

    @Mock
    private ExecutorResult executorResult;

    @Mock
    private Plugin plugin;

    @InjectMocks
    private MavenInvoker mavenInvoker;

    @TempDir
    private Path tempDir;

    private Path sources;

    @BeforeEach
    void setUp() throws IOException {
        sources = Files.createDirectories(tempDir.resolve("sources"));
        Files.writeString(sources.resolve("pom.xml"), "<project/>");

        // isValidMavenHome only requires bin/mvn.cmd to exist, so no real Maven is needed
        Files.createDirectories(tempDir.resolve("maven/bin"));
        Files.writeString(tempDir.resolve("maven/bin/mvn.cmd"), "");

        lenient().when(plugin.getLocalRepository()).thenReturn(sources);
        lenient().when(plugin.getMavenPomDirectory()).thenReturn(sources);
        when(config.getConfiguredMavenHome()).thenReturn(tempDir.resolve("maven"));
        lenient().when(config.getMavenLocalRepo()).thenReturn(tempDir.resolve("repo"));
        lenient().when(config.getVersion()).thenReturn("999999-SNAPSHOT");
        when(executorFactory.create(tempDir.resolve("maven"))).thenReturn(executor);
        when(executor.execute(any())).thenReturn(executorResult);
        lenient().when(executorResult.success()).thenReturn(true);
    }

    private static Recipe recipe(String name, String... tags) {
        Recipe recipe = new Recipe();
        recipe.setName(name);
        recipe.setTags(Set.of(tags));
        return recipe;
    }

    private String capturedRewriteGoal() {
        ArgumentCaptor<ExecutorRequest> captor = ArgumentCaptor.forClass(ExecutorRequest.class);
        verify(executor).execute(captor.capture());
        return captor.getValue().arguments().stream()
                .filter(arg -> arg.startsWith("org.openrewrite.maven:rewrite-maven-plugin:"))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no rewrite goal was passed to maven"));
    }

    @Test
    void usesRunNoForkForSkipVerificationRecipe() {
        when(config.getRecipe())
                .thenReturn(recipe("io.jenkins.tools.pluginmodernizer.SetupJenkinsfile", "chore", "skip-verification"));

        mavenInvoker.invokeRewrite(plugin);

        assertThat(capturedRewriteGoal()).endsWith(":runNoFork");
        assertThat(capturedRewriteArgs()).noneMatch(arg -> arg.startsWith("-Drewrite.configLocation="));
    }

    @Test
    void usesRunForRecipeWithoutSkipVerification() {
        when(config.getRecipe()).thenReturn(recipe("io.jenkins.tools.pluginmodernizer.UpgradeBomVersion", "chore"));

        mavenInvoker.invokeRewrite(plugin);

        assertThat(capturedRewriteGoal()).endsWith(":run");
    }

    @Test
    void metadataCollectionKeepsForking() {
        mavenInvoker.collectMetadata(plugin);

        assertThat(Settings.FETCH_METADATA_RECIPE.isSkipVerification()).isFalse();
        assertThat(capturedRewriteGoal()).endsWith(":run");
        assertThat(capturedRewriteArgs()).contains("-Dmaven.javadoc.skip=true");
    }

    @Test
    void metadataCollectionCanReuseCompiledClasses() {
        mavenInvoker.collectMetadata(plugin, true);

        assertThat(capturedRewriteGoal()).endsWith(":runNoFork");
    }

    @Test
    void passesPluginNameForAddCodeOwnerRecipe() {
        when(config.getRecipe())
                .thenReturn(recipe("io.jenkins.tools.pluginmodernizer.AddCodeOwner", "chore", "skip-verification"));
        when(plugin.getLocalRepository()).thenReturn(sources);
        when(plugin.getName()).thenReturn("openstack-cloud");

        mavenInvoker.invokeRewrite(plugin);

        assertThat(capturedRewriteGoal()).endsWith(":runNoFork");
        assertThat(capturedRewriteArgs())
                .contains("-Drewrite.activeRecipes=io.jenkins.tools.pluginmodernizer.AddCodeOwner.local");
    }

    @ParameterizedTest
    @CsvSource({
        "true, SUCCESS",
        "true, FAILURE",
        "true, EXCEPTION",
        "false, SUCCESS",
        "false, FAILURE",
        "false, EXCEPTION"
    })
    void preservesProjectConfigurationAndCleansUpTemporaryConfig(boolean existingConfig, MavenOutcome outcome)
            throws Exception {
        Path originalConfig = sources.resolve("rewrite.yml");
        byte[] originalBytes = """
                # Preserve this configuration: 保留
                type: specs.openrewrite.org/v1beta/recipe
                name: example.ExistingRecipe
                recipeList:
                  - org.openrewrite.java.format.AutoFormat
                """.replace("\n", "\r\n").getBytes(StandardCharsets.UTF_8);
        if (existingConfig) {
            Files.write(originalConfig, originalBytes);
        }
        when(config.getRecipe())
                .thenReturn(recipe("io.jenkins.tools.pluginmodernizer.AddCodeOwner", "chore", "skip-verification"));
        when(plugin.getName()).thenReturn("badge");
        if (outcome != MavenOutcome.EXCEPTION) {
            when(executorResult.success()).thenReturn(outcome == MavenOutcome.SUCCESS);
        }
        when(executor.execute(any())).thenAnswer(invocation -> {
            if (existingConfig) {
                assertThat(Files.readAllBytes(originalConfig)).isEqualTo(originalBytes);
            } else {
                assertThat(originalConfig).doesNotExist();
            }
            ExecutorRequest request = invocation.getArgument(0);
            Path temporaryConfig = rewriteConfigPath(request.arguments());
            assertThat(temporaryConfig).isRegularFile().isNotEqualTo(originalConfig);
            assertThat(Files.readString(temporaryConfig))
                    .contains("name: io.jenkins.tools.pluginmodernizer.AddCodeOwner.local", "artifactId: badge");
            if (outcome == MavenOutcome.EXCEPTION) {
                throw new ExecutorException("Simulated Maven invocation failure");
            }
            return executorResult;
        });

        mavenInvoker.invokeRewrite(plugin);

        assertThat(rewriteConfigPath(capturedRewriteArgs())).doesNotExist();
        if (existingConfig) {
            assertThat(Files.readAllBytes(originalConfig)).isEqualTo(originalBytes);
        } else {
            assertThat(originalConfig).doesNotExist();
        }
    }

    private static Path rewriteConfigPath(java.util.List<String> args) {
        String prefix = "-Drewrite.configLocation=";
        return args.stream()
                .filter(arg -> arg.startsWith(prefix))
                .map(arg -> Path.of(arg.substring(prefix.length())))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no explicit rewrite configuration was passed to Maven"));
    }

    private enum MavenOutcome {
        SUCCESS,
        FAILURE,
        EXCEPTION
    }

    @Test
    void collectsAppliedRecipesFromMavenPomDirectoryForMultiModulePlugin() throws Exception {
        Path submodule = Files.createDirectories(sources.resolve("hpi"));
        Files.writeString(submodule.resolve("pom.xml"), "<project/>");
        when(plugin.getMavenPomDirectory()).thenReturn(submodule);
        String recipeName = "io.jenkins.tools.pluginmodernizer.UpgradeBomVersion";
        when(config.getRecipe()).thenReturn(recipe(recipeName, "chore"));

        writeDatatableResults(
                submodule.resolve("target/rewrite/datatables/previous"),
                recipeName,
                "io.jenkins.tools.pluginmodernizer.OldRecipe");
        when(executor.execute(any())).thenAnswer(invocation -> {
            writeDatatableResults(submodule.resolve("target/rewrite/datatables/current"), recipeName, recipeName);
            return executorResult;
        });

        mavenInvoker.invokeRewrite(plugin);

        verify(plugin).setAppliedRecipes(Set.of(recipeName));
    }

    @Test
    void collectsAppliedRecipesFromLocalRepositoryForAddCodeOwnerOnMultiModulePlugin() throws Exception {
        Path submodule = Files.createDirectories(sources.resolve("hpi"));
        Files.writeString(submodule.resolve("pom.xml"), "<project/>");
        lenient().when(plugin.getMavenPomDirectory()).thenReturn(submodule);
        when(plugin.getName()).thenReturn("openstack-cloud");
        when(config.getRecipe())
                .thenReturn(recipe("io.jenkins.tools.pluginmodernizer.AddCodeOwner", "chore", "skip-verification"));

        String localRecipe = "io.jenkins.tools.pluginmodernizer.AddCodeOwner.local";
        when(executor.execute(any())).thenAnswer(invocation -> {
            writeDatatableResults(sources.resolve("target/rewrite/datatables/current"), localRecipe, localRecipe);
            return executorResult;
        });

        mavenInvoker.invokeRewrite(plugin);

        verify(plugin).setAppliedRecipes(Set.of(localRecipe));
    }

    private static void writeDatatableResults(Path directory, String rootRecipe, String appliedRecipe) {
        try (var store = new CsvDataTableStore(directory)) {
            var table = new SourcesFileResults(org.openrewrite.Recipe.noop());
            var context = new InMemoryExecutionContext();
            store.insertRow(
                    table,
                    context,
                    new SourcesFileResults.Row("pom.xml", "pom.xml", rootRecipe, appliedRecipe, 60L, 1));
        }
    }

    private java.util.List<String> capturedRewriteArgs() {
        ArgumentCaptor<ExecutorRequest> captor = ArgumentCaptor.forClass(ExecutorRequest.class);
        verify(executor).execute(captor.capture());
        return captor.getValue().arguments();
    }

    @Test
    void stderrLinesAreLoggedAsWarningsNotErrors() {
        when(config.getRecipe()).thenReturn(recipe("io.jenkins.tools.pluginmodernizer.UpgradeBomVersion", "chore"));
        mavenInvoker.invokeRewrite(plugin);
        ArgumentCaptor<ExecutorRequest> captor = ArgumentCaptor.forClass(ExecutorRequest.class);
        verify(executor).execute(captor.capture());

        ch.qos.logback.classic.Logger logger =
                (ch.qos.logback.classic.Logger) LoggerFactory.getLogger(MavenInvoker.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        String line = "WARNING: A terminally deprecated method in sun.misc.Unsafe has been called";
        try {
            // A JDK warning that Maven prints on stderr during a successful build
            captor.getValue().stdErr().orElseThrow().write((line + "\n").getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new AssertionError(e);
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }

        assertThat(appender.list)
                .filteredOn(event -> event.getFormattedMessage().contains(line))
                .singleElement()
                .satisfies(event -> {
                    assertThat(event.getLevel()).isEqualTo(Level.WARN);
                    assertThat(event.getFormattedMessage()).doesNotContain("Something went wrong");
                });
    }

    @Test
    void runsMavenInThePluginDirectoryWithThePluginJdk() throws Exception {
        Path jdkHome = tempDir.resolve("jdk");
        JDK jdk = mock(JDK.class);
        when(jdk.getHome(any())).thenReturn(jdkHome);
        when(jdk.getMajor()).thenReturn(17);
        when(plugin.getJDK()).thenReturn(jdk);

        mavenInvoker.collectMetadata(plugin);

        ArgumentCaptor<ExecutorRequest> captor = ArgumentCaptor.forClass(ExecutorRequest.class);
        verify(executor).execute(captor.capture());
        ExecutorRequest request = captor.getValue();
        assertThat(request.cwd().toRealPath()).isEqualTo(sources.toRealPath());
        assertThat(request.arguments())
                .containsSequence("-f", sources.resolve("pom.xml").toString());
        assertThat(request.environmentVariables().orElseThrow())
                .containsEntry("JAVA_HOME", jdkHome.toString())
                .hasEntrySatisfying("MAVEN_OPTS", opts -> assertThat(opts).contains("--add-opens"));
        verify(executor).close();
    }

    @Test
    void recordsAnErrorWhenMavenCannotBeStarted() {
        ExecutorException failure = new ExecutorException("Cannot start");
        when(executor.execute(any())).thenThrow(failure);

        mavenInvoker.collectMetadata(plugin);

        verify(plugin).addError("Maven invocation failed", failure);
    }

    @Test
    void mavenVersionIgnoresLinesPrintedByTheJvm() {
        when(executor.execute(any())).thenAnswer(invocation -> {
            ExecutorRequest request = invocation.getArgument(0);
            try (var stdOut = request.stdOut().orElseThrow()) {
                stdOut.write("-XX:+PrintCommandLineFlags -XX:+UseG1GC \r\n3.10.3\r\n".getBytes(StandardCharsets.UTF_8));
            }
            return executorResult;
        });

        assertThat(mavenInvoker.getMavenVersion()).isEqualTo(new ComparableVersion("3.10.3"));
    }

    @Test
    void mavenVersionIsUnknownWhenMavenFails() {
        when(executorResult.success()).thenReturn(false);

        assertThat(mavenInvoker.getMavenVersion()).isNull();
    }

    @Test
    void validateMavenVersionIncludesDetectedAndMinimalVersions() {
        when(executor.execute(any())).thenAnswer(invocation -> {
            ExecutorRequest request = invocation.getArgument(0);
            try (var stdOut = request.stdOut().orElseThrow()) {
                stdOut.write("3.9.11\n".getBytes(StandardCharsets.UTF_8));
            }
            return executorResult;
        });

        assertThatThrownBy(() -> mavenInvoker.validateMavenVersion())
                .isInstanceOf(ModernizerException.class)
                .hasMessage("Maven version detected 3.9.11, is too old. Please use at least version "
                        + Settings.MAVEN_MINIMAL_VERSION);
    }

    @Test
    void validateMavenVersionAcceptsMinimalVersion() {
        when(executor.execute(any())).thenAnswer(invocation -> {
            ExecutorRequest request = invocation.getArgument(0);
            try (var stdOut = request.stdOut().orElseThrow()) {
                stdOut.write((Settings.MAVEN_MINIMAL_VERSION + "\n").getBytes(StandardCharsets.UTF_8));
            }
            return executorResult;
        });

        assertThatCode(() -> mavenInvoker.validateMavenVersion()).doesNotThrowAnyException();
    }
}
