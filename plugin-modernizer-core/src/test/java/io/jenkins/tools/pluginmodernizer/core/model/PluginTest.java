package io.jenkins.tools.pluginmodernizer.core.model;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import io.jenkins.tools.pluginmodernizer.core.config.Config;
import io.jenkins.tools.pluginmodernizer.core.config.Settings;
import io.jenkins.tools.pluginmodernizer.core.github.GHService;
import io.jenkins.tools.pluginmodernizer.core.impl.CacheManager;
import io.jenkins.tools.pluginmodernizer.core.impl.MavenInvoker;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.Marker;
import org.slf4j.MarkerFactory;

@ExtendWith(MockitoExtension.class)
@Execution(ExecutionMode.CONCURRENT)
public class PluginTest {

    @Mock
    private MavenInvoker mavenInvoker;

    @Mock
    private GHService ghService;

    @Mock
    private Config config;

    @Test
    public void testPluginName() {
        Plugin plugin = Plugin.build("example");
        assertEquals("example", plugin.getName());
        plugin.withName("new-name");
        assertEquals("new-name", plugin.getName());
    }

    @Test
    public void testRepositoryName() {
        Plugin plugin = Plugin.build("example");
        assertNull(plugin.getRepositoryName());
        plugin.withRepositoryName("new-repo");
        assertEquals("new-repo", plugin.getRepositoryName());
    }

    @Test
    public void testDefaultLocalRepository() {
        Plugin plugin = mock(Plugin.class);
        doReturn("example").when(plugin).getName();
        Config config = mock(Config.class);
        doReturn(Settings.DEFAULT_CACHE_PATH).when(config).getCachePath();
        doReturn(config).when(plugin).getConfig();
        assertEquals(
                Settings.getPluginsDirectory(plugin).resolve("sources").toString(),
                Settings.DEFAULT_CACHE_PATH
                        .resolve("example")
                        .resolve("sources")
                        .toString());
    }

    @Test
    public void testCustomLocalRepository() {
        Plugin plugin = mock(Plugin.class);
        doReturn("example").when(plugin).getName();
        Config config = mock(Config.class);
        doReturn(Path.of("my-cache")).when(config).getCachePath();
        doReturn(config).when(plugin).getConfig();
        assertEquals(
                Settings.getPluginsDirectory(plugin).resolve("sources").toString(),
                Path.of("my-cache").resolve("example").resolve("sources").toString());
    }

    @Test
    public void testGetGitHubRepository() {
        Plugin plugin = Plugin.build("example");
        plugin.withRepositoryName("repo-name");
        assertEquals(
                "https://github.com/foobar/repo-name.git",
                plugin.getGitRepositoryURI("foobar").toString());
    }

    @Test
    public void testGetDiffStats() {
        Plugin plugin = Plugin.build("example");
        plugin.withConfig(config);
        // dry-run true
        doReturn(true).when(config).isDryRun();
        plugin.getDiffStats(ghService, config.isDryRun());
        verify(ghService).getDiffStats(plugin, true);
        // dry-run false
        doReturn(false).when(config).isDryRun();
        plugin.getDiffStats(ghService, config.isDryRun());
        verify(ghService).getDiffStats(plugin, false);
        verifyNoMoreInteractions(ghService);
    }

    @Test
    public void testHasCommits() {
        Plugin plugin = Plugin.build("example");
        assertFalse(plugin.hasCommits());
        plugin.withCommits();
        assertTrue(plugin.hasCommits());
        plugin.withoutCommits();
        assertFalse(plugin.hasCommits());
    }

    @Test
    public void testHasMetadataCommits() {
        Plugin plugin = Plugin.build("example");
        assertFalse(plugin.hasMetadataCommits());
        plugin.withMetadataCommits();
        assertTrue(plugin.hasMetadataCommits());
        plugin.withoutMetadataCommits();
        assertFalse(plugin.hasMetadataCommits());
    }

    @Test
    public void testClean() {
        Plugin plugin = Plugin.build("example");
        plugin.clean(mavenInvoker);
        verify(mavenInvoker).invokeGoal(plugin, "clean");
        verifyNoMoreInteractions(mavenInvoker);
    }

    @Test
    public void testCompile() {
        Plugin plugin = Plugin.build("example");
        plugin.withConfig(config);
        doReturn(false).when(config).isFetchMetadataOnly();
        plugin.withJDK(JDK.JAVA_21);
        plugin.compile(mavenInvoker);
        verify(mavenInvoker)
                .invokeGoal(
                        plugin,
                        "compile",
                        "-Dhpi.validate.skip=true",
                        "-Dmaven.antrun.skip=true",
                        "-Dmaven.javadoc.skip=true");
        verifyNoMoreInteractions(mavenInvoker);
    }

    @Test
    public void shouldSkipCompileInFetchMetadata() {
        Plugin plugin = Plugin.build("example");
        plugin.withConfig(config);
        doReturn(true).when(config).isFetchMetadataOnly();
        plugin.withJDK(JDK.JAVA_21);
        plugin.compile(mavenInvoker);
        verify(mavenInvoker, times(0)).invokeGoal(plugin, "compile");
        verifyNoMoreInteractions(mavenInvoker);
    }

    @Test
    public void testVerify() {
        Plugin plugin = Plugin.build("example");
        plugin.withConfig(config);
        doReturn(false).when(config).isFetchMetadataOnly();
        plugin.withJDK(JDK.JAVA_21);
        plugin.verify(mavenInvoker);
        verify(mavenInvoker)
                .invokeGoal(
                        plugin,
                        "verify",
                        "-Dhpi.validate.skip=true",
                        "-Dmaven.antrun.skip=true",
                        "-Dmaven.javadoc.skip=true",
                        "-Dcheckstyle.skip=true",
                        "-Denforcer.skip=true",
                        "-Dspotbugs.skip=true");
        verifyNoMoreInteractions(mavenInvoker);
    }

    @Test
    public void testVerifyQuickBuildDoesNotSkipSpotbugs() {
        Plugin plugin = Plugin.build("example");
        plugin.withConfig(config);
        plugin.verifyQuickBuild(mavenInvoker, JDK.JAVA_21);
        verify(mavenInvoker)
                .invokeGoal(
                        plugin,
                        "verify",
                        "-DskipTests",
                        "-Pquick-build",
                        "-Denforcer.skip=true",
                        "-Dhpi.validate.skip=true",
                        "-Dmaven.antrun.skip=true",
                        "-Dmaven.javadoc.skip=true");
        verifyNoMoreInteractions(mavenInvoker);
    }

    @Test
    public void shouldNotVerifyInFetchMetadataMode() {
        Plugin plugin = Plugin.build("example");
        plugin.withConfig(config);
        doReturn(true).when(config).isFetchMetadataOnly();
        plugin.withJDK(JDK.JAVA_21);
        plugin.verify(mavenInvoker);
        verify(mavenInvoker, times(0)).invokeGoal(plugin, "verify");
        verifyNoMoreInteractions(mavenInvoker);
    }

    @Test
    public void testRewrite() {
        Plugin plugin = Plugin.build("example");
        plugin.withConfig(config);
        doReturn(false).when(config).isFetchMetadataOnly();
        plugin.runOpenRewrite(mavenInvoker);
        verify(mavenInvoker).invokeRewrite(plugin);
        verifyNoMoreInteractions(mavenInvoker);
    }

    @Test
    public void shouldSkipRewriteInFetchMetadataMode() {
        Plugin plugin = Plugin.build("example");
        plugin.withConfig(config);
        doReturn(true).when(config).isFetchMetadataOnly();
        plugin.runOpenRewrite(mavenInvoker);
        verify(mavenInvoker, times(0)).invokeRewrite(plugin);
        verifyNoMoreInteractions(mavenInvoker);
    }

    @Test
    public void testFork() {
        Plugin plugin = Plugin.build("example");
        plugin.withConfig(config);
        doReturn(false).when(config).isFetchMetadataOnly();
        plugin.fork(ghService);
        verify(ghService).fork(plugin, RepoType.PLUGIN);
        verifyNoMoreInteractions(ghService);
    }

    @Test
    public void testForkMetadata() {
        Plugin plugin = Plugin.build("example");
        plugin.withConfig(config);
        doReturn(false).when(config).isFetchMetadataOnly();
        plugin.forkMetadata(ghService);
        verify(ghService).fork(plugin, RepoType.METADATA);
        verifyNoMoreInteractions(ghService);
    }

    @Test
    public void shouldNotForkInFetchMetadataMode() {
        Plugin plugin = Plugin.build("example");
        plugin.withConfig(config);
        doReturn(true).when(config).isFetchMetadataOnly();
        plugin.fork(ghService);
        verify(ghService, times(0)).fork(plugin, RepoType.PLUGIN);
    }

    @Test
    public void testSync() {
        Plugin plugin = Plugin.build("example");
        plugin.withConfig(config);
        doReturn(false).when(config).isFetchMetadataOnly();
        plugin.sync(ghService);
        verify(ghService).sync(plugin, RepoType.PLUGIN);
        verifyNoMoreInteractions(ghService);
    }

    @Test
    public void testSyncMetadata() {
        Plugin plugin = Plugin.build("example");
        plugin.withConfig(config);
        doReturn(false).when(config).isFetchMetadataOnly();
        plugin.syncMetadata(ghService);
        verify(ghService).sync(plugin, RepoType.METADATA);
        verifyNoMoreInteractions(ghService);
    }

    @Test
    public void shouldNotSyncInFetchMetadataMode() {
        Plugin plugin = Plugin.build("example");
        plugin.withConfig(config);
        doReturn(true).when(config).isFetchMetadataOnly();
        plugin.sync(ghService);
        verify(ghService, times(0)).sync(plugin, RepoType.PLUGIN);
    }

    @Test
    public void testIsFork() {
        Plugin plugin = Plugin.build("example");
        plugin.isForked(ghService);
        verify(ghService).isForked(plugin, RepoType.PLUGIN);
        verifyNoMoreInteractions(ghService);
    }

    @Test
    public void testIsMetadataFork() {
        Plugin plugin = Plugin.build("example");
        plugin.isForkedMetadata(ghService);
        verify(ghService).isForked(plugin, RepoType.METADATA);
        verifyNoMoreInteractions(ghService);
    }

    @Test
    public void testDeleteFork() {
        Plugin plugin = Plugin.build("example");
        plugin.deleteFork(ghService);
        verify(ghService).deleteFork(plugin);
        verifyNoMoreInteractions(ghService);
    }

    @Test
    public void testIsArchived() {
        Plugin plugin = Plugin.build("example");
        plugin.isArchived(ghService);
        verify(ghService).isArchived(plugin);
        verifyNoMoreInteractions(ghService);
    }

    @Test
    public void testCheckoutBranch() {
        Plugin plugin = Plugin.build("example");
        plugin.checkoutBranch(ghService);
        verify(ghService).checkoutBranch(plugin, RepoType.PLUGIN);
        verifyNoMoreInteractions(ghService);
    }

    @Test
    public void testMetadataCheckoutBranch() {
        Plugin plugin = Plugin.build("example");
        plugin.checkoutMetadataBranch(ghService);
        verify(ghService).checkoutBranch(plugin, RepoType.METADATA);
        verifyNoMoreInteractions(ghService);
    }

    @Test
    public void testCommit() {
        Plugin plugin = Plugin.build("example");
        plugin.commit(ghService);
        verify(ghService).commitChanges(plugin, RepoType.PLUGIN);
        verifyNoMoreInteractions(ghService);
    }

    @Test
    public void testMetadataCommit() {
        Plugin plugin = Plugin.build("example");
        plugin.commitMetadata(ghService);
        verify(ghService).commitChanges(plugin, RepoType.METADATA);
        verifyNoMoreInteractions(ghService);
    }

    @Test
    public void testPush() {
        Plugin plugin = Plugin.build("example");
        plugin.push(ghService);
        verify(ghService).pushChanges(plugin, RepoType.PLUGIN);
        verifyNoMoreInteractions(ghService);
    }

    @Test
    public void testMetadataPush() {
        Plugin plugin = Plugin.build("example");
        plugin.pushMetadata(ghService);
        verify(ghService).pushChanges(plugin, RepoType.METADATA);
        verifyNoMoreInteractions(ghService);
    }

    @Test
    public void testOpenPullRequest() {
        Plugin plugin = Plugin.build("example");
        plugin.openPullRequest(ghService);
        verify(ghService).openPullRequest(plugin, RepoType.PLUGIN);
        verifyNoMoreInteractions(ghService);
    }

    @Test
    public void testOpenMetadataPullRequest() {
        Plugin plugin = Plugin.build("example");
        plugin.openMetadataPullRequest(ghService);
        verify(ghService).openPullRequest(plugin, RepoType.METADATA);
        verifyNoMoreInteractions(ghService);
    }

    @Test
    public void testFetch() {
        Plugin plugin = Plugin.build("example");
        plugin.fetch(ghService);
        verify(ghService).fetch(plugin, RepoType.PLUGIN);
        verifyNoMoreInteractions(ghService);
    }

    @Test
    public void testFetchMetadata() {
        Plugin plugin = Plugin.build("example");
        plugin.fetchMetadata(ghService);
        verify(ghService).fetch(plugin, RepoType.METADATA);
        verifyNoMoreInteractions(ghService);
    }

    @Test
    public void testGetRemoteRepository() {
        Plugin plugin = Plugin.build("example");
        plugin.withRepositoryName("repo-name");
        plugin.getRemoteRepository(ghService);
        verify(ghService).getRepository(plugin, RepoType.PLUGIN);
    }

    @Test
    public void testGetRemoteMetadataRepository() {
        Plugin plugin = Plugin.build("example");
        plugin.getRemoteMetadataRepository(ghService);
        verify(ghService).getRepository(plugin, RepoType.METADATA);
    }

    @Test
    public void testGetRemoteForkRepository() {
        Plugin plugin = Plugin.build("example");
        plugin.withRepositoryName("repo-name");
        plugin.getRemoteForkRepository(ghService);
        verify(ghService).getRepositoryFork(plugin, RepoType.PLUGIN);
    }

    @Test
    public void testGetRemoteMetadataForkRepository() {
        Plugin plugin = Plugin.build("example");
        plugin.getRemoteMetadataForkRepository(ghService);
        verify(ghService).getRepositoryFork(plugin, RepoType.METADATA);
    }

    @Test
    public void testHasErrors() {
        Plugin plugin = Plugin.build("example").withConfig(mock(Config.class));
        assertFalse(plugin.hasErrors());
        plugin.addError("error", new Exception("error"));
        assertTrue(plugin.hasErrors());
    }

    @Test
    public void testToString() {
        Plugin plugin = Plugin.build("example");
        assertEquals("example", plugin.toString());
    }

    @Test
    public void testGetMarker() {
        Plugin plugin = Plugin.build("example");
        Marker expectedMarker = MarkerFactory.getMarker("example");
        Marker actualMarker = plugin.getMarker();
        assertEquals(expectedMarker, actualMarker);
    }

    @Test
    public void testModernizationMetadataInitiallyNull() {
        Plugin plugin = Plugin.build("example");
        plugin.withConfig(config);
        assertNull(plugin.getModernizationMetadata());
    }

    @Test
    public void testAdjustForMultiModuleSingleModule(@TempDir Path tempDir) throws IOException {
        // Create a single-module plugin structure
        Path pluginDir = tempDir.resolve("single-plugin");
        Files.createDirectories(pluginDir);

        String singleModulePom = """
            <?xml version="1.0" encoding="UTF-8"?>
            <project>
                <modelVersion>4.0.0</modelVersion>
                <groupId>io.jenkins.plugins</groupId>
                <artifactId>test-plugin</artifactId>
                <version>1.0.0</version>
                <packaging>hpi</packaging>
            </project>
            """;
        Files.writeString(pluginDir.resolve("pom.xml"), singleModulePom);

        Plugin plugin = Plugin.build("test-plugin", pluginDir);
        plugin.adjustForMultiModule();

        // Should remain unchanged for single-module projects
        assertEquals("test-plugin", plugin.getName());
        assertEquals(pluginDir, plugin.getLocalRepository());
        assertTrue(plugin.isLocal());
        assertFalse(plugin.isSharedRepository());
    }

    @Test
    public void testAdjustForMultiModuleProject(@TempDir Path tempDir) throws IOException {
        // Create a multi-module plugin structure (simulating local plugin)
        Path rootDir = tempDir.resolve("multi-plugin");
        Path pluginModule = rootDir.resolve("plugin-module");
        Files.createDirectories(pluginModule);

        String rootPom = """
            <?xml version="1.0" encoding="UTF-8"?>
            <project>
                <modelVersion>4.0.0</modelVersion>
                <groupId>io.jenkins.plugins</groupId>
                <artifactId>parent</artifactId>
                <version>1.0.0</version>
                <packaging>pom</packaging>
            </project>
            """;
        Files.writeString(rootDir.resolve("pom.xml"), rootPom);

        String pluginPom = """
            <?xml version="1.0" encoding="UTF-8"?>
            <project>
                <modelVersion>4.0.0</modelVersion>
                <groupId>io.jenkins.plugins</groupId>
                <artifactId>actual-plugin</artifactId>
                <version>1.0.0</version>
                <packaging>hpi</packaging>
            </project>
            """;
        Files.writeString(pluginModule.resolve("pom.xml"), pluginPom);

        Plugin plugin = Plugin.build("parent", rootDir);
        plugin.adjustForMultiModule();

        // Should be adjusted to the plugin module
        assertEquals(pluginModule, plugin.getLocalRepository());
        assertTrue(plugin.isLocal());
    }

    @Test
    public void testAdjustForMultiModuleRemotePlugin(@TempDir Path tempDir) throws IOException {
        // Simulate a multi-module plugin cloned from remote (non-local)
        Path rootDir = tempDir.resolve("openstack-cloud").resolve("sources");
        Path pluginModule = rootDir.resolve("plugin");
        Files.createDirectories(pluginModule);

        String rootPom = """
            <?xml version="1.0" encoding="UTF-8"?>
            <project>
                <modelVersion>4.0.0</modelVersion>
                <groupId>io.jenkins.plugins</groupId>
                <artifactId>parent</artifactId>
                <version>1.0.0</version>
                <packaging>pom</packaging>
            </project>
            """;
        Files.writeString(rootDir.resolve("pom.xml"), rootPom);

        String pluginPom = """
            <?xml version="1.0" encoding="UTF-8"?>
            <project>
                <modelVersion>4.0.0</modelVersion>
                <groupId>io.jenkins.plugins</groupId>
                <artifactId>openstack-cloud</artifactId>
                <version>1.0.0</version>
                <packaging>hpi</packaging>
            </project>
            """;
        Files.writeString(pluginModule.resolve("pom.xml"), pluginPom);

        // Create a non-local plugin (simulating remote fetch)
        Plugin plugin = Plugin.build("openstack-cloud");
        plugin.withConfig(config);
        doReturn(tempDir).when(config).getCachePath();

        // Verify it's not local initially
        assertFalse(plugin.isLocal());

        // After adjustment, Maven should target the plugin module while the repo root stays unchanged
        plugin.adjustForMultiModule();

        assertFalse(plugin.isLocal());
        assertEquals(rootDir, plugin.getLocalRepository());
        assertEquals(pluginModule, plugin.getMavenPomDirectory());
        assertFalse(plugin.isSharedRepository());

        // Maven writes the metadata to the target directory of the plugin module
        Files.createDirectories(pluginModule.resolve("target"));
        Files.writeString(
                pluginModule.resolve("target").resolve(CacheManager.PLUGIN_METADATA_CACHE_KEY),
                "{\"pluginName\": \"openstack-cloud\"}");
        plugin.copyMetadata(new CacheManager(tempDir));
        assertEquals("openstack-cloud", plugin.getMetadata().getPluginName());
    }

    @Test
    public void testAdjustForMultiModuleNoPluginModule(@TempDir Path tempDir) throws IOException {
        // Create a multi-module project without a plugin module
        Path rootDir = tempDir.resolve("multi-no-plugin");
        Path someModule = rootDir.resolve("some-module");
        Files.createDirectories(someModule);

        String rootPom = """
            <?xml version="1.0" encoding="UTF-8"?>
            <project>
                <modelVersion>4.0.0</modelVersion>
                <groupId>io.jenkins.plugins</groupId>
                <artifactId>parent</artifactId>
                <version>1.0.0</version>
                <packaging>pom</packaging>
            </project>
            """;
        Files.writeString(rootDir.resolve("pom.xml"), rootPom);

        String modulePom = """
            <?xml version="1.0" encoding="UTF-8"?>
            <project>
                <modelVersion>4.0.0</modelVersion>
                <groupId>io.jenkins.plugins</groupId>
                <artifactId>some-module</artifactId>
                <version>1.0.0</version>
                <packaging>jar</packaging>
            </project>
            """;
        Files.writeString(someModule.resolve("pom.xml"), modulePom);

        Plugin plugin = Plugin.build("parent", rootDir);
        plugin.adjustForMultiModule();

        // Should remain unchanged if no plugin module found
        assertEquals(rootDir, plugin.getLocalRepository());
    }

    @Test
    public void testAdjustForMultiModuleNullRepository() {
        // Test with null repository (remote plugin not yet fetched)
        Plugin plugin = Plugin.build("test-plugin");
        plugin.withConfig(config);
        doReturn(Path.of("test-cache")).when(config).getCachePath();

        // Should handle gracefully without throwing exception
        assertDoesNotThrow(() -> plugin.adjustForMultiModule());
        assertFalse(plugin.isLocal());
    }

    @Test
    public void testAdjustForMultiModuleNonExistentPath(@TempDir Path tempDir) {
        // Test with non-existent path
        Path nonExistent = tempDir.resolve("does-not-exist");
        Plugin plugin = Plugin.build("test-plugin", nonExistent);

        // Should handle gracefully without throwing exception
        assertDoesNotThrow(() -> plugin.adjustForMultiModule());
    }

    @Test
    public void testAdjustForMultiModuleNoPomFile(@TempDir Path tempDir) throws IOException {
        // Test with directory but no pom.xml
        Path pluginDir = tempDir.resolve("no-pom");
        Files.createDirectories(pluginDir);

        Plugin plugin = Plugin.build("test-plugin", pluginDir);

        // Should handle gracefully without throwing exception
        assertDoesNotThrow(() -> plugin.adjustForMultiModule());
        assertEquals(pluginDir, plugin.getLocalRepository());
    }

    @Test
    public void testAdjustForMultiModuleMultiplePluginModules(@TempDir Path tempDir) throws IOException {
        // Test with multiple hpi modules (should pick first one found)
        Path rootDir = tempDir.resolve("multi-hpi");
        Path module1 = rootDir.resolve("module1");
        Path module2 = rootDir.resolve("module2");
        Files.createDirectories(module1);
        Files.createDirectories(module2);

        String rootPom = """
            <?xml version="1.0" encoding="UTF-8"?>
            <project>
                <modelVersion>4.0.0</modelVersion>
                <groupId>io.jenkins.plugins</groupId>
                <artifactId>parent</artifactId>
                <version>1.0.0</version>
                <packaging>pom</packaging>
            </project>
            """;
        Files.writeString(rootDir.resolve("pom.xml"), rootPom);

        String module1Pom = """
            <?xml version="1.0" encoding="UTF-8"?>
            <project>
                <modelVersion>4.0.0</modelVersion>
                <artifactId>plugin1</artifactId>
                <packaging>hpi</packaging>
            </project>
            """;
        Files.writeString(module1.resolve("pom.xml"), module1Pom);

        String module2Pom = """
            <?xml version="1.0" encoding="UTF-8"?>
            <project>
                <modelVersion>4.0.0</modelVersion>
                <artifactId>plugin2</artifactId>
                <packaging>hpi</packaging>
            </project>
            """;
        Files.writeString(module2.resolve("pom.xml"), module2Pom);

        Plugin plugin = Plugin.build("plugin2", rootDir);
        plugin.adjustForMultiModule();

        assertEquals(module2, plugin.getMavenPomDirectory());
        assertTrue(plugin.isSharedRepository());

        // Each plugin of the repository pushes its own branch, so one cannot replace the commit of the other
        Plugin otherPlugin = Plugin.build("plugin1", rootDir);
        otherPlugin.adjustForMultiModule();
        Recipe recipe = mock(Recipe.class);
        doReturn("io.jenkins.tools.pluginmodernizer.FakeRecipe").when(recipe).getName();
        assertEquals("plugin-modernizer/fakerecipe-plugin2", RepoType.PLUGIN.getBranchName(plugin, recipe));
        assertEquals("plugin-modernizer/fakerecipe-plugin1", RepoType.PLUGIN.getBranchName(otherPlugin, recipe));
    }

    @Test
    public void testDuplicateModifiedFiles() {
        Plugin plugin = Plugin.build("example");
        plugin.addModifiedFiles(List.of("pom.xml"));
        plugin.addModifiedFiles(List.of("pom.xml"));

        assertEquals(Set.of("pom.xml"), plugin.getModifiedFiles());
    }
}
