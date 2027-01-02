package io.jenkins.tools.pluginmodernizer.core.utils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import io.jenkins.tools.pluginmodernizer.core.model.ModernizerException;
import java.net.URI;
import java.net.URL;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;

@Execution(ExecutionMode.SAME_THREAD)
@WireMockTest
public class CSVUtilsTest {

    @Test
    public void parseStatsSkipsHeaderAndParsesValidRows() {
        String csv = "\"plugin\",\"installations\"\n\"git\",\"1000\"\n\"credentials\",\"500\"";
        Map<String, Integer> stats = CSVUtils.parseStats(csv);
        assertEquals(Map.of("git", 1000, "credentials", 500), stats);
    }

    @Test
    public void parseStatsHandlesCrLfLineEndings() {
        String csv = "plugin,installations\r\ngit,1000\r\ncredentials,500\r\n";
        Map<String, Integer> stats = CSVUtils.parseStats(csv);
        assertEquals(Map.of("git", 1000, "credentials", 500), stats);
    }

    @Test
    public void parseStatsSkipsMalformedAndNonNumericRows() {
        String csv = String.join(
                "\n",
                "\"plugin\",\"installations\"",
                "\"git\",\"1000\"",
                "\"broken-count\",\"not-a-number\"",
                "\"empty-count\",\"\"",
                "\"\",\"42\"",
                "single-column-line",
                "too,many,columns",
                "\"workflow-cps\",\"2500\"");
        Map<String, Integer> stats = CSVUtils.parseStats(csv);
        assertEquals(Map.of("git", 1000, "workflow-cps", 2500), stats);
    }

    @Test
    public void parseStatsSkipsNegativeInstallationCounts() {
        String csv = "plugin,installations\ngit,1000\nmailer,-50\ncredentials,0\n";
        Map<String, Integer> stats = CSVUtils.parseStats(csv);
        assertEquals(Map.of("git", 1000, "credentials", 0), stats);
    }

    @Test
    public void parseStatsHandlesNullAndBlankInput() {
        assertTrue(CSVUtils.parseStats(null).isEmpty());
        assertTrue(CSVUtils.parseStats("").isEmpty());
        assertTrue(CSVUtils.parseStats("   \r\n  ").isEmpty());
    }

    @Test
    public void fromUrlFetchesCsvData(WireMockRuntimeInfo wmRuntimeInfo) throws Exception {
        WireMock wireMock = wmRuntimeInfo.getWireMock();
        String body = "\"plugin\",\"installations\"\n\"git\",\"1000\"";
        wireMock.register(WireMock.get(WireMock.urlEqualTo("/stats.csv")).willReturn(WireMock.ok(body)));

        URL url = URI.create(wmRuntimeInfo.getHttpBaseUrl() + "/stats.csv").toURL();
        assertEquals(body, CSVUtils.fromUrl(url));
    }

    @Test
    public void fromUrlThrowsOnNon200Status(WireMockRuntimeInfo wmRuntimeInfo) throws Exception {
        WireMock wireMock = wmRuntimeInfo.getWireMock();
        wireMock.register(WireMock.get(WireMock.urlEqualTo("/missing.csv")).willReturn(WireMock.notFound()));

        URL url = URI.create(wmRuntimeInfo.getHttpBaseUrl() + "/missing.csv").toURL();
        assertThrows(ModernizerException.class, () -> CSVUtils.fromUrl(url));
    }

    @Test
    public void fromUrlRestoresInterruptFlagWhenInterrupted(WireMockRuntimeInfo wmRuntimeInfo) throws Exception {
        WireMock wireMock = wmRuntimeInfo.getWireMock();
        wireMock.register(WireMock.get(WireMock.urlEqualTo("/slow.csv"))
                .willReturn(WireMock.ok("data").withFixedDelay(1000)));

        URL url = URI.create(wmRuntimeInfo.getHttpBaseUrl() + "/slow.csv").toURL();
        try {
            Thread.currentThread().interrupt();
            assertThrows(ModernizerException.class, () -> CSVUtils.fromUrl(url));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    public void fromUrlThrowsOnIOException(WireMockRuntimeInfo wmRuntimeInfo) throws Exception {
        WireMock wireMock = wmRuntimeInfo.getWireMock();
        wireMock.register(WireMock.get(WireMock.urlEqualTo("/fault.csv"))
                .willReturn(WireMock.aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));

        URL url = URI.create(wmRuntimeInfo.getHttpBaseUrl() + "/fault.csv").toURL();
        assertThrows(ModernizerException.class, () -> CSVUtils.fromUrl(url));
    }

    @Test
    @SuppressWarnings("deprecation")
    public void fromUrlThrowsOnInvalidUriSyntax() throws Exception {
        URL url = new URL("http://example.com/invalid path");
        assertThrows(ModernizerException.class, () -> CSVUtils.fromUrl(url));
    }
}
