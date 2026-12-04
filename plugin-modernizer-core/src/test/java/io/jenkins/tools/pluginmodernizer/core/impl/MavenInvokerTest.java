package io.jenkins.tools.pluginmodernizer.core.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.jenkins.tools.pluginmodernizer.core.config.Config;
import io.jenkins.tools.pluginmodernizer.core.config.Settings;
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

    private void failGroovyCompilation() throws Exception {
        lenient().when(jdkFetcher.getJdkPath(8)).thenReturn(tempDir);
        InvocationResult failure = mock(InvocationResult.class);
        when(failure.getExitCode()).thenReturn(1);
        when(invoker.execute(any()))
                .thenAnswer(call -> {
                    InvocationRequest request = call.getArgument(0);
                    request.getOutputHandler(null)
                            .consumeLine(
                                    "[ERROR] Failed to execute goal org.codehaus.gmavenplus:gmavenplus-plugin:2.1.0:generateTestStubs");
                    request.getOutputHandler(null)
                            .consumeLine(
                                    "[ERROR] General error during conversion: Unsupported class file major version 69");
                    return failure;
                })
                .thenReturn(invocationResult);
    }

    @Test
    void reusesLegacyBuildForRewriteAfterGroovyRejectsBytecode() throws Exception {
        failGroovyCompilation();

        mavenInvoker.collectMetadata(plugin);

        ArgumentCaptor<InvocationRequest> requests = ArgumentCaptor.forClass(InvocationRequest.class);
        verify(invoker, times(3)).execute(requests.capture());
        assertThat(requests.getAllValues().get(1).getArgs()).contains("process-test-classes");
        assertThat(requests.getAllValues().get(2).getArgs())
                .contains("org.openrewrite.maven:rewrite-maven-plugin:" + Settings.MAVEN_REWRITE_PLUGIN_VERSION
                        + ":runNoFork");
    }

    @Test
    void stopsIfLegacyBuildFails() throws Exception {
        failGroovyCompilation();
        when(invocationResult.getExitCode()).thenReturn(1);
        when(plugin.hasErrors()).thenReturn(true);

        mavenInvoker.collectMetadata(plugin);

        verify(plugin).addError(any(String.class));
        verify(invoker, times(2)).execute(any());
    }

    @Test
    void unrelatedRewriteFailureIsReported() throws MavenInvocationException {
        when(invocationResult.getExitCode()).thenReturn(1);

        mavenInvoker.collectMetadata(plugin);

        verify(plugin).addError(any(String.class));
        verify(invoker).execute(any());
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

    private java.util.List<String> capturedRewriteArgs() throws MavenInvocationException {
        ArgumentCaptor<InvocationRequest> captor = ArgumentCaptor.forClass(InvocationRequest.class);
        verify(invoker).execute(captor.capture());
        return captor.getValue().getArgs();
    }
}
