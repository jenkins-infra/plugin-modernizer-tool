package io.jenkins.tools.pluginmodernizer.core.utils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doReturn;

import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import com.google.inject.Guice;
import io.jenkins.tools.pluginmodernizer.core.GuiceModule;
import io.jenkins.tools.pluginmodernizer.core.config.Config;
import io.jenkins.tools.pluginmodernizer.core.impl.CacheManager;
import io.jenkins.tools.pluginmodernizer.core.model.HealthScoreData;
import io.jenkins.tools.pluginmodernizer.core.model.ModernizerException;
import io.jenkins.tools.pluginmodernizer.core.model.Plugin;
import io.jenkins.tools.pluginmodernizer.core.model.PluginInstallationStatsData;
import io.jenkins.tools.pluginmodernizer.core.model.UpdateCenterData;
import java.lang.reflect.Field;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.commons.lang3.tuple.Triple;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.platform.commons.util.ReflectionUtils;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith({MockitoExtension.class})
@Execution(ExecutionMode.CONCURRENT)
class PluginServiceTest {

    @TempDir
    private Path tempDir;

    @Test
    public void shouldExtractRepoName() throws Exception {
        CacheManager cacheManager = Mockito.mock(CacheManager.class);
        Path cacheRoot = Mockito.mock(Path.class);
        Config config = Mockito.mock(Config.class);
        UpdateCenterData updateCenterData =
                setup(config, cacheManager, cacheRoot).getLeft();
        setupUpdateCenterMocks(updateCenterData, cacheManager, cacheRoot);
        PluginService service = getService(config, cacheManager);
        String result = service.extractRepoName(Plugin.build("valid-plugin").withConfig(config));
        assertEquals("valid-url", result);
    }

    @Test
    public void shouldFindMaintainedPluginsIgnoringCase() throws Exception {
        CacheManager cacheManager = Mockito.mock(CacheManager.class);
        Path cacheRoot = Mockito.mock(Path.class);
        Config config = Mockito.mock(Config.class);
        UpdateCenterData updateCenterData =
                setup(config, cacheManager, cacheRoot).getLeft();
        setupUpdateCenterMocks(updateCenterData, cacheManager, cacheRoot);
        PluginService service = getService(config, cacheManager);
        assertEquals(
                List.of("valid-plugin", "valid-plugin-2"),
                service.getMaintainedPlugins("maintainer").stream()
                        .map(Plugin::getName)
                        .toList());
        assertEquals(
                List.of("valid-plugin"),
                service.getMaintainedPlugins("someone").stream()
                        .map(Plugin::getName)
                        .toList());
        assertEquals(List.of(), service.getMaintainedPlugins("nobody"));
    }

    @Test
    public void shouldReadRepositoriesWithPushPermission() {
        JsonArray rows = JsonParser.parseString("""
                [["login-theme-plugin", "Maintainer", "ADMIN"], ["git-plugin", "maintainer", "WRITE"],
                 ["read-plugin", "maintainer", "READ"], ["other-plugin", "someone", "ADMIN"], ["broken"]]
                """).getAsJsonArray();
        assertEquals(
                Set.of("login-theme-plugin", "git-plugin"),
                PluginService.repositoriesWithPermission(rows, "maintainer"));
    }

    @Test
    public void shouldFindPluginsBuiltFromRepositories() throws Exception {
        CacheManager cacheManager = Mockito.mock(CacheManager.class);
        Path cacheRoot = Mockito.mock(Path.class);
        Config config = Mockito.mock(Config.class);
        UpdateCenterData updateCenterData =
                setup(config, cacheManager, cacheRoot).getLeft();
        setupUpdateCenterMocks(updateCenterData, cacheManager, cacheRoot);
        PluginService service = getService(config, cacheManager);
        assertEquals(
                List.of("valid-plugin", "valid-plugin-2"),
                service.getPluginsInRepositories(Set.of("valid-url", "valid-git-repo")).stream()
                        .map(Plugin::getName)
                        .toList());
    }

    @Test
    public void shouldExtractRepositoryNameFromScm() {
        assertEquals("git-plugin", PluginService.repositoryName("https://github.com/jenkinsci/git-plugin"));
        assertEquals("git-plugin", PluginService.repositoryName("git@github.com:jenkinsci/git-plugin.git/"));
        assertNull(PluginService.repositoryName(null));
        assertNull(PluginService.repositoryName(" "));
    }

    @Test
    public void shouldExtractRepoNameForLocalDefaultPluginWithGitHubRepo() throws Exception {
        CacheManager cacheManager = Mockito.mock(CacheManager.class);
        Path cacheRoot = Mockito.mock(Path.class);
        Config config = Mockito.mock(Config.class);
        setup(config, cacheManager, cacheRoot);
        PluginService service = getService(config, cacheManager);

        // language=xml
        String pom = """
                    <project>
                        <properties>
                            <gitHubRepo>jenkinsci/foobar</gitHubRepo>
                        </properties>
                    </project>
                    """;

        Plugin plugin = Plugin.build("valid-plugin").withConfig(config);
        plugin.withLocal(true);
        plugin.withLocalRepository(tempDir);
        Files.writeString(tempDir.resolve("pom.xml"), pom);
        String result = service.extractRepoName(plugin);
        assertEquals("foobar", result);
    }

    @Test
    public void shouldExtractRepoNameForLocalDefaultPluginWithScmRepoRepo() throws Exception {
        CacheManager cacheManager = Mockito.mock(CacheManager.class);
        Path cacheRoot = Mockito.mock(Path.class);
        Config config = Mockito.mock(Config.class);
        setup(config, cacheManager, cacheRoot);
        PluginService service = getService(config, cacheManager);

        // language=xml
        String pom = """
                    <project>
                        <scm>
                           <connection>scm:git:https://github.com/jenkinsci/FOO_Bar-plugin.git</connection>
                        </scm>
                    </project>
                    """;

        Plugin plugin = Plugin.build("valid-plugin").withConfig(config);
        plugin.withLocal(true);
        plugin.withLocalRepository(tempDir);
        Files.writeString(tempDir.resolve("pom.xml"), pom);
        String result = service.extractRepoName(plugin);
        assertEquals("FOO_Bar-plugin", result);
    }

    @Test
    public void shouldExtractRepoNameForLocalDefaultPluginFallbackFolder() throws Exception {
        CacheManager cacheManager = Mockito.mock(CacheManager.class);
        Path cacheRoot = Mockito.mock(Path.class);
        Config config = Mockito.mock(Config.class);
        setup(config, cacheManager, cacheRoot);
        PluginService service = getService(config, cacheManager);

        // language=xml
        String pom = """
                    <project>
                        <properties/>
                    </project>
                    """;

        Plugin plugin = Plugin.build("valid-plugin").withConfig(config);
        plugin.withLocal(true);
        plugin.withLocalRepository(tempDir);
        Files.writeString(tempDir.resolve("pom.xml"), pom);
        String result = service.extractRepoName(plugin);
        assertEquals(tempDir.getFileName().toString(), result);
    }

    @Test
    public void shouldExtractRepoNameForLocalDefaultPluginFallbackFolderParent() throws Exception {
        CacheManager cacheManager = Mockito.mock(CacheManager.class);
        Path cacheRoot = Mockito.mock(Path.class);
        Config config = Mockito.mock(Config.class);
        setup(config, cacheManager, cacheRoot);
        PluginService service = getService(config, cacheManager);
        Plugin plugin = Plugin.build("valid-plugin").withConfig(config);
        plugin.withLocal(true);
        plugin.withLocalRepository(Path.of(".").toAbsolutePath());
        String result = service.extractRepoName(plugin);
        assertEquals("plugin-modernizer-core", result);
    }

    @Test
    public void shouldExtractRepoNameWithGitSuffix() throws Exception {
        CacheManager cacheManager = Mockito.mock(CacheManager.class);
        Path cacheRoot = Mockito.mock(Path.class);
        Config config = Mockito.mock(Config.class);
        UpdateCenterData updateCenterData =
                setup(config, cacheManager, cacheRoot).getLeft();
        setupUpdateCenterMocks(updateCenterData, cacheManager, cacheRoot);
        PluginService service = getService(config, cacheManager);
        String result = service.extractRepoName(Plugin.build("valid-plugin-2").withConfig(config));
        assertEquals("valid-git-repo", result);
    }

    @Test
    @ExtendWith(WireMockExtension.class)
    public void shouldExtractRepoNameForRemoteScmUrlsWithTrailingSlashesAndGitSubstrings(
            WireMockRuntimeInfo wmRuntimeInfo) throws Exception {
        WireMock wireMock = wmRuntimeInfo.getWireMock();
        String updateCenterJson = """
                {
                  "plugins": {
                    "trailing-slash-plugin": {
                      "name": "trailing-slash-plugin",
                      "version": "1.0",
                      "scm": "https://github.com/jenkinsci/git-plugin/"
                    },
                    "git-trailing-slash-plugin": {
                      "name": "git-trailing-slash-plugin",
                      "version": "1.0",
                      "scm": "https://github.com/jenkinsci/git-plugin.git/"
                    },
                    "foo-agit": {
                      "name": "foo-agit",
                      "version": "1.0",
                      "scm": "https://github.com/jenkinsci/foo-agit"
                    },
                    "jgit": {
                      "name": "jgit",
                      "version": "1.0",
                      "scm": "https://github.com/jenkinsci/jgit"
                    }
                  },
                  "deprecations": {}
                }
                """;
        wireMock.register(WireMock.get(WireMock.urlEqualTo("/update-center.json"))
                .willReturn(WireMock.okJson(updateCenterJson)));

        Config config = Config.builder()
                .withCachePath(tempDir)
                .withJenkinsUpdateCenter(
                        new URL(wmRuntimeInfo.getHttpBaseUrl() + "/update-center.json"))
                .build();
        PluginService service =
                Guice.createInjector(new GuiceModule(config)).getInstance(PluginService.class);

        assertEquals(
                "git-plugin",
                service.extractRepoName(Plugin.build("trailing-slash-plugin").withConfig(config)));
        assertEquals(
                "git-plugin",
                service.extractRepoName(
                        Plugin.build("git-trailing-slash-plugin").withConfig(config)));
        assertEquals(
                "foo-agit", service.extractRepoName(Plugin.build("foo-agit").withConfig(config)));
        assertEquals("jgit", service.extractRepoName(Plugin.build("jgit").withConfig(config)));
        wireMock.verifyThat(
                1, WireMock.getRequestedFor(WireMock.urlEqualTo("/update-center.json")));
    }

    @Test
    public void shouldExtractRepoNameForLocalScmConnectionsWithTrailingSlashesAndGitSubstrings()
            throws Exception {
        Config config = Config.builder().withCachePath(tempDir).build();
        PluginService service =
                Guice.createInjector(new GuiceModule(config)).getInstance(PluginService.class);

        Map<String, String> cases = Map.of(
                "scm:git:https://github.com/jenkinsci/git-plugin.git/", "git-plugin",
                "scm:git:https://github.com/jenkinsci/foo-agit", "foo-agit",
                "scm:git:https://github.com/jenkinsci/jgit", "jgit",
                "scm:git:https://github.com/jenkinsci/.git", tempDir.getFileName().toString());

        for (Map.Entry<String, String> entry : cases.entrySet()) {
            // language=xml
            String pom = """
                    <project>
                        <scm>
                           <connection>%s</connection>
                        </scm>
                    </project>
                    """.formatted(entry.getKey());
            Plugin plugin = Plugin.build("valid-plugin")
                    .withConfig(config)
                    .withLocal(true)
                    .withLocalRepository(tempDir);
            Files.writeString(tempDir.resolve("pom.xml"), pom);
            assertEquals(entry.getValue(), service.extractRepoName(plugin), entry.getKey());
        }
    }

    @Test
    @ExtendWith(WireMockExtension.class)
    public void shouldFailForInvalidRemoteScmUrls(WireMockRuntimeInfo wmRuntimeInfo)
            throws Exception {
        WireMock wireMock = wmRuntimeInfo.getWireMock();
        String updateCenterJson = """
                {
                  "plugins": {
                    "root-slash": {
                      "name": "root-slash",
                      "version": "1.0",
                      "scm": "/"
                    },
                    "dot-git-only": {
                      "name": "dot-git-only",
                      "version": "1.0",
                      "scm": "https://github.com/jenkinsci/.git"
                    }
                  },
                  "deprecations": {}
                }
                """;
        wireMock.register(WireMock.get(WireMock.urlEqualTo("/update-center.json"))
                .willReturn(WireMock.okJson(updateCenterJson)));

        Config config = Config.builder()
                .withCachePath(tempDir)
                .withJenkinsUpdateCenter(
                        new URL(wmRuntimeInfo.getHttpBaseUrl() + "/update-center.json"))
                .build();
        PluginService service =
                Guice.createInjector(new GuiceModule(config)).getInstance(PluginService.class);

        for (String pluginName : List.of("root-slash", "dot-git-only")) {
            Exception exception = assertThrows(ModernizerException.class, () -> {
                service.extractRepoName(Plugin.build(pluginName).withConfig(config));
            });
            assertEquals("Invalid SCM URL format", exception.getMessage());
        }
    }

    @Test
    @ExtendWith(WireMockExtension.class)
    public void shouldDownloadPluginVersionDataUpdateCenterData(WireMockRuntimeInfo wmRuntimeInfo) throws Exception {

        WireMock wireMock = wmRuntimeInfo.getWireMock();
        int portNumber = wmRuntimeInfo.getHttpPort();

        CacheManager cacheManager = Mockito.mock(CacheManager.class);
        Path cacheRoot = Mockito.mock(Path.class);
        Config config = Mockito.mock(Config.class);
        UpdateCenterData updateCenterData =
                setup(config, cacheManager, cacheRoot).getLeft();

        wireMock.register(WireMock.get(WireMock.urlEqualTo("/update-center.json"))
                .willReturn(WireMock.okJson(JsonUtils.toJson(updateCenterData))));

        // No found from cache
        doReturn(new URL("http://localhost:%d/update-center.json".formatted(portNumber)))
                .when(config)
                .getJenkinsUpdateCenter();

        // Get result
        PluginService service = getService(config, cacheManager);
        UpdateCenterData result = service.downloadUpdateCenterData();
        assertEquals(result.getPlugins().size(), updateCenterData.getPlugins().size());
    }

    @Test
    public void shouldThrowExceptionIfNotFound() throws Exception {

        CacheManager cacheManager = Mockito.mock(CacheManager.class);
        Path cacheRoot = Mockito.mock(Path.class);
        Config config = Mockito.mock(Config.class);
        UpdateCenterData updateCenterData =
                setup(config, cacheManager, cacheRoot).getLeft();

        setupUpdateCenterMocks(updateCenterData, cacheManager, cacheRoot);

        PluginService service = getService(config, cacheManager);
        Exception exception = assertThrows(ModernizerException.class, () -> {
            service.extractRepoName(Plugin.build("not-present").withConfig(config));
        });
        assertEquals("Plugin not found in update center", exception.getMessage());
    }

    @Test
    public void shouldFailIfSCMFormatIsInvalid() throws Exception {

        CacheManager cacheManager = Mockito.mock(CacheManager.class);
        Path cacheRoot = Mockito.mock(Path.class);
        Config config = Mockito.mock(Config.class);
        UpdateCenterData updateCenterData =
                setup(config, cacheManager, cacheRoot).getLeft();

        setupUpdateCenterMocks(updateCenterData, cacheManager, cacheRoot);

        PluginService service = getService(config, cacheManager);
        Exception exception = assertThrows(ModernizerException.class, () -> {
            service.extractRepoName(Plugin.build("invalid-plugin").withConfig(config));
        });
        assertEquals("Invalid SCM URL format", exception.getMessage());
    }

    @Test
    public void shouldFailIfSCMIsMissing() throws Exception {

        CacheManager cacheManager = Mockito.mock(CacheManager.class);
        Path cacheRoot = Mockito.mock(Path.class);
        Config config = Mockito.mock(Config.class);
        UpdateCenterData updateCenterData =
                setup(config, cacheManager, cacheRoot).getLeft();

        setupUpdateCenterMocks(updateCenterData, cacheManager, cacheRoot);

        PluginService service = getService(config, cacheManager);
        Exception exception = assertThrows(ModernizerException.class, () -> {
            service.extractRepoName(Plugin.build("no-scm-plugin").withConfig(config));
        });
        assertEquals("Plugin has no SCM URL in the update center", exception.getMessage());
    }

    @Test
    @ExtendWith(WireMockExtension.class)
    public void shouldDownloadPluginVersionDataPluginHealthScore(WireMockRuntimeInfo wmRuntimeInfo) throws Exception {

        WireMock wireMock = wmRuntimeInfo.getWireMock();
        int portNumber = wmRuntimeInfo.getHttpPort();

        CacheManager cacheManager = Mockito.mock(CacheManager.class);
        Path cacheRoot = Mockito.mock(Path.class);
        Config config = Mockito.mock(Config.class);
        HealthScoreData healthScoreData = setup(config, cacheManager, cacheRoot).getMiddle();

        wireMock.register(WireMock.get(WireMock.urlEqualTo("/api/scores"))
                .willReturn(WireMock.okJson(JsonUtils.toJson(healthScoreData))));

        // No found from cache
        doReturn(new URL("http://localhost:%d/api/scores".formatted(portNumber)))
                .when(config)
                .getPluginHealthScore();

        // Get result
        PluginService service = getService(config, cacheManager);
        HealthScoreData result = service.downloadHealthScoreData();
        assertEquals(result.getPlugins().size(), healthScoreData.getPlugins().size());
    }

    @Test
    @ExtendWith(WireMockExtension.class)
    public void shouldDownloadPluginInstallationsData(WireMockRuntimeInfo wmRuntimeInfo) throws Exception {

        WireMock wireMock = wmRuntimeInfo.getWireMock();
        int portNumber = wmRuntimeInfo.getHttpPort();

        CacheManager cacheManager = Mockito.mock(CacheManager.class);
        Path cacheRoot = Mockito.mock(Path.class);
        Config config = Mockito.mock(Config.class);
        Triple<UpdateCenterData, HealthScoreData, PluginInstallationStatsData> apis =
                setup(config, cacheManager, cacheRoot);
        PluginInstallationStatsData pluginInstallationStatsData = apis.getRight();

        wireMock.register(
                WireMock.get(WireMock.urlEqualTo("/api/scores")).willReturn(WireMock.okJson(JsonUtils.toJson("{}"))));
        wireMock.register(WireMock.get(WireMock.urlEqualTo("/jenkins-stats/svg/202406-plugins.csv"))
                .willReturn(WireMock.ok("\"valid-plugin\",\"1\"\n" + "\"valid-plugin2\",\"1\"")));

        URL url = new URL("http://localhost:%d/jenkins-stats/svg/202406-plugins.csv".formatted(portNumber));

        // No found from cache
        doReturn(url).when(config).getPluginStatsInstallations();

        // Get result
        PluginService service = getService(config, cacheManager);
        PluginInstallationStatsData result = service.downloadInstallationStatsData();
        assertEquals(
                result.getPlugins().size(),
                pluginInstallationStatsData.getPlugins().size());
    }

    @Test
    @ExtendWith(WireMockExtension.class)
    public void shouldRefreshInstallationStatsWhenUrlChanges(WireMockRuntimeInfo wmRuntimeInfo) throws Exception {
        WireMock wireMock = wmRuntimeInfo.getWireMock();
        wireMock.register(WireMock.get(WireMock.urlEqualTo("/old-plugins.csv"))
                .willReturn(WireMock.ok("first-plugin,100\nsecond-plugin,50")));
        wireMock.register(WireMock.get(WireMock.urlEqualTo("/new-plugins.csv"))
                .willReturn(WireMock.ok("first-plugin,50\nsecond-plugin,100")));

        CacheManager cacheManager = new CacheManager(tempDir);
        Config config = Mockito.mock(Config.class);
        doReturn(tempDir).when(config).getCachePath();
        URL oldUrl = new URL(wmRuntimeInfo.getHttpBaseUrl() + "/old-plugins.csv");
        URL newUrl = new URL(wmRuntimeInfo.getHttpBaseUrl() + "/new-plugins.csv");
        doReturn(oldUrl).when(config).getPluginStatsInstallations();
        PluginService service = getService(config, cacheManager);

        assertEquals("first-plugin", service.getTopPlugins(1).getFirst().getName());
        assertEquals(100, service.extractInstallationStats(Plugin.build("first-plugin")));
        wireMock.verifyThat(1, WireMock.getRequestedFor(WireMock.urlEqualTo("/old-plugins.csv")));

        doReturn(newUrl).when(config).getPluginStatsInstallations();

        assertEquals("second-plugin", service.getTopPlugins(1).getFirst().getName());
        assertEquals(50, service.extractInstallationStats(Plugin.build("first-plugin")));
        wireMock.verifyThat(1, WireMock.getRequestedFor(WireMock.urlEqualTo("/new-plugins.csv")));

        doReturn(oldUrl).when(config).getPluginStatsInstallations();

        assertEquals("first-plugin", service.getTopPlugins(1).getFirst().getName());
        wireMock.verifyThat(2, WireMock.getRequestedFor(WireMock.urlEqualTo("/old-plugins.csv")));
    }

    @Test
    @ExtendWith(WireMockExtension.class)
    public void shouldRefreshInstallationStatsWithoutSourceUrl(WireMockRuntimeInfo wmRuntimeInfo) throws Exception {
        WireMock wireMock = wmRuntimeInfo.getWireMock();
        wireMock.register(
                WireMock.get(WireMock.urlEqualTo("/plugins.csv")).willReturn(WireMock.ok("valid-plugin,200")));

        CacheManager cacheManager = new CacheManager(tempDir);
        PluginInstallationStatsData cached = new PluginInstallationStatsData(cacheManager);
        cached.setPlugins(Map.of("valid-plugin", 100));
        cacheManager.put(cached);

        Config config = Mockito.mock(Config.class);
        doReturn(tempDir).when(config).getCachePath();
        doReturn(new URL(wmRuntimeInfo.getHttpBaseUrl() + "/plugins.csv"))
                .when(config)
                .getPluginStatsInstallations();
        PluginService service = getService(config, cacheManager);

        assertEquals(200, service.extractInstallationStats(Plugin.build("valid-plugin")));
        assertEquals(200, service.extractInstallationStats(Plugin.build("valid-plugin")));
        wireMock.verifyThat(1, WireMock.getRequestedFor(WireMock.urlEqualTo("/plugins.csv")));
    }

    /**
     * Get the update center service to test
     * @param cacheManager Cache manager
     * @return Update center service
     * @throws Exception If an error occurs
     */
    private PluginService getService(Config config, CacheManager cacheManager) throws Exception {
        PluginService service = Guice.createInjector(new GuiceModule(config)).getInstance(PluginService.class);
        Field field = ReflectionUtils.findFields(
                        PluginService.class,
                        f -> f.getName().equals("cacheManager"),
                        ReflectionUtils.HierarchyTraversalMode.TOP_DOWN)
                .get(0);
        field.setAccessible(true);
        field.set(service, cacheManager);
        return service;
    }

    private void setupUpdateCenterMocks(UpdateCenterData updateCenterData, CacheManager cacheManager, Path cacheRoot) {
        doReturn(updateCenterData)
                .when(cacheManager)
                .get(cacheRoot, CacheManager.UPDATE_CENTER_CACHE_KEY, UpdateCenterData.class);
        doReturn(cacheRoot).when(cacheManager).root();
    }

    private void setupHealthScoreMocks(HealthScoreData healthScoreData, CacheManager cacheManager, Path cacheRoot) {
        doReturn(healthScoreData)
                .when(cacheManager)
                .get(cacheRoot, CacheManager.HEALTH_SCORE_KEY, HealthScoreData.class);
        doReturn(cacheRoot).when(cacheManager).root();
    }

    private Triple<UpdateCenterData, HealthScoreData, PluginInstallationStatsData> setup(
            Config config, CacheManager cacheManager, Path cacheRoot) throws Exception {

        UpdateCenterData updateCenterData = new UpdateCenterData(cacheManager);
        HealthScoreData healthScoreData = new HealthScoreData(cacheManager);
        PluginInstallationStatsData pluginInstallationStatsData = new PluginInstallationStatsData(cacheManager);

        Map<String, UpdateCenterData.UpdateCenterPlugin> updateCenterPlugins = new HashMap<>();
        updateCenterPlugins.put(
                "valid-plugin",
                new UpdateCenterData.UpdateCenterPlugin(
                        "valid-plugin",
                        "1.0",
                        "https://github.com/jenkinsci/valid-url",
                        "main",
                        "gav",
                        null,
                        List.of(
                                new UpdateCenterData.Developer("someone", "Someone"),
                                new UpdateCenterData.Developer("Maintainer", "The Maintainer"))));
        updateCenterPlugins.put(
                "valid-plugin-2",
                new UpdateCenterData.UpdateCenterPlugin(
                        "valid-plugin",
                        "1.0",
                        "git@github.com/jenkinsci/valid-git-repo.git",
                        "main",
                        "gav",
                        null,
                        List.of(new UpdateCenterData.Developer("maintainer", "The Maintainer"))));
        updateCenterPlugins.put(
                "invalid-plugin",
                new UpdateCenterData.UpdateCenterPlugin(
                        "invalid-plugin", "1.0", "invalid-scm-url", "main", "gav", null, null));
        updateCenterPlugins.put(
                "invalid-plugin-2",
                new UpdateCenterData.UpdateCenterPlugin("invalid-plugin-2", "1.0", "/", "main", "gav", null, null));
        updateCenterPlugins.put(
                "no-scm-plugin",
                new UpdateCenterData.UpdateCenterPlugin("no-scm-plugin", "1.0", null, "main", "gav", null, null));

        // Add health plugin
        Map<String, HealthScoreData.HealthScorePlugin> healthPlugins = new HashMap<>();
        healthPlugins.put("valid-plugin", new HealthScoreData.HealthScorePlugin(100d));
        healthPlugins.put("valid-plugin2", new HealthScoreData.HealthScorePlugin(50d));

        // Add installations
        Map<String, Integer> installations = new HashMap<>();
        installations.put("valid-plugin", 1000);
        installations.put("valid-plugin2", 500);

        // Set plugins
        Field updateCenterPluginField = ReflectionUtils.findFields(
                        UpdateCenterData.class,
                        f -> f.getName().equals("plugins"),
                        ReflectionUtils.HierarchyTraversalMode.TOP_DOWN)
                .get(0);
        updateCenterPluginField.setAccessible(true);
        updateCenterPluginField.set(updateCenterData, updateCenterPlugins);

        doReturn(cacheRoot).when(config).getCachePath();

        Field healthScorePluginField = ReflectionUtils.findFields(
                        HealthScoreData.class,
                        f -> f.getName().equals("plugins"),
                        ReflectionUtils.HierarchyTraversalMode.TOP_DOWN)
                .get(0);
        healthScorePluginField.setAccessible(true);
        healthScorePluginField.set(healthScoreData, healthPlugins);

        Field pluginInstallationDataField = ReflectionUtils.findFields(
                        PluginInstallationStatsData.class,
                        f -> f.getName().equals("plugins"),
                        ReflectionUtils.HierarchyTraversalMode.TOP_DOWN)
                .get(0);
        pluginInstallationDataField.setAccessible(true);
        pluginInstallationDataField.set(pluginInstallationStatsData, installations);

        return Triple.of(updateCenterData, healthScoreData, pluginInstallationStatsData);
    }

    @Test
    public void shouldReturnTrueWhenPluginExistsInUpdateCenter() throws Exception {
        CacheManager cacheManager = Mockito.mock(CacheManager.class);
        Path cacheRoot = Mockito.mock(Path.class);
        Config config = Mockito.mock(Config.class);
        UpdateCenterData updateCenterData =
                setup(config, cacheManager, cacheRoot).getLeft();
        setupUpdateCenterMocks(updateCenterData, cacheManager, cacheRoot);

        PluginService pluginService = getService(config, cacheManager);

        Plugin existingPlugin = Plugin.build("valid-plugin");
        boolean exists = pluginService.existsInUpdateCenter(existingPlugin);

        assertEquals(true, exists, "Plugin 'valid-plugin' should exist in update center");
    }

    @Test
    public void shouldReturnFalseWhenPluginDoesNotExistInUpdateCenter() throws Exception {
        CacheManager cacheManager = Mockito.mock(CacheManager.class);
        Path cacheRoot = Mockito.mock(Path.class);
        Config config = Mockito.mock(Config.class);
        UpdateCenterData updateCenterData =
                setup(config, cacheManager, cacheRoot).getLeft();
        setupUpdateCenterMocks(updateCenterData, cacheManager, cacheRoot);

        PluginService pluginService = getService(config, cacheManager);

        Plugin nonExistentPlugin = Plugin.build("non-existent-plugin");
        boolean exists = pluginService.existsInUpdateCenter(nonExistentPlugin);

        assertEquals(false, exists, "Plugin 'non-existent-plugin' should not exist in update center");
    }

    @Test
    public void shouldGetTopPlugins() throws Exception {
        CacheManager cacheManager = Mockito.mock(CacheManager.class);
        Path cacheRoot = Mockito.mock(Path.class);
        Config config = Mockito.mock(Config.class);
        PluginInstallationStatsData statsData =
                setup(config, cacheManager, cacheRoot).getRight();
        URL url = new URL("http://localhost/plugins.csv");
        doReturn(url).when(config).getPluginStatsInstallations();
        statsData.setSourceUrl(url.toExternalForm());

        doReturn(statsData)
                .when(cacheManager)
                .get(cacheRoot, CacheManager.INSTALLATION_STATS_KEY, PluginInstallationStatsData.class);
        doReturn(cacheRoot).when(cacheManager).root();

        PluginService service = getService(config, cacheManager);

        // Top 1 must be the plugin with the highest install count (valid-plugin: 1000)
        var top1 = service.getTopPlugins(1);
        assertEquals(1, top1.size());
        assertEquals("valid-plugin", top1.get(0).getName());

        // Top 2 must be ordered descending: valid-plugin (1000) then valid-plugin2 (500)
        var top2 = service.getTopPlugins(2);
        assertEquals(2, top2.size());
        assertEquals("valid-plugin", top2.get(0).getName());
        assertEquals("valid-plugin2", top2.get(1).getName());

        // Requesting more than available returns all known plugins
        var topAll = service.getTopPlugins(100);
        assertEquals(2, topAll.size());
    }

    @Test
    public void shouldThrowWhenTopPluginsCountIsZeroOrNegative() throws Exception {
        CacheManager cacheManager = Mockito.mock(CacheManager.class);
        Path cacheRoot = Mockito.mock(Path.class);
        Config config = Mockito.mock(Config.class);
        setup(config, cacheManager, cacheRoot);

        PluginService service = getService(config, cacheManager);

        assertThrows(IllegalArgumentException.class, () -> service.getTopPlugins(0));
        assertThrows(IllegalArgumentException.class, () -> service.getTopPlugins(-1));
    }
}
