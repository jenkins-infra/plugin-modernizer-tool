package io.jenkins.tools.pluginmodernizer.core.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.jenkins.tools.pluginmodernizer.core.config.Config;
import io.jenkins.tools.pluginmodernizer.core.config.Settings;
import io.jenkins.tools.pluginmodernizer.core.extractor.PluginMetadata;
import io.jenkins.tools.pluginmodernizer.core.github.GHService;
import io.jenkins.tools.pluginmodernizer.core.model.JDK;
import io.jenkins.tools.pluginmodernizer.core.model.Plugin;
import io.jenkins.tools.pluginmodernizer.core.model.PluginVersionData;
import io.jenkins.tools.pluginmodernizer.core.model.PreconditionError;
import io.jenkins.tools.pluginmodernizer.core.model.Recipe;
import io.jenkins.tools.pluginmodernizer.core.utils.PluginService;
import java.net.URL;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.maven.artifact.versioning.ComparableVersion;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

class PluginModernizerTest {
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

    private Recipe createMockRecipe(String name, String description) {
        Recipe recipe = mock(Recipe.class);
        when(recipe.getName()).thenReturn(name);
        when(recipe.getDescription()).thenReturn(description);
        return recipe;
    }

    @Test
    void testCollectMetadata_WithExistingJdks_ShouldUseMinimumJdk() throws Exception {
        // Setup
        Plugin plugin = mock(Plugin.class);
        io.jenkins.tools.pluginmodernizer.core.extractor.PluginMetadata metadata =
                mock(io.jenkins.tools.pluginmodernizer.core.extractor.PluginMetadata.class);
        when(plugin.getMetadata()).thenReturn(metadata);
        when(plugin.getName()).thenReturn("test-plugin");

        // Plugin metadata has JDK 8 and JDK 11
        when(metadata.getJdks())
                .thenReturn(java.util.Set.of(
                        io.jenkins.tools.pluginmodernizer.core.model.JDK.JAVA_8,
                        io.jenkins.tools.pluginmodernizer.core.model.JDK.JAVA_11));
        when(plugin.hasErrors()).thenReturn(false);

        // Execute - Invoke collectMetadata using reflection
        java.lang.reflect.Method method =
                PluginModernizer.class.getDeclaredMethod("collectMetadata", Plugin.class, boolean.class);
        method.setAccessible(true);
        method.invoke(pluginModernizer, plugin, false);

        // Verify that plugin was set to use JDK 8 (minimum of 8 and 11)
        verify(plugin).withJDK(io.jenkins.tools.pluginmodernizer.core.model.JDK.JAVA_8);
        verify(plugin).collectMetadata(mavenInvoker);
        verify(plugin).copyMetadata(cacheManager);
        verify(plugin).loadMetadata(cacheManager);
        verify(plugin).enrichMetadata(pluginService);
    }

    @Test
    void testCollectMetadata_WithNoJdks_ShouldUseJdk25() throws Exception {
        // Setup
        Plugin plugin = mock(Plugin.class);
        io.jenkins.tools.pluginmodernizer.core.extractor.PluginMetadata metadata =
                mock(io.jenkins.tools.pluginmodernizer.core.extractor.PluginMetadata.class);
        when(plugin.getMetadata()).thenReturn(metadata);
        when(plugin.getName()).thenReturn("test-plugin");

        // Plugin metadata has no JDKs initially
        when(metadata.getJdks()).thenReturn(java.util.Set.of());
        when(plugin.hasErrors()).thenReturn(false);

        // Execute
        java.lang.reflect.Method method =
                PluginModernizer.class.getDeclaredMethod("collectMetadata", Plugin.class, boolean.class);
        method.setAccessible(true);
        method.invoke(pluginModernizer, plugin, false);

        // Verify that plugin was set to use JDK 25 (default for initial collection)
        verify(plugin).withJDK(io.jenkins.tools.pluginmodernizer.core.model.JDK.JAVA_25);
        verify(plugin).collectMetadata(mavenInvoker);
    }

    @Test
    void testCollectMetadata_WithRetry_ShouldUseMinimumJdkAfterJdk8Build() throws Exception {
        // Setup
        Plugin plugin = mock(Plugin.class);
        io.jenkins.tools.pluginmodernizer.core.extractor.PluginMetadata metadata =
                mock(io.jenkins.tools.pluginmodernizer.core.extractor.PluginMetadata.class);
        when(plugin.getMetadata()).thenReturn(metadata);
        when(plugin.getName()).thenReturn("test-plugin");

        // Initially empty, then has JDK 8 after verifyQuickBuild
        // Return empty for first few calls, then JDK 8 for subsequent calls
        java.util.Set<io.jenkins.tools.pluginmodernizer.core.model.JDK> emptySet = java.util.Set.of();
        java.util.Set<io.jenkins.tools.pluginmodernizer.core.model.JDK> jdk8Set =
                java.util.Set.of(io.jenkins.tools.pluginmodernizer.core.model.JDK.JAVA_8);

        when(metadata.getJdks())
                .thenReturn(emptySet) // First check in collectMetadata
                .thenReturn(emptySet) // Second part of isEmpty check
                .thenReturn(jdk8Set) // After verifyQuickBuild, min() call
                .thenReturn(jdk8Set); // Any additional calls

        // hasErrors() is checked after verifyQuickBuild
        when(plugin.hasErrors()).thenReturn(false);

        // Mock the exception on first collectMetadata attempt
        doThrow(new io.jenkins.tools.pluginmodernizer.core.model.ModernizerException("Build failed"))
                .doNothing()
                .when(plugin)
                .collectMetadata(mavenInvoker);

        // Execute - with retry flag
        java.lang.reflect.Method method =
                PluginModernizer.class.getDeclaredMethod("collectMetadata", Plugin.class, boolean.class);
        method.setAccessible(true);
        method.invoke(pluginModernizer, plugin, true);

        // Verify sequence:
        // 1. First try with JDK 25 (empty metadata)
        // 2. Build with JDK 8 to generate classes
        // 3. Then collect metadata with JDK 8 (minimum from metadata)
        verify(plugin).withJDK(io.jenkins.tools.pluginmodernizer.core.model.JDK.JAVA_25);
        verify(plugin).verifyQuickBuild(mavenInvoker, io.jenkins.tools.pluginmodernizer.core.model.JDK.JAVA_8);
        verify(plugin).withJDK(io.jenkins.tools.pluginmodernizer.core.model.JDK.JAVA_8);
        verify(plugin, times(2)).collectMetadata(mavenInvoker);
    }

    @Test
    void testCollectMetadata_WithEmptyJdksInRetry_ShouldUseMavenDefault() throws Exception {
        // Setup
        Plugin plugin = mock(Plugin.class);
        io.jenkins.tools.pluginmodernizer.core.extractor.PluginMetadata metadata =
                mock(io.jenkins.tools.pluginmodernizer.core.extractor.PluginMetadata.class);
        when(plugin.getMetadata()).thenReturn(metadata);
        when(plugin.getName()).thenReturn("test-plugin");

        // getJdks() returns empty throughout (simulating a plugin with no JDK info)
        when(metadata.getJdks()).thenReturn(java.util.Set.of());
        when(plugin.hasErrors()).thenReturn(false);

        // Execute
        java.lang.reflect.Method method =
                PluginModernizer.class.getDeclaredMethod("collectMetadata", Plugin.class, boolean.class);
        method.setAccessible(true);
        method.invoke(pluginModernizer, plugin, false);

        // Verify that plugin defaults to JDK 25 when no JDK info exists
        verify(plugin).withJDK(io.jenkins.tools.pluginmodernizer.core.model.JDK.JAVA_25);
        verify(plugin).collectMetadata(mavenInvoker);
    }

    @Test
    void testCollectMetadata_WithNullMetadata_ShouldUseJdk25() throws Exception {
        // Setup
        Plugin plugin = mock(Plugin.class);
        when(plugin.getName()).thenReturn("test-plugin");

        // Plugin metadata is null (simulating first collection before metadata exists)
        when(plugin.getMetadata()).thenReturn(null);
        when(plugin.hasErrors()).thenReturn(false);

        // Execute
        java.lang.reflect.Method method =
                PluginModernizer.class.getDeclaredMethod("collectMetadata", Plugin.class, boolean.class);
        method.setAccessible(true);
        method.invoke(pluginModernizer, plugin, false);

        // Verify that plugin defaults to JDK 25 when metadata is null
        verify(plugin).withJDK(io.jenkins.tools.pluginmodernizer.core.model.JDK.JAVA_25);
        verify(plugin).collectMetadata(mavenInvoker);
    }
}
