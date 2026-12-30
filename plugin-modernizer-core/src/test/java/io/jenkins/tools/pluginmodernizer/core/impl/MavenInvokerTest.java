package io.jenkins.tools.pluginmodernizer.core.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.jenkins.tools.pluginmodernizer.core.config.Config;
import io.jenkins.tools.pluginmodernizer.core.config.Settings;
import io.jenkins.tools.pluginmodernizer.core.model.Plugin;
import io.jenkins.tools.pluginmodernizer.core.model.Recipe;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import org.apache.maven.shared.invoker.InvocationRequest;
import org.apache.maven.shared.invoker.InvocationResult;
import org.apache.maven.shared.invoker.Invoker;
import org.apache.maven.shared.invoker.MavenInvocationException;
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
    private Invoker invoker;

    @Mock
    private InvocationResult invocationResult;

    @Mock
    private Plugin plugin;

    @InjectMocks
    private MavenInvoker mavenInvoker;

    @TempDir
    private Path tempDir;

    private Path sources;

    @BeforeEach
    void setUp() throws IOException, MavenInvocationException {
        sources = Files.createDirectories(tempDir.resolve("sources"));
        Files.writeString(sources.resolve("pom.xml"), "<project/>");

        // isValidMavenHome only requires bin/mvn.cmd to exist, so no real Maven is needed
        Files.createDirectories(tempDir.resolve("maven/bin"));
        Files.writeString(tempDir.resolve("maven/bin/mvn.cmd"), "");

        lenient().when(plugin.getLocalRepository()).thenReturn(sources);
        lenient().when(plugin.getMavenPomDirectory()).thenReturn(sources);
        when(config.getConfiguredMavenHome()).thenReturn(tempDir.resolve("maven"));
        when(config.getMavenLocalRepo()).thenReturn(tempDir.resolve("repo"));
        when(config.getVersion()).thenReturn("999999-SNAPSHOT");
        when(invoker.execute(any())).thenReturn(invocationResult);
    }

    private static Recipe recipe(String name, String... tags) {
        Recipe recipe = new Recipe();
        recipe.setName(name);
        recipe.setTags(Set.of(tags));
        return recipe;
    }

    private String capturedRewriteGoal() throws MavenInvocationException {
        ArgumentCaptor<InvocationRequest> captor = ArgumentCaptor.forClass(InvocationRequest.class);
        verify(invoker).execute(captor.capture());
        return captor.getValue().getArgs().stream()
                .filter(arg -> arg.startsWith("org.openrewrite.maven:rewrite-maven-plugin:"))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no rewrite goal was passed to maven"));
    }

    @Test
    void usesRunNoForkForSkipVerificationRecipe() throws MavenInvocationException {
        when(config.getRecipe())
                .thenReturn(recipe("io.jenkins.tools.pluginmodernizer.SetupJenkinsfile", "chore", "skip-verification"));

        mavenInvoker.invokeRewrite(plugin);

        assertThat(capturedRewriteGoal()).endsWith(":runNoFork");
        assertThat(capturedRewriteArgs()).noneMatch(arg -> arg.startsWith("-Drewrite.configLocation="));
    }

    @Test
    void usesRunForRecipeWithoutSkipVerification() throws MavenInvocationException {
        when(config.getRecipe()).thenReturn(recipe("io.jenkins.tools.pluginmodernizer.UpgradeBomVersion", "chore"));

        mavenInvoker.invokeRewrite(plugin);

        assertThat(capturedRewriteGoal()).endsWith(":run");
    }

    @Test
    void metadataCollectionKeepsForking() throws MavenInvocationException {
        mavenInvoker.collectMetadata(plugin);

        assertThat(Settings.FETCH_METADATA_RECIPE.isSkipVerification()).isFalse();
        assertThat(capturedRewriteGoal()).endsWith(":run");
        assertThat(capturedRewriteArgs()).contains("-Dmaven.javadoc.skip=true");
    }

    @Test
    void passesPluginNameForAddCodeOwnerRecipe() throws MavenInvocationException {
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
            when(invocationResult.getExitCode()).thenReturn(outcome == MavenOutcome.FAILURE ? 1 : 0);
        }
        when(invoker.execute(any())).thenAnswer(invocation -> {
            if (existingConfig) {
                assertThat(Files.readAllBytes(originalConfig)).isEqualTo(originalBytes);
            } else {
                assertThat(originalConfig).doesNotExist();
            }
            InvocationRequest request = invocation.getArgument(0);
            Path temporaryConfig = rewriteConfigPath(request.getArgs());
            assertThat(temporaryConfig).isRegularFile().isNotEqualTo(originalConfig);
            assertThat(Files.readString(temporaryConfig))
                    .contains("name: io.jenkins.tools.pluginmodernizer.AddCodeOwner.local", "artifactId: badge");
            if (outcome == MavenOutcome.EXCEPTION) {
                throw new MavenInvocationException("Simulated Maven invocation failure");
            }
            return invocationResult;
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
        when(invoker.execute(any())).thenAnswer(invocation -> {
            writeDatatableResults(submodule.resolve("target/rewrite/datatables/current"), recipeName, recipeName);
            return invocationResult;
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
        when(invoker.execute(any())).thenAnswer(invocation -> {
            writeDatatableResults(sources.resolve("target/rewrite/datatables/current"), localRecipe, localRecipe);
            return invocationResult;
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

    private java.util.List<String> capturedRewriteArgs() throws MavenInvocationException {
        ArgumentCaptor<InvocationRequest> captor = ArgumentCaptor.forClass(InvocationRequest.class);
        verify(invoker).execute(captor.capture());
        return captor.getValue().getArgs();
    }

    @Test
    void stderrLinesAreLoggedAsWarningsNotErrors() throws MavenInvocationException {
        when(config.getRecipe()).thenReturn(recipe("io.jenkins.tools.pluginmodernizer.UpgradeBomVersion", "chore"));
        mavenInvoker.invokeRewrite(plugin);
        ArgumentCaptor<InvocationRequest> captor = ArgumentCaptor.forClass(InvocationRequest.class);
        verify(invoker).execute(captor.capture());

        ch.qos.logback.classic.Logger logger =
                (ch.qos.logback.classic.Logger) LoggerFactory.getLogger(MavenInvoker.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        String line = "WARNING: A terminally deprecated method in sun.misc.Unsafe has been called";
        try {
            // A JDK warning that Maven prints on stderr during a successful build
            captor.getValue().getErrorHandler(null).consumeLine(line);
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
}
