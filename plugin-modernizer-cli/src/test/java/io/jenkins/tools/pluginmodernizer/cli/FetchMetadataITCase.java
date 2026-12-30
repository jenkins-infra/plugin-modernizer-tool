package io.jenkins.tools.pluginmodernizer.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import io.jenkins.tools.pluginmodernizer.core.config.Settings;
import io.jenkins.tools.pluginmodernizer.core.extractor.PluginMetadata;
import io.jenkins.tools.pluginmodernizer.core.impl.CacheManager;
import io.jenkins.tools.pluginmodernizer.core.model.Plugin;
import io.jenkins.tools.pluginmodernizer.core.utils.JsonUtils;
import io.quarkus.test.junit.main.LaunchResult;
import io.quarkus.test.junit.main.QuarkusMainIntegrationTest;
import io.quarkus.test.junit.main.QuarkusMainLauncher;
import java.nio.file.Files;
import java.nio.file.Path;
import org.apache.commons.io.FileUtils;
import org.eclipse.jgit.api.Git;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

@Tag("CI")
@QuarkusMainIntegrationTest
@WireMockTest
class FetchMetadataITCase {

    @Test
    void metadataWithLegacyLombok(QuarkusMainLauncher launcher, WireMockRuntimeInfo server, @TempDir Path cache)
            throws Exception {
        // Like jira-steps at fd1092d, the plugin cannot build on Java 8 and its Lombok processor fails on JDK 25.
        String plugin = "legacy-lombok";
        Path sources = cache.resolve(plugin);
        FileUtils.copyDirectory(Path.of("src/test/resources", plugin).toFile(), sources.toFile());
        Git.init().setDirectory(sources.toFile()).call().close();

        WireMock wireMock = server.getWireMock();
        wireMock.register(
                WireMock.get("/api/user").willReturn(WireMock.okJson("{\"login\":\"fake-owner\",\"type\":\"User\"}")));
        wireMock.register(WireMock.get("/versions").willReturn(WireMock.okJson("{\"plugins\":{}}")));
        wireMock.register(WireMock.get("/updates").willReturn(WireMock.okJson("{\"plugins\":{},\"deprecations\":{}}")));
        wireMock.register(WireMock.get("/scores").willReturn(WireMock.okJson("{\"plugins\":{}}")));
        wireMock.register(WireMock.get("/installations").willReturn(WireMock.ok("legacy-lombok,1")));

        String url = server.getHttpBaseUrl();
        LaunchResult result = launcher.launch(
                "build-metadata",
                "--plugin-path=" + sources,
                "--cache-path=" + cache,
                "--maven-local-repo="
                        + System.getProperty("maven.repo.local", Settings.DEFAULT_MAVEN_LOCAL_REPO.toString()),
                "--github-api-url=" + url + "/api",
                "--jenkins-plugin-info=" + url + "/versions",
                "--jenkins-update-center=" + url + "/updates",
                "--plugin-health-score=" + url + "/scores",
                "--jenkins-plugins-stats-installations-url=" + url + "/installations");

        assertEquals(0, result.exitCode(), result.getOutput() + result.getErrorOutput());
        Path cachePath = cache.resolve(Settings.CACHE_SUBDIR);
        String log = Files.readString(cachePath.resolve(Plugin.build(plugin).getLogFile()));
        assertTrue(log.contains("com.sun.tools.javac.code.TypeTag :: UNKNOWN"), log);
        assertTrue(
                Files.isRegularFile(sources.resolve("target/classes/io/jenkins/plugins/legacylombok/Example.class")));

        PluginMetadata metadata = JsonUtils.fromJson(
                cachePath.resolve(plugin).resolve(CacheManager.PLUGIN_METADATA_CACHE_KEY), PluginMetadata.class);
        assertEquals("Legacy Lombok Plugin", metadata.getPluginName());
        assertEquals("2.479.3", metadata.getJenkinsVersion());
        assertTrue(metadata.getErrors().isEmpty());
    }
}
