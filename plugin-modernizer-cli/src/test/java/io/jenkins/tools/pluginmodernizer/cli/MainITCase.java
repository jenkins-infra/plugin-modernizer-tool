package io.jenkins.tools.pluginmodernizer.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import io.quarkus.test.junit.main.LaunchResult;
import io.quarkus.test.junit.main.QuarkusMainIntegrationTest;
import io.quarkus.test.junit.main.QuarkusMainLauncher;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Tag;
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
}
