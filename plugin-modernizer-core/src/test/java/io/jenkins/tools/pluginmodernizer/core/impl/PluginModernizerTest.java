package io.jenkins.tools.pluginmodernizer.core.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.*;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.google.inject.Guice;
import com.google.inject.util.Modules;
import io.jenkins.tools.pluginmodernizer.core.GuiceModule;
import io.jenkins.tools.pluginmodernizer.core.config.Config;
import io.jenkins.tools.pluginmodernizer.core.config.Settings;
import io.jenkins.tools.pluginmodernizer.core.extractor.PluginMetadata;
import io.jenkins.tools.pluginmodernizer.core.github.GHService;
import io.jenkins.tools.pluginmodernizer.core.model.JDK;
import io.jenkins.tools.pluginmodernizer.core.model.ModernizerException;
import io.jenkins.tools.pluginmodernizer.core.model.OptOutPluginsData;
import io.jenkins.tools.pluginmodernizer.core.model.Plugin;
import io.jenkins.tools.pluginmodernizer.core.model.PluginProcessingException;
import io.jenkins.tools.pluginmodernizer.core.model.PluginVersionData;
import io.jenkins.tools.pluginmodernizer.core.model.PreconditionError;
import io.jenkins.tools.pluginmodernizer.core.model.Recipe;
import io.jenkins.tools.pluginmodernizer.core.utils.PluginService;
import java.io.IOException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.maven.artifact.versioning.ComparableVersion;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

class PluginModernizerTest {
    @TempDir
    private Path tempDir;

    @Mock
    private Config config;

    @Mock
    private MavenInvoker mavenInvoker;

    @Mock
    private GHService ghService;

    @Mock
    private PluginService pluginService;

    @Mock
    private CacheManager cacheManager;

    @Mock
    private Logger LOG;

    @InjectMocks
    private PluginModernizer pluginModernizer;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
    }

    @Test
    void implicitJdkFallbackReadsModulePomForMultiModulePlugins() {
        Plugin plugin = mock(Plugin.class);
        Path repositoryRoot = Paths.get("/repo");
        Path hpiModule = repositoryRoot.resolve("plugin");
        when(plugin.getMavenPomDirectory()).thenReturn(hpiModule);
        when(plugin.getLocalRepository()).thenReturn(repositoryRoot);
        assertEquals(hpiModule.resolve("pom.xml"), pluginModernizer.pomForImplicitJdkFallback(plugin));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void testVerificationSuccessMessage(boolean verificationFails) throws Exception {
        Plugin plugin = mock(Plugin.class);
        PluginMetadata metadata = mock(PluginMetadata.class);
        when(plugin.getName()).thenReturn("test-plugin");
        when(plugin.isLocal()).thenReturn(true);
        when(plugin.hasMetadata()).thenReturn(true);
        when(plugin.getMetadata()).thenReturn(metadata);
        when(plugin.getMavenPomDirectory()).thenReturn(tempDir);
        when(plugin.getLocalRepository()).thenReturn(tempDir);
        when(metadata.getJdks()).thenReturn(Set.of(JDK.JAVA_21));
        when(metadata.getJenkinsVersion()).thenReturn("2.479.3");
        when(metadata.getProperties()).thenReturn(Map.of());
        when(config.isSkipMetadata()).thenReturn(true);
        doAnswer(invocation -> {
                    when(plugin.hasErrors()).thenReturn(verificationFails);
                    when(config.isFetchMetadataOnly()).thenReturn(true);
                    return null;
                })
                .when(plugin)
                .verify(mavenInvoker);

        java.lang.reflect.Method process = PluginModernizer.class.getDeclaredMethod("process", Plugin.class);
        process.setAccessible(true);
        ch.qos.logback.classic.Logger logger =
                (ch.qos.logback.classic.Logger) LoggerFactory.getLogger(PluginModernizer.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            process.invoke(pluginModernizer, plugin);
            verify(plugin).verify(mavenInvoker);
            assertEquals(!verificationFails, appender.list.stream().anyMatch(event -> event.getFormattedMessage()
                    .equals("Plugin test-plugin verified successfully with JDK 21")));
            assertEquals(verificationFails, appender.list.stream().anyMatch(event -> event.getFormattedMessage()
                    .equals("Plugin test-plugin failed to verify with JDK 21")));
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    @Test
    void testVerifyUsesJdkOfUpgradedJenkinsVersion() throws Exception {
        assertEquals(
                JDK.JAVA_21,
                verifyAfterRecipe(
                        "<jenkins.baseline>2.568</jenkins.baseline>"
                                + "<jenkins.version>${jenkins.baseline}.3</jenkins.version>",
                        null));
        assertEquals(JDK.JAVA_17, verifyAfterRecipe("<jenkins.version>2.479.3</jenkins.version>", null));
    }

    @Test
    void testVerifyUsesJenkinsVersionOfRootPom() throws Exception {
        assertEquals(JDK.JAVA_21, verifyAfterRecipe("", "<jenkins.version>2.568.3</jenkins.version>"));
    }

    @Test
    void testVerifyUsesJenkinsVersionOfRootPomForLocalMultiModulePlugin() throws Exception {
        Path root = Files.createTempDirectory(tempDir, "plugin");
        Path module = Files.createDirectory(root.resolve("module"));

        // The root is unknown for a local plugin, both directories are the module
        assertEquals(JDK.JAVA_21, verifyAfterRecipe(module, module, "", "<jenkins.version>2.568.3</jenkins.version>"));
    }

    @Test
    void testVerifyResolvesBaselineOfRootPom() throws Exception {
        String version = "<jenkins.version>${jenkins.baseline}.3</jenkins.version>";
        assertEquals(JDK.JAVA_21, verifyAfterRecipe(version, "<jenkins.baseline>2.568</jenkins.baseline>"));
        // The version of the module is used even if the root pom has its own
        assertEquals(
                JDK.JAVA_21,
                verifyAfterRecipe(
                        version,
                        "<jenkins.baseline>2.568</jenkins.baseline><jenkins.version>2.479.3</jenkins.version>"));
    }

    @Test
    void testVerifyUsesBaselineOfModuleInVersionOfRootPom() throws Exception {
        assertEquals(
                JDK.JAVA_21,
                verifyAfterRecipe(
                        "<jenkins.baseline>2.568</jenkins.baseline>",
                        "<jenkins.baseline>2.479</jenkins.baseline>"
                                + "<jenkins.version>${jenkins.baseline}.3</jenkins.version>"));
    }

    @Test
    void testVerifyIgnoresRootPomWhenVersionOfModuleIsUnresolved() throws Exception {
        assertEquals(
                JDK.JAVA_8,
                verifyAfterRecipe(
                        "<jenkins.version>${core.version}</jenkins.version>",
                        "<jenkins.version>2.568.3</jenkins.version>"));
    }

    @Test
    void testVerifyKeepsMetadataJenkinsVersionWhenPomHasNone() throws Exception {
        assertEquals(JDK.JAVA_8, verifyAfterRecipe("", null));
        assertEquals(JDK.JAVA_8, verifyAfterRecipe("<jenkins.version>${core.version}</jenkins.version>", null));
    }

    /**
     * Process a plugin with metadata for Java 8 and Jenkins 2.164.3, and a recipe changing its properties
     * @param properties The pom properties after the recipe
     * @param rootProperties The root pom properties after the recipe, or null if the plugin has a single module
     * @return The JDK used to verify the plugin
     */
    private JDK verifyAfterRecipe(String properties, String rootProperties) throws Exception {
        Path repository = Files.createTempDirectory(tempDir, "plugin");
        Path module = rootProperties == null ? repository : Files.createDirectory(repository.resolve("module"));
        return verifyAfterRecipe(repository, module, properties, rootProperties);
    }

    private JDK verifyAfterRecipe(Path repository, Path module, String properties, String rootProperties)
            throws Exception {
        writePom(module, "<jenkins.version>2.164.3</jenkins.version>");

        Plugin plugin = mock(Plugin.class);
        PluginMetadata metadata = mock(PluginMetadata.class);
        when(plugin.getName()).thenReturn("test-plugin");
        when(plugin.isLocal()).thenReturn(true);
        when(plugin.hasMetadata()).thenReturn(true);
        when(plugin.getMetadata()).thenReturn(metadata);
        when(plugin.getMavenPomDirectory()).thenReturn(module);
        when(plugin.getLocalRepository()).thenReturn(repository);
        when(metadata.getJdks()).thenReturn(Set.of(JDK.JAVA_8));
        when(metadata.getJenkinsVersion()).thenReturn("2.164.3");
        when(metadata.getProperties()).thenReturn(Map.of());
        when(config.isSkipMetadata()).thenReturn(true);
        doAnswer(invocation -> {
                    writePom(module, properties);
                    if (rootProperties != null) {
                        writePom(module.getParent(), rootProperties);
                    }
                    return null;
                })
                .when(plugin)
                .runOpenRewrite(mavenInvoker);

        AtomicReference<JDK> currentJdk = new AtomicReference<>();
        AtomicReference<JDK> verifyJdk = new AtomicReference<>();
        doAnswer(invocation -> {
                    currentJdk.set(invocation.getArgument(0));
                    return plugin;
                })
                .when(plugin)
                .withJDK(any());
        // Failing the verification stops the process there
        doAnswer(invocation -> {
                    verifyJdk.set(currentJdk.get());
                    when(plugin.hasErrors()).thenReturn(true);
                    return null;
                })
                .when(plugin)
                .verify(mavenInvoker);

        java.lang.reflect.Method process = PluginModernizer.class.getDeclaredMethod("process", Plugin.class);
        process.setAccessible(true);
        process.invoke(pluginModernizer, plugin);
        return verifyJdk.get();
    }

    private void writePom(Path directory, String properties) throws IOException {
        Files.writeString(
                directory.resolve("pom.xml"),
                "<project><parent><artifactId>root</artifactId></parent><artifactId>"
                        + (directory.endsWith("module") ? "module" : "root") + "</artifactId><properties>" + properties
                        + "</properties></project>");
    }

    @Test
    void testDryRunReportsFailedVerification() throws Exception {
        Plugin plugin = mock(Plugin.class);
        PluginMetadata metadata = mock(PluginMetadata.class);
        when(plugin.getName()).thenReturn("test-plugin");
        when(plugin.isLocal()).thenReturn(true);
        when(plugin.hasMetadata()).thenReturn(true);
        when(plugin.getMetadata()).thenReturn(metadata);
        // No pom, so the Jenkins version of the metadata is used for verification
        when(plugin.getMavenPomDirectory()).thenReturn(Files.createTempDirectory(tempDir, "plugin"));
        when(plugin.getModifiedFiles()).thenReturn(Set.of());
        when(metadata.getJdks()).thenReturn(Set.of(JDK.JAVA_21));
        when(metadata.getJenkinsVersion()).thenReturn("2.479.3");
        when(metadata.getProperties()).thenReturn(Map.of());
        when(config.isDryRun()).thenReturn(true);
        when(config.isSkipMetadata()).thenReturn(true);
        // The build of the modernized plugin fails
        doAnswer(invocation -> {
                    when(plugin.hasErrors()).thenReturn(true);
                    return null;
                })
                .when(plugin)
                .verify(mavenInvoker);
        doAnswer(invocation -> {
                    when(plugin.hasErrors()).thenReturn(false);
                    return plugin;
                })
                .when(plugin)
                .withoutErrors();
        doAnswer(invocation -> {
                    when(plugin.getModifiedFiles()).thenReturn(Set.of("pom.xml"));
                    return null;
                })
                .when(plugin)
                .commit(ghService);
        doAnswer(invocation -> {
                    when(plugin.hasErrors()).thenReturn(true);
                    return null;
                })
                .when(plugin)
                .addError(any(String.class));

        java.lang.reflect.Method process = PluginModernizer.class.getDeclaredMethod("process", Plugin.class);
        process.setAccessible(true);
        boolean success = (boolean) process.invoke(pluginModernizer, plugin);

        // The changes are still collected so the dry run can show them
        verify(plugin).commit(ghService);
        verify(plugin).addError(startsWith("Plugin failed verification after modernization"));
        assertFalse(success);
    }

    @Test
    void testPrintResultsListsModifiedFilesOfFailedDryRun() throws Exception {
        Plugin plugin = mock(Plugin.class);
        when(plugin.getName()).thenReturn("test-plugin");
        when(plugin.hasErrors()).thenReturn(true);
        when(plugin.getErrors())
                .thenReturn(List.of(
                        new PluginProcessingException("Plugin failed verification after modernization", plugin)));
        when(plugin.getMetadata()).thenReturn(mock(PluginMetadata.class));
        when(plugin.getModifiedFiles()).thenReturn(Set.of("pom.xml"));
        when(plugin.getLocalRepository()).thenReturn(Paths.get("test-plugin"));
        when(config.isDryRun()).thenReturn(true);

        List<String> messages = invokePrintResults(plugin);

        assertTrue(messages.contains("Error: Plugin failed verification after modernization"));
        assertTrue(messages.stream().anyMatch(message -> message.startsWith("Dry run mode.")));
        assertTrue(messages.contains("Modified file: pom.xml"));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void testPrintResultsReportsNoChangeWithoutModifiedFiles(boolean dryRun) throws Exception {
        Plugin plugin = mock(Plugin.class);
        when(plugin.getName()).thenReturn("test-plugin");
        when(plugin.hasErrors()).thenReturn(false);
        when(plugin.getMetadata()).thenReturn(mock(PluginMetadata.class));
        when(plugin.getModifiedFiles()).thenReturn(Set.of());
        when(plugin.getLocalRepository()).thenReturn(Paths.get("test-plugin"));
        when(config.isDryRun()).thenReturn(dryRun);

        List<String> messages = invokePrintResults(plugin);

        assertEquals(true, messages.contains("Recipe didn't make any change."));
        assertEquals(false, messages.stream().anyMatch(message -> message.startsWith("Dry run mode.")));
        assertEquals(false, messages.stream().anyMatch(message -> message.startsWith("Pull request was open")));
        verify(plugin, never()).getRemoteRepository(any());
    }

    @Test
    void testPrintResultsListsModifiedFilesInDryRun() throws Exception {
        Plugin plugin = mock(Plugin.class);
        when(plugin.getName()).thenReturn("test-plugin");
        when(plugin.hasErrors()).thenReturn(false);
        when(plugin.getMetadata()).thenReturn(mock(PluginMetadata.class));
        when(plugin.getModifiedFiles()).thenReturn(Set.of(".gitignore"));
        when(plugin.getLocalRepository()).thenReturn(Paths.get("test-plugin"));
        when(config.isDryRun()).thenReturn(true);

        List<String> messages = invokePrintResults(plugin);

        assertEquals(true, messages.stream().anyMatch(message -> message.startsWith("Dry run mode.")));
        assertEquals(true, messages.contains("Modified file: .gitignore"));
        assertEquals(false, messages.contains("Recipe didn't make any change."));
    }

    private List<String> invokePrintResults(Plugin plugin) throws Exception {
        java.lang.reflect.Method printResults = PluginModernizer.class.getDeclaredMethod("printResults", List.class);
        printResults.setAccessible(true);
        ch.qos.logback.classic.Logger logger =
                (ch.qos.logback.classic.Logger) LoggerFactory.getLogger(PluginModernizer.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            printResults.invoke(pluginModernizer, List.of(plugin));
            return appender.list.stream()
                    .map(ILoggingEvent::getFormattedMessage)
                    .toList();
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    @Test
    void excludesPluginsAfterApplyingSelectionAndLabelFilters() {
        Plugin git = Plugin.build("git");
        Plugin workflow = Plugin.build("workflow-job");
        Plugin keep = Plugin.build("credentials");
        when(config.isMaintainedPlugins()).thenReturn(false);
        when(config.getTopPluginsCount()).thenReturn(0);
        when(config.getPlugins()).thenReturn(List.of(git, workflow, keep));
        when(config.getPluginLabels()).thenReturn(List.of("api-plugin"));
        when(config.getExcludedPlugins()).thenReturn(List.of("git", "workflow-job"));
        when(pluginService.getLabels(git)).thenReturn(List.of("api-plugin"));
        when(pluginService.getLabels(workflow)).thenReturn(List.of("api-plugin"));
        when(pluginService.getLabels(keep)).thenReturn(List.of("api-plugin"));

        assertEquals(List.of(keep), pluginModernizer.getPlugins());
    }

    @Test
    void exclusionIsOptionalAndDoesNotChangeExistingPluginSelection() {
        Plugin keep = Plugin.build("credentials");
        Plugin git = Plugin.build("git");
        when(config.isMaintainedPlugins()).thenReturn(false);
        when(config.getTopPluginsCount()).thenReturn(0);
        when(config.getPlugins()).thenReturn(List.of(keep, git));
        when(config.getPluginLabels()).thenReturn(List.of());
        when(config.getExcludedPlugins()).thenReturn(List.of());

        assertEquals(List.of(keep, git), pluginModernizer.getPlugins());
    }

    @Test
    void exclusionAlsoAppliesWhenSelectingMaintainedPlugins() {
        Plugin keep = Plugin.build("credentials");
        Plugin excluded = Plugin.build("git");
        when(config.isMaintainedPlugins()).thenReturn(true);
        when(config.getMaintainer()).thenReturn("alice");
        when(config.getPluginLabels()).thenReturn(List.of());
        when(config.getExcludedPlugins()).thenReturn(List.of("git"));
        when(pluginService.getMaintainedPlugins("alice")).thenReturn(List.of(keep, excluded));

        assertEquals(List.of(keep), pluginModernizer.getPlugins());
    }

    @Test
    void testValidate() {
        when(ghService.isConnected()).thenReturn(true);
        pluginModernizer.validate();
        verify(mavenInvoker).validateMaven();
        verify(mavenInvoker).validateMavenVersion();
        verify(ghService, never()).connect();
    }

    @Test
    void testIsDryRun() {
        when(config.isDryRun()).thenReturn(true);
        assertEquals(true, pluginModernizer.isDryRun());
    }

    @Test
    void testGetGithubOwner() {
        when(ghService.getGithubOwner()).thenReturn("owner");
        assertEquals("owner", pluginModernizer.getGithubOwner());
    }

    @Test
    void testGetSshPrivateKey() {
        Path keyPath = Paths.get("/test/key");
        when(config.getSshPrivateKey()).thenReturn(keyPath);
        assertEquals(keyPath.toString(), pluginModernizer.getSshPrivateKeyPath());
    }

    @Test
    void testGetMavenVersion_withValidVersion() {
        when(mavenInvoker.getMavenVersion()).thenReturn(new ComparableVersion("3.8.1"));
        assertEquals("3.8.1", pluginModernizer.getMavenVersion());
    }

    @Test
    void testGetMavenVersion_withNullVersion() {
        when(mavenInvoker.getMavenVersion()).thenReturn(null);
        assertEquals("unknown", pluginModernizer.getMavenVersion());
    }

    @Test
    void testGetMavenHome() {
        Path mavenPath = Paths.get("/test/maven");
        when(config.getMavenHome()).thenReturn(mavenPath);
        assertEquals(mavenPath.toString(), pluginModernizer.getMavenHome());
    }

    @Test
    void testGetMavenLocalRepo() {
        Path repoPath = Paths.get("/test/repo");
        when(config.getMavenLocalRepo()).thenReturn(repoPath);
        assertEquals(repoPath.toString(), pluginModernizer.getMavenLocalRepo());
    }

    @Test
    void testGetCachePath() {
        Path cachePath = Paths.get("/test/cache");
        when(config.getCachePath()).thenReturn(cachePath);
        assertEquals(cachePath.toString(), pluginModernizer.getCachePath());
    }

    @Test
    void testGetJavaVersion() {
        assertEquals(System.getProperty("java.version"), pluginModernizer.getJavaVersion());
    }

    @Test
    void testCleanCache() {
        pluginModernizer.cleanCache();
        verify(cacheManager).wipe();
    }

    @Test
    public void testListRecipes() {

        PluginModernizer spyPluginModernizer = spy(pluginModernizer);

        Recipe recipe1 = createMockRecipe("RecipeA", "Description A");
        Recipe recipe2 = createMockRecipe("RecipeC", "Description C");

        // Create a sorted list to simulate what would be returned after sorting
        List<Recipe> sortedMockRecipes = Arrays.asList(recipe1, recipe2);

        doAnswer(invocation -> {
                    sortedMockRecipes.stream()
                            .forEach(recipe -> LOG.info(
                                    "{} - {}",
                                    recipe.getName().replaceAll(Settings.RECIPE_FQDN_PREFIX + ".", ""),
                                    recipe.getDescription()));
                    return null;
                })
                .when(spyPluginModernizer)
                .listRecipes();

        // Call the method
        spyPluginModernizer.listRecipes();

        // Verify logger interactions
        verify(LOG).info(eq("{} - {}"), eq("RecipeA"), eq("Description A"));
        verify(LOG).info(eq("{} - {}"), eq("RecipeC"), eq("Description C"));
    }

    @Test
    public void testStart() throws Exception {
        // Setup for validation step
        when(ghService.isConnected()).thenReturn(true);

        // Setup config values for logging
        Recipe mockRecipe = mock(Recipe.class);
        when(mockRecipe.getName()).thenReturn("TestRecipe");

        Plugin plugin1 = mock(Plugin.class);
        Plugin plugin2 = mock(Plugin.class);
        List<Plugin> mockPlugins = Arrays.asList(plugin1, plugin2);

        when(config.getPlugins()).thenReturn(mockPlugins);
        when(config.getRecipe()).thenReturn(mockRecipe);
        when(config.getJenkinsUpdateCenter()).thenReturn(new URL("https://update-center-url.com"));
        when(config.getJenkinsPluginVersions()).thenReturn(new URL("https://plugin-versions-url.com"));
        when(config.getPluginHealthScore()).thenReturn(new URL("https://health-score-url.com"));
        when(config.getPluginStatsInstallations()).thenReturn(new URL("https://stats-installations-url.com"));
        when(config.getCachePath()).thenReturn(Paths.get("cache-path"));
        when(config.getMavenHome()).thenReturn(Paths.get("maven-home"));
        when(config.getMavenLocalRepo()).thenReturn(Paths.get("maven-local-repo"));
        when(config.isDryRun()).thenReturn(true);

        when(ghService.isSshKeyAuth()).thenReturn(false);

        PluginModernizer pluginModernizerSpy = spy(pluginModernizer);

        pluginModernizerSpy.start();

        // Verify public method interactions
        verify(pluginModernizerSpy).validate();
        verify(cacheManager).init();
        verify(pluginService).getPluginVersionData();
    }

    @Test
    void testStartWithRecipeReconfiguresBeforeProcessing() {
        when(ghService.isConnected()).thenReturn(true);
        Recipe recipe = mock(Recipe.class);
        when(recipe.getName()).thenReturn("TestRecipe");
        when(config.getRecipe()).thenReturn(recipe);
        when(config.getCachePath()).thenReturn(Paths.get("cache-path"));
        when(config.getMavenHome()).thenReturn(Paths.get("maven-home"));
        when(config.getMavenLocalRepo()).thenReturn(Paths.get("maven-local-repo"));

        pluginModernizer.start(List.of(), recipe, false);

        var order = inOrder(config, ghService, cacheManager);
        order.verify(config).reconfigure(recipe, false);
        order.verify(ghService).validate();
        order.verify(cacheManager).init();
    }

    @Test
    void testDiscardPreconditionOnlyMetadata() throws Exception {
        java.lang.reflect.Method discard =
                PluginModernizer.class.getDeclaredMethod("discardPreconditionOnlyMetadata", Plugin.class);
        discard.setAccessible(true);

        // Saved before running Maven: only lists the precondition errors of that tree
        Plugin stubPlugin = Plugin.build("stub-plugin");
        PluginMetadata stub = new PluginMetadata();
        stub.setErrors(Set.of(PreconditionError.MISSING_MAVEN_CONFIG));
        stubPlugin.setMetadata(stub);
        discard.invoke(pluginModernizer, stubPlugin);
        assertNull(stubPlugin.getMetadata());

        // Collected by Maven: kept
        Plugin collectedPlugin = Plugin.build("collected-plugin");
        PluginMetadata collected = new PluginMetadata();
        collected.setErrors(Set.of());
        collectedPlugin.setMetadata(collected);
        discard.invoke(pluginModernizer, collectedPlugin);
        assertSame(collected, collectedPlugin.getMetadata());
    }

    @Test
    void testProcessSkipsPluginNotInUpdateCenter() throws Exception {
        // Setup
        Plugin plugin = Plugin.build("non-existent-plugin");
        when(config.getPlugins()).thenReturn(Arrays.asList(plugin));
        when(pluginService.existsInUpdateCenter(plugin)).thenReturn(false);

        // Mock recipe
        Recipe mockRecipe = mock(Recipe.class);
        when(mockRecipe.getName()).thenReturn("MockRecipe");
        when(config.getRecipe()).thenReturn(mockRecipe);

        // Create a spy to access the private process method
        PluginModernizer pluginModernizerSpy = spy(pluginModernizer);

        // Mock the start method to call our test directly
        doNothing().when(pluginModernizerSpy).validate();
        doNothing().when(cacheManager).init();

        // Mock getPluginVersionData to return a non-null value (required for start method)
        PluginVersionData mockVersionData = mock(PluginVersionData.class);
        when(pluginService.getPluginVersionData()).thenReturn(mockVersionData);

        // Execute
        pluginModernizerSpy.start();

        // Verify that plugin was not processed further (no repository name extraction)
        verify(pluginService, never()).extractRepoName(plugin);
        verify(pluginService).existsInUpdateCenter(plugin);
    }

    @Test
    void testProcessContinuesForPluginInUpdateCenter() throws Exception {
        // Setup
        Plugin plugin = Plugin.build("existing-plugin");
        plugin.withConfig(config);
        when(config.getPlugins()).thenReturn(Arrays.asList(plugin));
        when(pluginService.existsInUpdateCenter(plugin)).thenReturn(true);
        when(pluginService.extractRepoName(plugin)).thenReturn("jenkinsci/existing-plugin-plugin");
        when(config.isFetchMetadataOnly()).thenReturn(true);

        // Mock recipe
        Recipe mockRecipe = mock(Recipe.class);
        when(mockRecipe.getName()).thenReturn("MockRecipe");
        when(config.getRecipe()).thenReturn(mockRecipe);

        // Create a spy to access the private process method
        PluginModernizer pluginModernizerSpy = spy(pluginModernizer);

        // Mock the start method dependencies
        doNothing().when(pluginModernizerSpy).validate();
        doNothing().when(cacheManager).init();

        // Mock getPluginVersionData to return a non-null value
        PluginVersionData mockVersionData = mock(PluginVersionData.class);
        when(pluginService.getPluginVersionData()).thenReturn(mockVersionData);

        // Execute
        pluginModernizerSpy.start();

        // Verify that plugin processing continued past validation
        verify(pluginService).existsInUpdateCenter(plugin);
        verify(pluginService).extractRepoName(plugin);
    }

    @Test
    void testProcessSkipsLocalPlugin() throws Exception {
        // Setup - local plugins should skip the update center check
        Plugin localPlugin = Plugin.build("local-plugin");
        localPlugin.withConfig(config);
        localPlugin.withLocal(true);
        when(config.getPlugins()).thenReturn(Arrays.asList(localPlugin));
        when(pluginService.extractRepoName(localPlugin)).thenReturn("local/repo");
        when(config.isFetchMetadataOnly()).thenReturn(true);

        // Mock recipe
        Recipe mockRecipe = mock(Recipe.class);
        when(mockRecipe.getName()).thenReturn("MockRecipe");
        when(config.getRecipe()).thenReturn(mockRecipe);

        // Create a spy
        PluginModernizer pluginModernizerSpy = spy(pluginModernizer);

        // Mock dependencies
        doNothing().when(pluginModernizerSpy).validate();
        doNothing().when(cacheManager).init();

        // Mock getPluginVersionData to return a non-null value
        PluginVersionData mockVersionData = mock(PluginVersionData.class);
        when(pluginService.getPluginVersionData()).thenReturn(mockVersionData);

        // Execute
        pluginModernizerSpy.start();

        // Verify that existsInUpdateCenter was never called for local plugins
        verify(pluginService, never()).existsInUpdateCenter(localPlugin);
        verify(pluginService).extractRepoName(localPlugin);
    }

    @Test
    void testCollectModernizationMetadata_WithNullMetadata_ShouldLogWarningAndReturn() {
        // Setup
        Plugin plugin = mock(Plugin.class);
        when(plugin.getName()).thenReturn("test-plugin");
        when(plugin.getMetadata()).thenReturn(null);

        // Execute
        try {
            java.lang.reflect.Method method =
                    PluginModernizer.class.getDeclaredMethod("collectModernizationMetadata", Plugin.class);
            method.setAccessible(true);
            method.invoke(pluginModernizer, plugin);

            // Verify that the method returns early without NPE
            verify(plugin, atLeast(1)).getMetadata();
            verify(plugin, never()).setModernizationMetadata(any());
        } catch (Exception e) {
            fail("Should not throw exception when plugin metadata is null: " + e.getMessage());
        }
    }

    @Test
    void testValidateModernizationMetadata_WithNullMetadata_ShouldReturnEarly() {
        // Setup
        Plugin plugin = mock(Plugin.class);
        when(plugin.getName()).thenReturn("test-plugin");
        when(plugin.isLocal()).thenReturn(false);
        when(plugin.getModernizationMetadata()).thenReturn(null);

        // Execute
        pluginModernizer.validateModernizationMetadata(plugin);

        // Verify that it returns early without calling validate()
        verify(plugin).isLocal();
        verify(plugin, atLeast(1)).getModernizationMetadata();
        // No exception should be thrown
    }

    @Test
    void testMetadataOperationsSkippedWhenModernizationMetadataIsNull() throws Exception {
        // Setup
        Plugin plugin = mock(Plugin.class);
        when(plugin.getName()).thenReturn("test-plugin");
        when(plugin.getModernizationMetadata()).thenReturn(null);
        when(config.isSkipMetadata()).thenReturn(false);
        when(plugin.isLocal()).thenReturn(true);

        // Execute - Invoke the private process method using reflection
        java.lang.reflect.Method method = PluginModernizer.class.getDeclaredMethod("process", Plugin.class);
        method.setAccessible(true);

        try {
            method.invoke(pluginModernizer, plugin);
        } catch (Exception e) {
            if (e.getCause() instanceof NullPointerException) {
                fail("Null check should have prevented NPE when modernizationMetadata is null");
            }
        }

        // Verify that metadata operations were NOT called due to null check
        verify(plugin, never()).fetchMetadata(any());
        verify(plugin, never()).forkMetadata(any());
        verify(plugin, never()).syncMetadata(any());
        verify(plugin, never()).checkoutMetadataBranch(any());
        verify(plugin, never()).copyMetadataToLocalMetadataRepo(any());
        verify(plugin, never()).commitMetadata(any());
        verify(plugin, never()).pushMetadata(any());
        verify(plugin, never()).openMetadataPullRequest(any());
    }

    @Test
    void testProcessReturnsEarlyWhenPluginHasErrorsAfterFetch() throws Exception {
        Plugin plugin = mock(Plugin.class);
        when(plugin.getName()).thenReturn("test-plugin");
        when(plugin.isLocal()).thenReturn(true);
        when(plugin.hasErrors()).thenReturn(true);
        when(config.isSkipMetadata()).thenReturn(true);

        java.lang.reflect.Method method = PluginModernizer.class.getDeclaredMethod("process", Plugin.class);
        method.setAccessible(true);

        ch.qos.logback.classic.Logger logger =
                (ch.qos.logback.classic.Logger) LoggerFactory.getLogger(PluginModernizer.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            method.invoke(pluginModernizer, plugin);
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }

        verify(plugin).fetch(ghService);
        verify(plugin).adjustForMultiModule();
        verify(plugin, never()).loadMetadata(any());
        verify(plugin, never()).checkoutBranch(any());
        verify(plugin, never()).verify(any());
        verify(plugin, never()).runOpenRewrite(any());
        assertEquals(true, appender.list.stream().anyMatch(event -> event.getFormattedMessage()
                .equals("Plugin test-plugin has errors. Will not process this plugin.")));
    }

    @Test
    void testDryRunWithModifiedFilesDropsCachedMetadata() throws Exception {
        Plugin plugin = processPluginWithCachedMetadata(true, false, Set.of("pom.xml"));

        verify(plugin).copyMetadata(cacheManager);
        verify(cacheManager).remove(Path.of("test-plugin"), CacheManager.PLUGIN_METADATA_CACHE_KEY);
        // The metadata in memory is still used by the rest of the run
        verify(plugin, never()).setMetadata(any());
    }

    @Test
    void testDryRunWithoutChangesKeepsCachedMetadata() throws Exception {
        Plugin plugin = processPluginWithCachedMetadata(true, false, Set.of());

        verify(plugin).copyMetadata(cacheManager);
        verify(cacheManager, never()).remove(any(), any());
    }

    @Test
    void testDryRunOfLocalPluginKeepsCachedMetadata() throws Exception {
        Plugin plugin = processPluginWithCachedMetadata(true, true, Set.of("pom.xml"));

        verify(plugin).copyMetadata(cacheManager);
        verify(cacheManager, never()).remove(any(), any());
    }

    @Test
    void testNormalRunKeepsCachedMetadata() throws Exception {
        Plugin plugin = processPluginWithCachedMetadata(false, false, Set.of("pom.xml"));

        verify(plugin).copyMetadata(cacheManager);
        verify(cacheManager, never()).remove(any(), any());
    }

    private Plugin processPluginWithCachedMetadata(boolean dryRun, boolean local, Set<String> modifiedFiles)
            throws Exception {
        Plugin plugin = mock(Plugin.class);
        PluginMetadata metadata = mock(PluginMetadata.class);
        OptOutPluginsData optOutPluginsData = mock(OptOutPluginsData.class);
        when(plugin.getName()).thenReturn("test-plugin");
        when(plugin.isLocal()).thenReturn(local);
        when(plugin.hasMetadata()).thenReturn(true);
        when(plugin.getMetadata()).thenReturn(metadata);
        when(plugin.getModifiedFiles()).thenReturn(Set.of());
        when(plugin.getMavenPomDirectory()).thenReturn(tempDir);
        when(plugin.getLocalRepository()).thenReturn(tempDir);
        when(metadata.getJdks()).thenReturn(Set.of(JDK.JAVA_21));
        when(metadata.getJenkinsVersion()).thenReturn("2.479.3");
        when(metadata.getProperties()).thenReturn(Map.of());
        when(pluginService.existsInUpdateCenter(plugin)).thenReturn(true);
        when(pluginService.getOptOutPluginsData()).thenReturn(optOutPluginsData);
        when(optOutPluginsData.getOptedOutPlugins()).thenReturn(List.of());
        when(config.isDryRun()).thenReturn(dryRun);
        when(config.isSkipMetadata()).thenReturn(true);
        // The modified files are only known once the changes are collected by the commit step
        doAnswer(invocation -> {
                    when(plugin.getModifiedFiles()).thenReturn(modifiedFiles);
                    return null;
                })
                .when(plugin)
                .commit(ghService);

        java.lang.reflect.Method process = PluginModernizer.class.getDeclaredMethod("process", Plugin.class);
        process.setAccessible(true);
        process.invoke(pluginModernizer, plugin);

        verify(plugin).commit(ghService);
        verify(plugin, never()).addError(any(), any());
        return plugin;
    }

    private Recipe createMockRecipe(String name, String description) {
        Recipe recipe = mock(Recipe.class);
        when(recipe.getName()).thenReturn(name);
        when(recipe.getDescription()).thenReturn(description);
        return recipe;
    }

    @Test
    void dryRunDoesNotNeedTheOptOutList() {
        Plugin plugin = Plugin.build("badge");
        when(config.isDryRun()).thenReturn(true);
        // The list cannot be downloaded, as when the network times out
        when(pluginService.getOptOutPluginsData()).thenThrow(new ModernizerException("Unable to fetch data"));

        assertFalse(pluginModernizer.isOptedOut(plugin));
        verify(pluginService, never()).getOptOutPluginsData();
    }

    @Test
    void realRunChecksTheOptOutList() {
        OptOutPluginsData optOut = mock(OptOutPluginsData.class);
        when(optOut.getOptedOutPlugins()).thenReturn(List.of("badge"));
        when(pluginService.getOptOutPluginsData()).thenReturn(optOut);
        when(config.isDryRun()).thenReturn(false);

        assertTrue(pluginModernizer.isOptedOut(Plugin.build("badge")));
        assertFalse(pluginModernizer.isOptedOut(Plugin.build("timestamper")));
    }

    @Test
    void realRunStillFailsWhenTheOptOutListCannotBeDownloaded() {
        // Without the list a real run could open a pull request on a plugin that opted out, so it must not continue
        when(config.isDryRun()).thenReturn(false);
        when(pluginService.getOptOutPluginsData()).thenThrow(new ModernizerException("Unable to fetch data"));

        assertThrows(ModernizerException.class, () -> pluginModernizer.isOptedOut(Plugin.build("badge")));
    }

    @ParameterizedTest
    @EnumSource(
            value = JDK.class,
            names = {"JAVA_8", "JAVA_21", "JAVA_17", "JAVA_11"})
    @NullSource // All quick builds fail
    void failedMetadataRetryDoesNotCopyOrEnrichStaleMetadata(JDK successfulJdk, @TempDir Path tempDir)
            throws Exception {
        Path cacheDir = tempDir.resolve("cache");
        Path repoDir = tempDir.resolve("demo-plugin");
        Files.createDirectories(repoDir.resolve(".mvn"));
        Files.createDirectories(repoDir.resolve("target"));
        Files.writeString(repoDir.resolve(".mvn/maven.config"), "");
        Files.writeString(repoDir.resolve("pom.xml"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <project>
                  <modelVersion>4.0.0</modelVersion>
                  <groupId>io.jenkins.plugins</groupId>
                  <artifactId>demo-plugin</artifactId>
                  <version>1.0.0-SNAPSHOT</version>
                  <packaging>hpi</packaging>
                </project>
                """);
        // Leave fresh stale metadata in target/ as produced by a previous run without clean
        Files.writeString(repoDir.resolve("target").resolve(CacheManager.PLUGIN_METADATA_CACHE_KEY), """
                {"key":"plugin-metadata.json","path":".","pluginName":"stale-plugin","jenkinsVersion":"2.361.4"}
                """);

        Plugin plugin = Plugin.build("demo-plugin", repoDir);
        Config realConfig = Config.builder()
                .withCachePath(cacheDir)
                .withRecipe(Settings.FETCH_METADATA_RECIPE)
                .withPlugins(List.of(plugin))
                .withDryRun(true)
                .withSkipMetadata(true)
                .build();
        CacheManager realCacheManager = new CacheManager(cacheDir);

        when(ghService.isConnected()).thenReturn(true);
        when(ghService.getGithubOwner()).thenReturn("owner");
        when(pluginService.getPluginVersionData()).thenReturn(new PluginVersionData(realCacheManager));
        when(pluginService.extractRepoName(plugin)).thenReturn("demo-plugin");
        when(pluginService.extractVersion(plugin)).thenReturn("1.0.0");
        when(pluginService.extractScore(plugin)).thenReturn(95.0);

        List<JDK> collectJdks = new ArrayList<>();
        doAnswer(invocation -> {
                    collectJdks.add(plugin.getJDK());
                    plugin.addError("metadata collection failed #" + collectJdks.size());
                    return null;
                })
                .when(mavenInvoker)
                .collectMetadata(eq(plugin), anyBoolean());

        List<JDK> quickBuildJdks = new ArrayList<>();
        doAnswer(invocation -> {
                    quickBuildJdks.add(plugin.getJDK());
                    if (plugin.getJDK() != successfulJdk) {
                        plugin.addError("Quick build failed with " + plugin.getJDK());
                    }
                    return null;
                })
                .when(mavenInvoker)
                .invokeGoal(
                        eq(plugin),
                        eq("verify"),
                        eq("-DskipTests"),
                        eq("-Pquick-build"),
                        eq("-Denforcer.skip=true"),
                        eq("-Dhpi.validate.skip=true"),
                        eq("-Dmaven.antrun.skip=true"),
                        eq("-Dmaven.javadoc.skip=true"));

        PluginModernizer modernizer = Guice.createInjector(
                        Modules.override(new GuiceModule(realConfig)).with(binder -> {
                            binder.bind(CacheManager.class).toInstance(realCacheManager);
                            binder.bind(MavenInvoker.class).toInstance(mavenInvoker);
                            binder.bind(GHService.class).toInstance(ghService);
                            binder.bind(PluginService.class).toInstance(pluginService);
                        }))
                .getInstance(PluginModernizer.class);

        boolean success = modernizer.startWithResult();

        assertFalse(success);
        List<JDK> fallbacks = List.of(JDK.JAVA_8, JDK.JAVA_21, JDK.JAVA_17, JDK.JAVA_11);
        if (successfulJdk == null) {
            assertEquals(fallbacks, quickBuildJdks);
            assertEquals(List.of(JDK.JAVA_25), collectJdks);
            assertEquals(
                    "Quick build failed with JAVA_11",
                    plugin.getErrors().getFirst().getMessage());
        } else {
            assertEquals(fallbacks.subList(0, fallbacks.indexOf(successfulJdk) + 1), quickBuildJdks);
            assertEquals(List.of(JDK.JAVA_25, JDK.JAVA_25), collectJdks);
            var order = inOrder(mavenInvoker);
            order.verify(mavenInvoker).collectMetadata(plugin, false);
            order.verify(mavenInvoker).collectMetadata(plugin, successfulJdk != JDK.JAVA_8);
            assertEquals(
                    "metadata collection failed #2",
                    plugin.getErrors().getFirst().getMessage());
        }
        assertFalse(Files.exists(cacheDir.resolve("demo-plugin").resolve(CacheManager.PLUGIN_METADATA_CACHE_KEY)));
        assertNull(realCacheManager.get(
                Path.of("demo-plugin"), CacheManager.PLUGIN_METADATA_CACHE_KEY, PluginMetadata.class));
        assertNull(plugin.getMetadata());
        verify(pluginService, never()).isForAdoption(plugin);
        verify(pluginService, never()).hasMaxScore(plugin);
        verify(pluginService, never()).hasLowScore(plugin);
        verify(pluginService, never()).hasNoKnownInstallations(plugin);
        assertTrue(plugin.hasErrors());
        assertEquals(1, plugin.getErrors().size());
    }
}
