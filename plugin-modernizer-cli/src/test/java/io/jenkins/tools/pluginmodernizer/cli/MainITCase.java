package io.jenkins.tools.pluginmodernizer.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import com.google.gson.JsonParser;
import io.quarkus.test.junit.main.LaunchResult;
import io.quarkus.test.junit.main.QuarkusMainIntegrationTest;
import io.quarkus.test.junit.main.QuarkusMainLauncher;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Same checks as {@link MainTest} against the packaged application, the uber-jar or the native executable
 * when built with {@code -Dnative}.
 */
@Tag("Always")
@QuarkusMainIntegrationTest
@WireMockTest
public class MainITCase extends MainTest {

    @ParameterizedTest
    @CsvSource({
        "dry-run --recipe=AddCodeOwner, 503, 1, Received response code: 503",
        "dry-run --recipe=AddCodeOwner, 200, 0, not found in update center",
        "run --recipe=AddCodeOwner --skip-metadata, 503, 1, Received response code: 503",
        "run --recipe=AddCodeOwner --skip-metadata, 200, 0, not found in update center",
        "build-metadata, 503, 1, Received response code: 503",
        "build-metadata, 200, 0, not found in update center"
    })
    void exitCode(
            String command,
            int status,
            int exitCode,
            String message,
            QuarkusMainLauncher launcher,
            WireMockRuntimeInfo server,
            @TempDir Path cache) {
        WireMock wireMock = server.getWireMock();
        wireMock.register(
                WireMock.get("/api/user").willReturn(WireMock.okJson("{\"login\":\"fake-owner\",\"type\":\"User\"}")));
        wireMock.register(WireMock.get("/versions").willReturn(WireMock.okJson("{\"plugins\":{}}")));
        wireMock.register(WireMock.get("/updates")
                .willReturn(WireMock.okJson("{\"plugins\":{}}").withStatus(status)));

        String url = server.getHttpBaseUrl();
        List<String> args = new ArrayList<>(List.of(command.split(" ")));
        args.addAll(List.of(
                "--debug",
                "--plugins=empty",
                "--cache-path=" + cache,
                "--github-api-url=" + url + "/api",
                "--jenkins-plugin-info=" + url + "/versions",
                "--jenkins-update-center=" + url + "/updates"));
        LaunchResult result = launcher.launch(args.toArray(String[]::new));

        String output = result.getOutput() + result.getErrorOutput();
        assertTrue(output.contains(message), output);
        assertEquals(exitCode, result.exitCode(), output);
    }

    @ParameterizedTest
    @CsvSource({
        "--top-plugins=1 --json, true, 0, Resolving top 1",
        "--plugins=script-security --label=api-plugin --json, true, 0, have the label api-plugin",
        "--top-plugins=1 --json --debug, true, 0, Fetching data from:",
        "--plugins=script-security --json, true, 0, ''",
        "--plugins=script-security --json, true, 1, ''",
        "--plugin-path=LOCAL --json, true, 0, Found single-module plugin",
        "--top-plugins=1 --json=true, true, 0, Resolving top 1",
        "--top-plugins=1 --json=false, false, 0, Resolving top 1",
        "--top-plugins=1, false, 0, Resolving top 1"
    })
    void statusOutput(
            String options, boolean json, int exitCode, String message, WireMockRuntimeInfo server, @TempDir Path cache)
            throws Exception {
        var wireMock = server.getWireMock();
        wireMock.register(WireMock.get("/updates").willReturn(WireMock.okJson("""
                        {"plugins":{"script-security":{"name":"script-security","version":"1.0","scm":"https://github.com/jenkinsci/script-security-plugin","labels":["api-plugin"]}},"deprecations":{}}
                        """)));
        wireMock.register(WireMock.get("/installations").willReturn(WireMock.ok("script-security,123")));
        wireMock.register(
                WireMock.get("/scores").willReturn(WireMock.okJson("""
                        {"plugins":{"script-security":{"value":100,"details":{}}}}
                        """).withStatus(exitCode == 0 ? 200 : 503)));
        String url = server.getHttpBaseUrl();
        var args = new ArrayList<>(List.of(
                "status",
                "--summary",
                "--cache-path=" + cache,
                "--jenkins-update-center=" + url + "/updates",
                "--jenkins-plugins-stats-installations-url=" + url + "/installations",
                "--plugin-health-score=" + url + "/scores"));
        for (String option : options.split(" ")) {
            if (option.equals("--plugin-path=LOCAL")) {
                Path plugin = Files.createDirectory(cache.resolve("plugin"));
                Files.writeString(plugin.resolve("pom.xml"), """
                        <project>
                          <modelVersion>4.0.0</modelVersion>
                          <groupId>org.jenkins-ci.plugins</groupId>
                          <artifactId>script-security</artifactId>
                          <packaging>hpi</packaging>
                          <version>1.0</version>
                        </project>
                        """);
                args.add("--plugin-path=" + plugin);
            } else {
                args.add(option);
            }
        }
        ProcessResult result = launchStatus(cache, args.toArray(String[]::new));

        assertEquals(exitCode, result.exitCode(), result.output() + result.errorOutput());
        if (json) {
            var report = JsonParser.parseString(result.output()).getAsJsonArray();
            assertEquals(1, report.size());
            assertEquals(
                    "script-security",
                    report.get(0).getAsJsonObject().get("name").getAsString());
            assertEquals(
                    exitCode == 0,
                    report.get(0).getAsJsonObject().getAsJsonArray("errors").isEmpty());
            assertTrue(
                    message.isEmpty()
                            ? result.errorOutput().isBlank()
                            : result.errorOutput().contains(message),
                    result.errorOutput());
        } else {
            assertTrue(result.output().contains("PLUGIN"), result.output());
            assertTrue(result.output().contains(message), result.output());
            assertTrue(result.errorOutput().isBlank(), result.errorOutput());
        }
    }

    @Test
    void statusSelectionFailure(WireMockRuntimeInfo server, @TempDir Path cache) throws Exception {
        server.getWireMock()
                .register(WireMock.get("/installations")
                        .willReturn(WireMock.aResponse().withStatus(503)));
        ProcessResult result = launchStatus(
                cache,
                "status",
                "--top-plugins=1",
                "--json",
                "--summary",
                "--cache-path=" + cache,
                "--jenkins-plugins-stats-installations-url=" + server.getHttpBaseUrl() + "/installations");

        assertEquals(1, result.exitCode());
        assertTrue(result.output().isBlank(), result.output());
        assertTrue(result.errorOutput().contains("Received response code: 503"), result.errorOutput());
    }

    @Test
    void statusHelp(@TempDir Path cache) throws Exception {
        ProcessResult result = launchStatus(cache, "status", "--json", "--help");
        assertTrue(result.output().contains("Usage:"), result.output());
        assertTrue(result.errorOutput().isBlank(), result.errorOutput());
    }

    private record ProcessResult(int exitCode, String output, String errorOutput) {}

    private static ProcessResult launchStatus(Path cache, String... args) throws Exception {
        // Run the packaged application without startup logging added by the Quarkus integration-test launcher.
        Path target = Path.of("target");
        var artifact = new Properties();
        try (var input = Files.newInputStream(target.resolve("quarkus-artifact.properties"))) {
            artifact.load(input);
        }
        var command = new ArrayList<String>();
        if ("jar".equals(artifact.getProperty("type"))) {
            command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
            command.add("-jar");
        }
        command.add(
                target.resolve(artifact.getProperty("path")).toAbsolutePath().toString());
        command.addAll(List.of(args));
        Path output = cache.resolve("stdout");
        Path error = cache.resolve("stderr");
        Process process = new ProcessBuilder(command)
                .redirectOutput(output.toFile())
                .redirectError(error.toFile())
                .start();
        try {
            assertTrue(process.waitFor(60, TimeUnit.SECONDS), "Status command did not finish");
            return new ProcessResult(process.exitValue(), Files.readString(output), Files.readString(error));
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }
}
