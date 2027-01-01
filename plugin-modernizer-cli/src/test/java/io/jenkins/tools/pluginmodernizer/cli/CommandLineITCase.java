package io.jenkins.tools.pluginmodernizer.cli;

import static org.junit.jupiter.api.Assertions.*;

import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import io.jenkins.tools.pluginmodernizer.cli.utils.GitHubServerContainer;
import io.jenkins.tools.pluginmodernizer.cli.utils.ModernizerTestWatcher;
import io.jenkins.tools.pluginmodernizer.core.config.Settings;
import io.jenkins.tools.pluginmodernizer.core.extractor.ArchetypeCommonFile;
import io.jenkins.tools.pluginmodernizer.core.extractor.PluginMetadata;
import io.jenkins.tools.pluginmodernizer.core.impl.CacheManager;
import io.jenkins.tools.pluginmodernizer.core.model.Plugin;
import io.jenkins.tools.pluginmodernizer.core.utils.JsonUtils;
import io.jenkins.tools.pluginmodernizer.core.utils.LineOutputStream;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Security;
import java.util.List;
import java.util.stream.Stream;
import org.apache.commons.io.FileUtils;
import org.apache.maven.executor.Executor;
import org.apache.maven.executor.ExecutorRequest;
import org.apache.maven.executor.ExecutorResult;
import org.apache.maven.executor.forked.ForkedMavenExecutor;
import org.bouncycastle.openssl.jcajce.JcaPEMWriter;
import org.eclipse.jgit.api.Git;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.shaded.org.bouncycastle.jce.provider.BouncyCastleProvider;

/**
 * Integration test for the command line interface
 */
@WireMockTest
@Testcontainers(disabledWithoutDocker = true)
@ExtendWith(ModernizerTestWatcher.class)
@Execution(ExecutionMode.SAME_THREAD) // Need split or not using shared resources like logs folder
public class CommandLineITCase {

    static {
        Security.addProvider(new BouncyCastleProvider());
    }

    /**
     * Logger
     */
    private static final Logger LOG = LoggerFactory.getLogger(CommandLineITCase.class);

    /**
     * Tests plugins
     * @return the plugins
     */
    private static Stream<Arguments> testsPlugins() {
        return Stream.of(
                Arguments.of(new PluginMetadata() {
                    {
                        setPluginName("empty");
                        setJenkinsVersion("2.452.4");
                    }
                }),
                Arguments.of(new PluginMetadata() {
                    {
                        setPluginName("empty-no-bom");
                        setJenkinsVersion("2.452.4");
                    }
                }),
                Arguments.of(new PluginMetadata() {
                    {
                        setPluginName("replace-by-api-plugins");
                        setJenkinsVersion("2.452.4");
                    }
                }),
                // Similar to vagrant plugin pom
                Arguments.of(new PluginMetadata() {
                    {
                        setPluginName("jenkins-1.5");
                        setJenkinsVersion("1.532.3");
                    }
                }),
                // Based on pyenv-pipeline plugin pom
                Arguments.of(new PluginMetadata() {
                    {
                        setPluginName("jenkins-1.6");
                        setJenkinsVersion("1.651.2");
                    }
                }),
                // Based on adaptive-disconnector plugin pom
                Arguments.of(new PluginMetadata() {
                    {
                        setPluginName("missing-relative-path-and-http-url");
                        setJenkinsVersion("1.609");
                    }
                }));
    }

    // Path for logs
    private final Path logFolder = Path.of("logs");

    // Allow to debug source code after the test as run
    @TempDir(cleanup = CleanupMode.NEVER)
    private Path cachePath;

    @TempDir
    private Path keysPath;

    public CommandLineITCase() {
        // Ensure logs folder is created
        if (!Files.isDirectory(logFolder)) {
            try {
                Files.createDirectory(logFolder);
            } catch (Exception e) {
                LOG.error("Error creating logs folder", e);
            }
        }
    }

    @Test
    @Tag("Always")
    @Execution(ExecutionMode.CONCURRENT)
    public void testVersion() throws Exception {
        Path logFile = setupLogs("testVersion");
        Executor executor = buildExecutor();
        ExecutorResult result1 = executor.execute(buildRequest("--version", logFile));
        assertAll(
                () -> assertEquals(0, result1.exitCode().orElseThrow()),
                () -> assertTrue(Files.readAllLines(logFile).stream()
                        .anyMatch(line -> line.matches("plugin modernizer ([a-zA-Z0-9.\\-_]+) (.*)"))));

        ExecutorResult result2 = executor.execute(buildRequest("version", logFile));
        assertAll(
                () -> assertEquals(0, result2.exitCode().orElseThrow()),
                () -> assertTrue(Files.readAllLines(logFile).stream()
                        .anyMatch(line -> line.matches("plugin modernizer ([a-zA-Z0-9.\\-_]+) (.*)"))));
        ExecutorResult result3 = executor.execute(buildRequest("version --short", logFile));
        assertAll(
                () -> assertEquals(0, result3.exitCode().orElseThrow()),
                () -> assertTrue(Files.readAllLines(logFile).stream()
                        .anyMatch(line -> line.matches("(.*)\\s*[a-zA-Z0-9.\\-_]+\\s*"))));
    }

    @Test
    @Tag("Slow")
    @Execution(ExecutionMode.CONCURRENT)
    public void testHelp() throws Exception {
        Path logFile = setupLogs("testHelp");
        Executor executor = buildExecutor();
        ExecutorRequest request = buildRequest("--help", logFile);
        ExecutorResult result = executor.execute(request);
        assertAll(
                () -> assertEquals(0, result.exitCode().orElseThrow()),
                () -> assertTrue(Files.readAllLines(logFile).stream()
                        .anyMatch(
                                line -> line.matches("Usage:") || line.matches("plugin-modernizer (.*) COMMAND(.*)"))));
    }

    @Test
    @Tag("Slow")
    @Execution(ExecutionMode.CONCURRENT)
    public void testSubcommandHelp() throws Exception {
        Executor executor = buildExecutor();

        // Test --help on all subcommands
        for (String subcommand :
                List.of("validate", "run", "dry-run", "cleanup", "recipes", "build-metadata", "version")) {
            Path logFile = setupLogs("testSubcommandHelp-" + subcommand);
            ExecutorResult result = executor.execute(buildRequest(subcommand + " --help", logFile));
            assertAll(
                    () -> assertEquals(0, result.exitCode().orElseThrow(), subcommand + " --help should exit 0"),
                    () -> assertTrue(
                            Files.readAllLines(logFile).stream()
                                    .anyMatch(line -> line.contains("Usage:")
                                            || line.contains("plugin-modernizer " + subcommand)),
                            subcommand + " --help should print usage"));
        }

        // Test -h on validate
        Path logFileShort = setupLogs("testSubcommandHelp-validate-h");
        ExecutorResult resultShort = executor.execute(buildRequest("validate -h", logFileShort));
        assertEquals(0, resultShort.exitCode().orElseThrow(), "validate -h should exit 0");
    }

    @Test
    @Tag("Slow")
    @Execution(ExecutionMode.CONCURRENT)
    public void testCleanupWithDryRun() throws Exception {
        Path logFile = setupLogs("testCleanupWithDryRun");
        Executor executor = buildExecutor();
        ExecutorRequest request = buildRequest("cleanup --cache-path %s --dry-run".formatted(cachePath), logFile);
        ExecutorResult result = executor.execute(request);
        assertAll(
                () -> assertEquals(0, result.exitCode().orElseThrow()),
                () -> assertTrue(Files.readAllLines(logFile).stream()
                        .anyMatch(line -> line.matches("(.*)Would remove path: (.*)"))));
    }

    @Test
    @Tag("Slow")
    public void testCleanup() throws Exception {
        Path logFile = setupLogs("testCleanup");
        Executor executor = buildExecutor();
        ExecutorRequest request = buildRequest("cleanup --cache-path %s".formatted(cachePath), logFile);
        ExecutorResult result = executor.execute(request);
        assertAll(
                () -> assertEquals(0, result.exitCode().orElseThrow()),
                () -> assertTrue(
                        Files.readAllLines(logFile).stream().anyMatch(line -> line.matches("(.*)Removed path: (.*)"))));
    }

    @Test
    @Tag("Slow")
    @Execution(ExecutionMode.CONCURRENT)
    public void testValidateWithSshKey(WireMockRuntimeInfo wmRuntimeInfo) throws Exception {

        Path logFile = setupLogs("testValidateWithSshKey");

        // Setup
        WireMock wireMock = wmRuntimeInfo.getWireMock();
        wireMock.register(WireMock.get(WireMock.urlEqualTo("/api/user"))
                .willReturn(
                        WireMock.jsonResponse(new GitHubServerContainer.UserApiResponse("fake-owner", "User"), 200)));

        Executor executor = buildExecutor();
        ExecutorRequest request = buildRequest(
                "validate --maven-home %s --ssh-private-key %s --debug --github-api-url %s/api"
                        .formatted(
                                getModernizerMavenHome(),
                                generatePrivateKey("testValidateWithSshKey"),
                                wmRuntimeInfo.getHttpBaseUrl()),
                logFile);
        ExecutorResult result = executor.execute(request);
        assertAll(
                () -> assertEquals(0, result.exitCode().orElseThrow()),
                () -> assertTrue(Files.readAllLines(logFile).stream()
                        .anyMatch(line -> line.matches("(.*)GitHub owner: fake-owner(.*)"))),
                () -> assertTrue(Files.readAllLines(logFile).stream()
                        .anyMatch(line -> line.matches("(.*)Validation successful(.*)"))));
    }

    @Test
    @Tag("Slow")
    @Execution(ExecutionMode.CONCURRENT)
    public void testValidate(WireMockRuntimeInfo wmRuntimeInfo) throws Exception {

        Path logFile = setupLogs("testValidate");

        // Setup
        WireMock wireMock = wmRuntimeInfo.getWireMock();
        wireMock.register(WireMock.get(WireMock.urlEqualTo("/api/user"))
                .willReturn(
                        WireMock.jsonResponse(new GitHubServerContainer.UserApiResponse("fake-owner", "User"), 200)));

        Executor executor = buildExecutor();
        ExecutorRequest request = buildRequest(
                "validate --debug --github-api-url %s/api".formatted(wmRuntimeInfo.getHttpBaseUrl()), logFile);
        ExecutorResult result = executor.execute(request);
        assertAll(
                () -> assertEquals(0, result.exitCode().orElseThrow()),
                () -> assertTrue(Files.readAllLines(logFile).stream()
                        .anyMatch(line -> line.matches("(.*)GitHub owner: fake-owner(.*)"))),
                () -> assertTrue(Files.readAllLines(logFile).stream()
                        .anyMatch(line -> line.matches("(.*)Validation successful(.*)"))));
    }

    @Test
    @Tag("Slow")
    @Execution(ExecutionMode.CONCURRENT)
    public void testListRecipes() throws Exception {
        Path logFile = setupLogs("testListRecipes");
        Executor executor = buildExecutor();
        ExecutorRequest request = buildRequest("recipes", logFile);
        ExecutorResult result = executor.execute(request);
        assertAll(
                () -> assertEquals(0, result.exitCode().orElseThrow()),
                () -> assertTrue(
                        Files.readAllLines(logFile).stream().noneMatch(line -> line.matches("conditions\\..*"))),
                // Until https://github.com/jenkins-infra/plugin-modernizer-tool/issues/614
                () -> assertFalse(Files.readAllLines(logFile).stream()
                        .anyMatch(line -> line.matches(".*MergeGitIgnoreRecipe.*"))),
                () -> assertTrue(Files.readAllLines(logFile).stream()
                        .anyMatch(
                                line -> line.matches(".*FetchMetadata - Extracts metadata from a Jenkins plugin.*"))));
    }

    @ParameterizedTest
    @MethodSource("testsPlugins")
    @Tag("Slow")
    public void testBuildMetadata(PluginMetadata expectedMetadata, WireMockRuntimeInfo wmRuntimeInfo) throws Exception {

        Path logFile = logFolder.resolve("testBuildMetadata-%s.txt".formatted(expectedMetadata.getPluginName()));
        Files.deleteIfExists(logFile);
        Files.createFile(logFile);
        String plugin = expectedMetadata.getPluginName();

        // Junit attachment with logs file for the plugin build
        System.out.printf("[[ATTACHMENT|%s]]%n", getMavenInvokerLog(plugin));
        System.out.printf("[[ATTACHMENT|%s]]%n", logFile.toAbsolutePath());

        try (GitHubServerContainer gitRemote = new GitHubServerContainer(wmRuntimeInfo, keysPath, plugin, "main")) {

            gitRemote.start();

            Executor executor = buildExecutor();
            ExecutorRequest request = buildRequest(
                    "build-metadata %s".formatted(getRunArgs(wmRuntimeInfo, Plugin.build(plugin))), logFile);
            ExecutorResult result = executor.execute(request);

            // Assert output
            assertAll(
                    () -> assertEquals(0, result.exitCode().orElseThrow()),
                    () -> assertTrue(Files.readAllLines(logFile).stream()
                            .anyMatch(line -> line.matches("(.*)GitHub owner: fake-owner(.*)"))),
                    () -> assertTrue(Files.readAllLines(logFile).stream()
                            .anyMatch(line ->
                                    line.matches(".*Metadata was fetched for plugin (.*) and is available at.*"))));

            // Assert some metadata
            PluginMetadata metadata = JsonUtils.fromJson(
                    cachePath
                            .resolve("jenkins-plugin-modernizer-cli")
                            .resolve(plugin)
                            .resolve(CacheManager.PLUGIN_METADATA_CACHE_KEY),
                    PluginMetadata.class);

            // Metadata should be still present on target folder (it should be copied to be reused by recipes not aware
            // of the
            // cache or external storage)
            assertTrue(Files.exists(cachePath
                    .resolve("jenkins-plugin-modernizer-cli")
                    .resolve(plugin)
                    .resolve("sources")
                    .resolve("target")
                    .resolve(CacheManager.PLUGIN_METADATA_CACHE_KEY)));

            assertEquals(expectedMetadata.getJenkinsVersion(), metadata.getJenkinsVersion());
        }
    }

    @Test
    @Tag("Slow")
    public void testDryRunReplaceLibrariesWithApiPlugin(WireMockRuntimeInfo wmRuntimeInfo) throws Exception {

        Path logFile1 = setupLogs("testDryRunReplaceLibrariesWithApiPlugin1");
        Path logFile2 = setupLogs("testDryRunReplaceLibrariesWithApiPlugin2");

        final String plugin = "replace-by-api-plugins";
        final String recipe = "ReplaceLibrariesWithApiPlugin";

        // Junit attachment with logs file for the plugin build
        System.out.printf("[[ATTACHMENT|%s]]%n", getMavenInvokerLog(plugin));
        System.out.printf("[[ATTACHMENT|%s]]%n", logFile1.toAbsolutePath());
        System.out.printf("[[ATTACHMENT|%s]]%n", logFile2.toAbsolutePath());

        try (GitHubServerContainer gitRemote = new GitHubServerContainer(wmRuntimeInfo, keysPath, plugin, "main")) {

            gitRemote.start();

            Executor executor = buildExecutor();
            ExecutorRequest request = buildRequest(
                    "dry-run --recipe %s %s".formatted(recipe, getRunArgs(wmRuntimeInfo, Plugin.build(plugin))),
                    logFile1);
            ExecutorResult result = executor.execute(request);

            // Assert output
            assertAll(
                    () -> assertEquals(0, result.exitCode().orElseThrow()),
                    () -> assertTrue(
                            Files.readAllLines(logFile1).stream()
                                    .anyMatch(line -> line.matches("(.*)Modified file: pom.xml(.*)")),
                            "pom.xml not modified"),
                    () -> assertTrue(Files.readAllLines(logFile1).stream()
                            .anyMatch(line -> line.matches("(.*)Dry run mode. Changes were made on (.*)"))));

            // Delete target folder to use data from cache
            File targetDirectory = cachePath
                    .resolve("jenkins-plugin-modernizer-cli")
                    .resolve(plugin)
                    .resolve("sources")
                    .resolve("target")
                    .toFile();
            FileUtils.deleteDirectory(targetDirectory);

            // Ensure metadata is still present on cache
            assertTrue(Files.exists(cachePath
                    .resolve("jenkins-plugin-modernizer-cli")
                    .resolve(plugin)
                    .resolve(CacheManager.PLUGIN_METADATA_CACHE_KEY)));

            // Ensure it still works after running again (with caching)
            ExecutorRequest request2 = buildRequest(
                    "dry-run --recipe %s %s".formatted(recipe, getRunArgs(wmRuntimeInfo, Plugin.build(plugin))),
                    logFile2);
            ExecutorResult result2 = executor.execute(request2);
            assertAll(
                    () -> assertEquals(0, result2.exitCode().orElseThrow()),
                    () -> assertTrue(Files.readAllLines(logFile2).stream()
                            .anyMatch(line -> line.matches("(.*)Dry run mode. Changes were made on (.*)"))));
        }
    }

    @Test
    @Tag("Slow")
    public void testRunAddDependabot(WireMockRuntimeInfo wmRuntimeInfo) throws Exception {

        Path logFile = setupLogs("testRunAddDependabot");

        final String plugin = "empty";
        final String recipe = "SetupDependabot";

        // Junit attachment with logs file for the plugin build
        System.out.printf("[[ATTACHMENT|%s]]%n", getMavenInvokerLog(plugin));
        System.out.printf("[[ATTACHMENT|%s]]%n", logFile.toAbsolutePath());

        try (GitHubServerContainer gitRemote = new GitHubServerContainer(wmRuntimeInfo, keysPath, plugin, "main")) {

            gitRemote.start();

            Executor executor = buildExecutor();
            ExecutorRequest request = buildRequest(
                    "run --recipe %s %s".formatted(recipe, getRunArgs(wmRuntimeInfo, Plugin.build(plugin))), logFile);
            ExecutorResult result = executor.execute(request);

            // Assert output
            assertAll(
                    () -> assertEquals(0, result.exitCode().orElseThrow()),
                    () -> assertTrue(Files.readAllLines(logFile).stream()
                            .anyMatch(line -> line.matches("(.*)Skipping verification (.*)"))),
                    () -> assertTrue(Files.readAllLines(logFile).stream()
                            .anyMatch(line -> line.matches("(.*)Modified file: .github/dependabot.yml (.*)"))),
                    () -> assertTrue(Files.readAllLines(logFile).stream()
                            .anyMatch(line -> line.matches("(.*)Pull request was open on (.*)"))));

            // Check that new file was created
            assertTrue(
                    Files.exists(cachePath
                            .resolve("jenkins-plugin-modernizer-cli")
                            .resolve(plugin)
                            .resolve("sources")
                            .resolve(".github")
                            .resolve("dependabot.yml")),
                    "Dependabot file was not created");

            // Ensure we reapply the changes when running again
            ExecutorRequest request2 = buildRequest(
                    "run --recipe %s %s".formatted(recipe, getRunArgs(wmRuntimeInfo, Plugin.build(plugin))), logFile);
            ExecutorResult result2 = executor.execute(request);

            // Assert output
            assertAll(
                    () -> assertEquals(0, result.exitCode().orElseThrow()),
                    () -> assertTrue(Files.readAllLines(logFile).stream()
                            .anyMatch(line -> line.matches("(.*)Branch already exists. Checking out the branch(.*)"))),
                    () -> assertTrue(
                            Files.readAllLines(logFile).stream()
                                    .anyMatch(
                                            line -> line.matches(
                                                    "(.*)Reseted the branch to plugin-modernizer/setupdependabot Checking out the branch to default branch main(.*)"))),
                    () -> assertTrue(Files.readAllLines(logFile).stream()
                            .anyMatch(line -> line.matches(
                                    "(.*)Metadata already computed for plugin empty. Using cached metadata(.*)"))));

            // Check that new file was created
            assertTrue(
                    Files.exists(cachePath
                            .resolve("jenkins-plugin-modernizer-cli")
                            .resolve(plugin)
                            .resolve("sources")
                            .resolve(".github")
                            .resolve("dependabot.yml")),
                    "Dependabot file was not created");
        }
    }

    @Test
    @Tag("CI")
    public void testRunFailsWhenMetadataPushFails(WireMockRuntimeInfo wmRuntimeInfo) throws Exception {

        Path logFile = setupLogs("testRunFailsWhenMetadataPushFails");
        final String plugin = "empty";
        System.out.printf("[[ATTACHMENT|%s]]%n", getMavenInvokerLog(plugin));

        try (GitHubServerContainer gitRemote = new GitHubServerContainer(wmRuntimeInfo, keysPath, plugin, "main")) {

            gitRemote.start();
            gitRemote.breakMetadataFork();

            ExecutorResult result = buildExecutor()
                    .execute(buildRequest(
                            "run --recipe SetupDependabot %s"
                                    .formatted(getRunArgs(wmRuntimeInfo, Plugin.build(plugin))),
                            logFile));

            // The plugin pull request is opened, only the push of the metadata fails
            String log = Files.readString(logFile);
            assertAll(
                    () -> assertEquals(1, result.exitCode().orElseThrow()),
                    () -> assertTrue(log.contains("Pull request created: https://github.com/fake/pull/1"), log),
                    () -> assertTrue(log.contains("Failed to pushmetadatachanges"), log),
                    () -> assertFalse(log.contains("Unexpected processing error"), log));
        }
    }

    @Test
    @Tag("Slow")
    public void testDryRunAddDependabot(WireMockRuntimeInfo wmRuntimeInfo) throws Exception {

        Path logFile = setupLogs("testDryRunAddDependabot");

        final String plugin = "empty";
        final String recipe = "SetupDependabot";

        // Junit attachment with logs file for the plugin build
        System.out.printf("[[ATTACHMENT|%s]]%n", getMavenInvokerLog(plugin));
        System.out.printf("[[ATTACHMENT|%s]]%n", logFile.toAbsolutePath());

        try (GitHubServerContainer gitRemote = new GitHubServerContainer(wmRuntimeInfo, keysPath, plugin, "main")) {

            gitRemote.start();

            Executor executor = buildExecutor();
            ExecutorRequest request = buildRequest(
                    "dry-run --recipe %s %s".formatted(recipe, getRunArgs(wmRuntimeInfo, Plugin.build(plugin))),
                    logFile);
            ExecutorResult result = executor.execute(request);

            // Assert output
            assertAll(
                    () -> assertEquals(0, result.exitCode().orElseThrow()),
                    () -> assertTrue(Files.readAllLines(logFile).stream()
                            .anyMatch(line -> line.matches("(.*)Modified file: .github/dependabot.yml(.*)"))),
                    () -> assertTrue(Files.readAllLines(logFile).stream()
                            .anyMatch(line -> line.matches("(.*)Dry run mode. Changes were made on (.*)"))));

            // Check that new file was created
            assertTrue(
                    Files.exists(cachePath
                            .resolve("jenkins-plugin-modernizer-cli")
                            .resolve(plugin)
                            .resolve("sources")
                            .resolve(".github")
                            .resolve("dependabot.yml")),
                    "Dependabot file was not created");
        }
    }

    @Test
    @Tag("Slow")
    public void testRecipeOnLocalPlugin(WireMockRuntimeInfo wmRuntimeInfo) throws Exception {

        Path logFile = setupLogs("testRecipeOnLocalPlugin");

        // Copy empty plugin to cache and use as local plugin
        final String plugin = "empty";
        final Path pluginPath = Path.of("src/test/resources").resolve(plugin);
        Path targetPath = cachePath
                .resolve("jenkins-plugin-modernizer-cli")
                .resolve(plugin)
                .resolve("sources");
        FileUtils.copyDirectory(pluginPath.toFile(), targetPath.toFile());
        Git.init().setDirectory(targetPath.toFile()).call().close();

        final String recipe = "SetupSecurityScan";

        try (GitHubServerContainer gitRemote = new GitHubServerContainer(wmRuntimeInfo, keysPath, plugin, "main")) {

            gitRemote.start();

            // Junit attachment with logs file for the plugin build
            System.out.printf("[[ATTACHMENT|%s]]%n", getMavenInvokerLog(plugin));
            System.out.printf("[[ATTACHMENT|%s]]%n", logFile.toAbsolutePath());

            Executor executor = buildExecutor();
            ExecutorRequest request = buildRequest(
                    "dry-run --recipe %s %s"
                            .formatted(recipe, getRunArgs(wmRuntimeInfo, Plugin.build(plugin, targetPath))),
                    logFile);
            ExecutorResult result = executor.execute(request);

            // Assert output
            assertAll(
                    () -> assertEquals(0, result.exitCode().orElseThrow()),
                    () -> assertTrue(Files.readAllLines(logFile).stream()
                            .anyMatch(line -> line.matches(
                                    "(.*)Modified file: .github/workflows/jenkins-security-scan.yml (.*)"))),
                    () -> assertTrue(Files.readAllLines(logFile).stream()
                            .anyMatch(line -> line.matches("(.*)Dry run mode. Changes were made on (.*)"))));

            // Check that new file was created
            assertTrue(
                    Files.exists(targetPath.resolve(ArchetypeCommonFile.WORKFLOW_SECURITY.getPath())),
                    "Workflow security file was not created");
        }
    }

    @Test
    @Tag("CI")
    public void testComplexRecipeOnLocalPlugin(WireMockRuntimeInfo wmRuntimeInfo) throws Exception {

        Path logFile = setupLogs("testComplexRecipeOnLocalPlugin");

        // Copy empty plugin to cache and use as local plugin
        final String plugin = "empty";
        final Path pluginPath = Path.of("src/test/resources").resolve(plugin);
        Path targetPath = cachePath
                .resolve("jenkins-plugin-modernizer-cli")
                .resolve(plugin)
                .resolve("sources");
        FileUtils.copyDirectory(pluginPath.toFile(), targetPath.toFile());
        Git.init().setDirectory(targetPath.toFile()).call().close();

        final String recipe = "UpgradeNextMajorParentVersion";

        try (GitHubServerContainer gitRemote = new GitHubServerContainer(wmRuntimeInfo, keysPath, plugin, "main")) {

            gitRemote.start();

            // Junit attachment with logs file for the plugin build
            System.out.printf("[[ATTACHMENT|%s]]%n", getMavenInvokerLog(plugin));
            System.out.printf("[[ATTACHMENT|%s]]%n", logFile.toAbsolutePath());

            Executor executor = buildExecutor();
            ExecutorRequest request = buildRequest(
                    "dry-run --recipe %s %s"
                            .formatted(recipe, getRunArgs(wmRuntimeInfo, Plugin.build(plugin, targetPath))),
                    logFile);
            ExecutorResult result = executor.execute(request);

            // Assert output
            assertAll(
                    () -> assertEquals(0, result.exitCode().orElseThrow()),
                    () -> assertTrue(Files.readAllLines(logFile).stream()
                            .anyMatch(line -> line.matches("(.*)Dry run mode. Changes were made on (.*)"))));
        }
    }

    @Test
    @Tag("Slow")
    public void testRecipeOnLocalPluginWithRunMode(WireMockRuntimeInfo wmRuntimeInfo) throws Exception {

        Path logFile = setupLogs("testRecipeOnLocalPluginWithRunMode");

        // Copy empty plugin to cache and use as local plugin
        final String plugin = "empty";
        final Path pluginPath = Path.of("src/test/resources").resolve(plugin);
        Path targetPath = cachePath
                .resolve("jenkins-plugin-modernizer-cli")
                .resolve(plugin)
                .resolve("sources");
        FileUtils.copyDirectory(pluginPath.toFile(), targetPath.toFile());
        Git.init().setDirectory(targetPath.toFile()).call().close();

        final String recipe = "AddCodeOwner";

        try (GitHubServerContainer gitRemote = new GitHubServerContainer(wmRuntimeInfo, keysPath, plugin, "main")) {

            gitRemote.start();

            // Junit attachment with logs file for the plugin build
            System.out.printf("[[ATTACHMENT|%s]]%n", getMavenInvokerLog(plugin));
            System.out.printf("[[ATTACHMENT|%s]]%n", logFile.toAbsolutePath());

            Executor executor = buildExecutor();
            ExecutorRequest request = buildRequest(
                    "run --recipe %s %s".formatted(recipe, getRunArgs(wmRuntimeInfo, Plugin.build(plugin, targetPath))),
                    logFile);
            ExecutorResult result = executor.execute(request);

            // Assert output
            assertAll(
                    () -> assertEquals(0, result.exitCode().orElseThrow()),
                    () -> assertTrue(
                            Files.readAllLines(logFile).stream()
                                    .anyMatch(line -> line.matches("(.*)Modified file: .github/CODEOWNERS(.*)")),
                            "Code owner file not modified on logs"),
                    () -> assertTrue(Files.readAllLines(logFile).stream()
                            .anyMatch(line -> line.matches("(.*)Dry run mode. Changes were made on (.*)"))));

            // Check that new file was created
            assertTrue(
                    Files.exists(targetPath.resolve(ArchetypeCommonFile.CODEOWNERS.getPath())),
                    "Code owner file was not created");
        }
    }

    @Test
    @Tag("Slow")
    public void testMultiModulePluginAddCodeOwner(WireMockRuntimeInfo wmRuntimeInfo) throws Exception {

        Path logFile = setupLogs("testMultiModulePluginAddCodeOwner");

        // Copy multi-module plugin to cache and use as local plugin
        final String plugin = "test-plugin";
        final Path multiModulePluginPath = Path.of("src/test/resources").resolve("multi-module-plugin");
        Path targetPath = cachePath
                .resolve("jenkins-plugin-modernizer-cli")
                .resolve(plugin)
                .resolve("sources");
        FileUtils.copyDirectory(multiModulePluginPath.toFile(), targetPath.toFile());
        Git.init().setDirectory(targetPath.toFile()).call().close();

        final String recipe = "AddCodeOwner";

        try (GitHubServerContainer gitRemote = new GitHubServerContainer(wmRuntimeInfo, keysPath, plugin, "main")) {

            gitRemote.start();

            // Junit attachment with logs file for the plugin build
            System.out.printf("[[ATTACHMENT|%s]]%n", getMavenInvokerLog(plugin));
            System.out.printf("[[ATTACHMENT|%s]]%n", logFile.toAbsolutePath());

            Executor executor = buildExecutor();
            ExecutorRequest request = buildRequest(
                    "run --recipe %s %s".formatted(recipe, getRunArgs(wmRuntimeInfo, Plugin.build(plugin, targetPath))),
                    logFile);
            ExecutorResult result = executor.execute(request);

            // Assert output
            assertAll(
                    () -> assertEquals(0, result.exitCode().orElseThrow()),
                    () -> assertTrue(
                            Files.readAllLines(logFile).stream()
                                    .anyMatch(line -> line.matches("(.*)Modified file: .github/CODEOWNERS(.*)")),
                            "Code owner file not modified on logs"),
                    () -> assertTrue(Files.readAllLines(logFile).stream()
                            .anyMatch(line -> line.matches("(.*)Dry run mode. Changes were made on (.*)"))));

            // Check that CODEOWNERS file was created at the repository root
            Path codeownersPath = targetPath.resolve(ArchetypeCommonFile.CODEOWNERS.getPath());
            assertTrue(Files.exists(codeownersPath), "Code owner file was not created at repository root");

            // Verify correct team name is used (plugin artifactId, not parent artifactId)
            List<String> codeownersLines = Files.readAllLines(codeownersPath);
            assertTrue(
                    codeownersLines.stream().anyMatch(line -> line.contains("@jenkinsci/test-plugin-developers")),
                    "CODEOWNERS file should contain correct team name based on plugin artifactId (test-plugin), not parent artifactId");
            assertFalse(
                    codeownersLines.stream()
                            .anyMatch(line -> line.contains("@jenkinsci/multi-module-parent-developers")),
                    "CODEOWNERS file should not contain parent artifactId in team name");
        }
    }

    /**
     * Test multi-module plugin with FetchMetadata recipe (requires compilation)
     * This verifies that multi-module plugins can be properly compiled and modernized
     */
    @Test
    @Tag("Slow")
    public void testMultiModulePluginFetchMetadata(WireMockRuntimeInfo wmRuntimeInfo) throws Exception {

        Path logFile = setupLogs("testMultiModulePluginFetchMetadata");

        // Copy multi-module plugin to cache and use as local plugin
        final String plugin = "test-plugin";
        final Path multiModulePluginPath = Path.of("src/test/resources").resolve("multi-module-plugin");
        Path targetPath = cachePath
                .resolve("jenkins-plugin-modernizer-cli")
                .resolve(plugin)
                .resolve("sources");
        FileUtils.copyDirectory(multiModulePluginPath.toFile(), targetPath.toFile());
        Git.init().setDirectory(targetPath.toFile()).call().close();

        final String recipe = "FetchMetadata";

        try (GitHubServerContainer gitRemote = new GitHubServerContainer(wmRuntimeInfo, keysPath, plugin, "main")) {

            gitRemote.start();

            // Junit attachment with logs file for the plugin build
            System.out.printf("[[ATTACHMENT|%s]]%n", getMavenInvokerLog(plugin));
            System.out.printf("[[ATTACHMENT|%s]]%n", logFile.toAbsolutePath());

            Executor executor = buildExecutor();
            ExecutorRequest request = buildRequest(
                    "run --recipe %s %s".formatted(recipe, getRunArgs(wmRuntimeInfo, Plugin.build(plugin, targetPath))),
                    logFile);
            ExecutorResult result = executor.execute(request);

            // Assert output - FetchMetadata requires compilation so it should complete successfully
            assertAll(
                    () -> assertEquals(
                            0, result.exitCode().orElseThrow(), "Build should succeed for multi-module plugin"),
                    () -> assertTrue(
                            Files.readAllLines(logFile).stream()
                                    .anyMatch(
                                            line -> line.matches("(.*)Multi-module project detected for plugin (.*)")),
                            "Multi-module detection message not found in logs"),
                    () -> assertTrue(
                            Files.readAllLines(logFile).stream()
                                    .anyMatch(line -> line.matches("(.*)Found Jenkins plugin module at:(.*)")),
                            "Plugin module detection message not found in logs"));

            // Verify metadata was collected from the plugin module (not parent)
            Path pluginMetadataPath = cachePath
                    .resolve("jenkins-plugin-modernizer-cli")
                    .resolve(plugin)
                    .resolve("plugin-metadata.json");
            assertTrue(
                    Files.exists(pluginMetadataPath), "Plugin metadata file should exist after FetchMetadata recipe");

            // Read and verify the metadata contains correct plugin name
            String metadataContent = Files.readString(pluginMetadataPath);
            assertTrue(
                    metadataContent.contains("\"pluginName\":\"Test Plugin\""),
                    "Metadata should contain correct plugin name from plugin module");
        }
    }

    @Test
    @Tag("CI")
    public void testSkipVerificationWithBrokenTestSource(WireMockRuntimeInfo wm) throws Exception {
        String plugin = "empty";
        Path sources = copyLocalPlugin(plugin);
        // Only the recipe invocation should see the broken test. Metadata collection can compile separately.
        Path pom = sources.resolve("pom.xml");
        Files.writeString(pom, Files.readString(pom).replace("</project>", """
                <build>
                  <testSourceDirectory>src/test/${rewrite.activeRecipes}</testSourceDirectory>
                </build>
                </project>"""));
        Path tests = Files.createDirectories(
                sources.resolve("src/test/io.jenkins.tools.pluginmodernizer.SetupSecurityScan"));
        Files.writeString(tests.resolve("Broken.java"), "class Broken extends MissingType {}");

        Path workflow = sources.resolve(ArchetypeCommonFile.WORKFLOW_SECURITY.getPath());
        assertFalse(Files.exists(workflow));
        runLegacyCommand(wm, plugin, sources, "dry-run --recipe SetupSecurityScan");
        assertTrue(Files.exists(workflow));
    }

    @Test
    @Tag("CI")
    public void testCompileWithoutJenkinsfile(WireMockRuntimeInfo wm) throws Exception {
        String plugin = "jenkins-1.5";
        Path sources = copyLocalPlugin(plugin);
        Path pom = sources.resolve("pom.xml");
        Files.writeString(pom, Files.readString(pom).replace("</project>", """
                <build>
                  <testSourceDirectory>src/test/${java.specification.version}</testSourceDirectory>
                  <testOutputDirectory>target/test-classes-${java.specification.version}</testOutputDirectory>
                </build>
                </project>"""));
        Path tests = Files.createDirectories(sources.resolve("src/test/1.8"));
        Files.writeString(tests.resolve("Legacy.java"), "class Legacy {}");

        Path log = runLegacyCommand(wm, plugin, sources, "build-metadata");
        assertTrue(Files.readString(log).contains("Found jenkins version 1.532.3 from pom which support Java 8"));
        assertTrue(Files.exists(sources.resolve("target/test-classes-1.8/Legacy.class")), Files.readString(log));
    }

    @Test
    @Tag("CI")
    public void testBuildMetadataWithLegacyLombok(WireMockRuntimeInfo wm) throws Exception {
        // Like jira-steps at fd1092d, this plugin needs a newer JDK than 8 but its Lombok fails on JDK 25.
        String plugin = "legacy-lombok";
        Path sources = copyLocalPlugin(plugin);
        Path cliLog = runLegacyCommand(wm, plugin, sources, "build-metadata");
        assertTrue(Files.readString(cliLog).contains("Quick build without tests legacy-lombok using with JDK 21"));

        Path log = getMavenInvokerLog(plugin);
        assertTrue(Files.readString(log).contains("com.sun.tools.javac.code.TypeTag :: UNKNOWN"), log.toString());
        assertTrue(
                Files.isRegularFile(sources.resolve("target/classes/io/jenkins/plugins/legacylombok/Example.class")));

        PluginMetadata metadata = JsonUtils.fromJson(
                cachePath
                        .resolve(Settings.CACHE_SUBDIR)
                        .resolve(plugin)
                        .resolve(CacheManager.PLUGIN_METADATA_CACHE_KEY),
                PluginMetadata.class);
        assertEquals("Legacy Lombok Plugin", metadata.getPluginName());
        assertEquals("2.479.3", metadata.getJenkinsVersion());
        assertTrue(metadata.getErrors().isEmpty());
    }

    @Test
    @Tag("CI")
    public void testDryRunWithLegacyLombok(WireMockRuntimeInfo wm) throws Exception {
        String plugin = "legacy-lombok";
        Path sources = copyLocalPlugin(plugin);

        runLegacyCommand(wm, plugin, sources, "dry-run --recipe SetupSecurityScan");

        assertTrue(Files.isRegularFile(sources.resolve(ArchetypeCommonFile.WORKFLOW_SECURITY.getPath())));
        assertTrue(
                Files.isRegularFile(sources.resolve("target/classes/io/jenkins/plugins/legacylombok/Example.class")));
    }

    private Path copyLocalPlugin(String plugin) throws Exception {
        Path sources = cachePath
                .resolve("jenkins-plugin-modernizer-cli")
                .resolve(plugin)
                .resolve("sources");
        FileUtils.copyDirectory(Path.of("src/test/resources", plugin).toFile(), sources.toFile());
        Git.init().setDirectory(sources.toFile()).call().close();
        return sources;
    }

    private Path runLegacyCommand(WireMockRuntimeInfo wm, String plugin, Path sources, String command)
            throws Exception {
        Path log = setupLogs(command.split(" ", 2)[0] + "-" + plugin);
        System.out.printf("[[ATTACHMENT|%s]]%n", getMavenInvokerLog(plugin));
        try (GitHubServerContainer remote = new GitHubServerContainer(wm, keysPath, plugin, "main")) {
            remote.start();
            String args = command + " " + getRunArgs(wm, Plugin.build(plugin, sources));
            assertEquals(
                    0,
                    buildExecutor().execute(buildRequest(args, log)).exitCode().orElseThrow(),
                    log.toString());
        }
        return log;
    }

    /**
     * Build the executor
     * @return the executor
     */
    private Executor buildExecutor() {
        return new ForkedMavenExecutor(getModernizerMavenHome());
    }

    /**
     * Build the request
     * @return the request
     */
    private ExecutorRequest buildRequest(String args, Path logFile) {
        String javaHomeEnv = System.getenv("JAVA_HOME");
        assertNotNull(javaHomeEnv, "JAVA_HOME is not set");
        Path javaHome = Path.of(javaHomeEnv);
        assertTrue(Files.exists(javaHome), "JAVA_HOME does not exist");

        Path pom = Path.of("pom-it.xml").toAbsolutePath();
        Path javaExecutable = javaHome.resolve("bin/java");
        LOG.debug("Using java executable: {}", javaExecutable);
        ExecutorRequest.Builder request = ExecutorRequest.mavenBuilder()
                .cwd(pom.getParent())
                .argument("-B")
                .argument("-ntp")
                .argument("-f")
                .argument(pom.toString())
                .argument("-Dexec.executable=" + javaExecutable)
                .argument("-Dtest.cliArgs=" + args)
                .argument("-Dtest.argLine=" + System.getProperty("test.argLine", ""));
        if (System.getProperty("set.changelist") != null) {
            request.argument("-Dset.changelist=true");
        }
        return request.argument("verify")
                .environmentVariable("JAVA_HOME", javaHome.toString())
                .stdOut(new LineOutputStream(line -> {
                    appendLine(logFile, line);
                    LOG.info(line);
                }))
                .stdErr(new LineOutputStream(line -> {
                    appendLine(logFile, line);
                    LOG.error(line);
                }))
                .build();
    }

    private static void appendLine(Path logFile, String line) {
        try {
            Files.writeString(logFile, line + System.lineSeparator(), StandardOpenOption.APPEND);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Generate a Ed25519 private key and save it
     * @param name The name of the key
     * @throws Exception If an error occurs
     */
    private Path generatePrivateKey(String name) throws Exception {
        KeyPairGenerator keyPairGenerator = KeyPairGenerator.getInstance("Ed25519", "BC");
        KeyPair pair = keyPairGenerator.generateKeyPair();
        PrivateKey privateKey = pair.getPrivate();
        File privateKeyFile = keysPath.resolve(name).toFile();
        try (FileWriter fileWriter = new FileWriter(privateKeyFile);
                JcaPEMWriter pemWriter = new JcaPEMWriter(fileWriter)) {
            pemWriter.writeObject(privateKey);
        }
        return privateKeyFile.toPath();
    }

    /**
     * Get the modernizer maven home
     * Keep in sync  with maven.version from the pom.xml
     * @return Use version from the target directory
     */
    private Path getModernizerMavenHome() {
        LOG.info("Maven version used: {}", Settings.getMavenVersion());
        return Path.of("target/apache-maven-%s".formatted(Settings.getMavenVersion()))
                .toAbsolutePath();
    }

    /**
     * Setup log file for a given test
     * @param test The test name
     * @throws Exception If an error occurs
     */
    private Path setupLogs(String test) throws Exception {
        Path logFile = logFolder.resolve("%s.txt".formatted(test));
        Files.deleteIfExists(logFile);
        Files.createFile(logFile);
        LOG.debug("Created log file: {}", logFile.toAbsolutePath());
        System.out.printf("[[ATTACHMENT|%s]]%n", logFile.toAbsolutePath());
        return logFile;
    }

    /**
     * Get the location of the maven invoker log for the given plugin
     * @param plugin The plugin
     * @return the path
     */
    private Path getMavenInvokerLog(String plugin) {
        return cachePath
                .resolve("jenkins-plugin-modernizer-cli")
                .resolve(Plugin.build(plugin).getLogFile());
    }

    /**
     * Get the URL arguments
     * @param wmRuntimeInfo The WireMock runtime info
     * @param plugin The plugin
     * @return the URL arguments
     */
    private String getRunArgs(WireMockRuntimeInfo wmRuntimeInfo, Plugin plugin) {

        String args = "";
        String mavenLocalRepo = System.getProperty("maven.repo.local");
        if (mavenLocalRepo != null) {
            args += "--maven-local-repo '%s' ".formatted(mavenLocalRepo);
        }
        if (plugin.isLocal()) {
            args += "--plugin-path '%s' ".formatted(plugin.getLocalRepository().toAbsolutePath());
        } else {
            args += "--plugins %s ".formatted(plugin.getName());
        }
        args += """
        --debug
        --maven-home '%s'
        --ssh-private-key '%s'
        --cache-path '%s'
        --github-api-url %s
        --jenkins-update-center %s
        --jenkins-plugin-info %s
        --plugin-health-score %s
        --jenkins-plugins-stats-installations-url %s
        --opt-out-plugins-url %s
        """.formatted(
                        getModernizerMavenHome(),
                        keysPath.resolve(plugin.getName()),
                        cachePath,
                        wmRuntimeInfo.getHttpBaseUrl() + "/api",
                        wmRuntimeInfo.getHttpBaseUrl() + "/update-center.json",
                        wmRuntimeInfo.getHttpBaseUrl() + "/plugin-versions.json",
                        wmRuntimeInfo.getHttpBaseUrl() + "/scores",
                        wmRuntimeInfo.getHttpBaseUrl() + "/jenkins-stats/svg/202406-plugins.csv",
                        wmRuntimeInfo.getHttpBaseUrl() + "/opt-out-plugins.json")
                .replaceAll("\\s+", " ");
        LOG.debug("Run args: {}", args);
        return args;
    }
}
