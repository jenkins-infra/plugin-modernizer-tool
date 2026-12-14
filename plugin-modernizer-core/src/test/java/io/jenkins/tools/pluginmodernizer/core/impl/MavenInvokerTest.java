package io.jenkins.tools.pluginmodernizer.core.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.jenkins.tools.pluginmodernizer.core.config.Config;
import io.jenkins.tools.pluginmodernizer.core.config.Settings;
import io.jenkins.tools.pluginmodernizer.core.model.JDK;
import io.jenkins.tools.pluginmodernizer.core.model.Plugin;
import io.jenkins.tools.pluginmodernizer.core.model.Recipe;
import io.jenkins.tools.pluginmodernizer.core.utils.JdkFetcher;
import java.io.IOException;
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
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.openrewrite.CsvDataTableStore;
import org.openrewrite.InMemoryExecutionContext;
import org.openrewrite.table.SourcesFileResults;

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

    @Mock
    private JdkFetcher jdkFetcher;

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
    }

    @Test
    void rewriteUsesItsOwnJdkAfterCompilation() throws Exception {
        Plugin local = Plugin.build("example", sources).withConfig(config).withJDK(JDK.JAVA_8);
        when(config.getRecipe()).thenReturn(recipe("io.jenkins.tools.pluginmodernizer.UpgradeBomVersion", "chore"));
        lenient().when(jdkFetcher.getJdkPath(8)).thenReturn(tempDir.resolve("jdk8"));
        lenient().when(jdkFetcher.getJdkPath(25)).thenReturn(tempDir.resolve("jdk25"));

        local.compile(mavenInvoker);
        local.runOpenRewrite(mavenInvoker);

        ArgumentCaptor<InvocationRequest> requests = ArgumentCaptor.forClass(InvocationRequest.class);
        verify(invoker, times(2)).execute(requests.capture());
        InvocationRequest compile = requests.getAllValues().getFirst();
        assertThat(compile.getJavaHome())
                .isEqualTo(JDK.JAVA_8.getHome(jdkFetcher).toFile());
        assertThat(compile.getArgs()).contains("process-test-classes");
        InvocationRequest rewrite = requests.getAllValues().getLast();
        assertThat(rewrite.getJavaHome())
                .isEqualTo(JDK.JAVA_25.getHome(jdkFetcher).toFile());
        assertThat(rewrite.getArgs())
                .contains("org.openrewrite.maven:rewrite-maven-plugin:" + Settings.MAVEN_REWRITE_PLUGIN_VERSION
                        + ":runNoFork");
    }

    @Test
    void metadataCollectionDoesNotCompileBeforeJdkDetection() throws MavenInvocationException {
        mavenInvoker.collectMetadata(plugin);

        assertThat(Settings.FETCH_METADATA_RECIPE.isSkipVerification()).isFalse();
        assertThat(capturedRewriteGoal()).endsWith(":runNoFork");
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
}
