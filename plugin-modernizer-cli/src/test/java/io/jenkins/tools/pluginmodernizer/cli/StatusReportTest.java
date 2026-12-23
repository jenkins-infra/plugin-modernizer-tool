package io.jenkins.tools.pluginmodernizer.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.jenkins.tools.pluginmodernizer.core.model.PluginStatus;
import io.jenkins.tools.pluginmodernizer.core.utils.JsonUtils;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class StatusReportTest {

    private static final Instant NOW = Instant.parse("2026-12-06T12:00:00Z");

    static PluginStatus status() {
        return new PluginStatus(
                "login-theme",
                "login-theme-plugin",
                "1.2.3",
                1234,
                87.5,
                List.of(
                        new PluginStatus.HealthCategory(
                                "documentation",
                                40,
                                0.5,
                                List.of("No index.jelly."),
                                List.of("Move the description https://www.jenkins.io/doc/")),
                        new PluginStatus.HealthCategory("security", 100, 1, List.of("No advisory."), List.of())),
                false,
                true,
                List.of(new PluginStatus.PullRequest(
                        42,
                        "Migrate to JUnit 5",
                        "bot",
                        "https://github.com/jenkinsci/login-theme-plugin/pull/42",
                        true,
                        "plugin-modernizer/migratetojunit5",
                        NOW.minus(Duration.ofDays(3)),
                        true)),
                List.of());
    }

    @Test
    void describesHealthAndPullRequests() {
        List<String> lines = StatusReport.lines(status(), NOW);

        assertEquals("login-theme 1.2.3", lines.get(0));
        assertTrue(lines.contains("  Repository     https://github.com/jenkinsci/login-theme-plugin"));
        assertTrue(lines.contains("  Installations  1,234"), lines::toString);
        assertTrue(lines.contains("  Flags          up for adoption"));
        assertTrue(lines.contains("  Health score   87.5/100  https://plugin-health.jenkins.io/scores/login-theme"));
        assertTrue(lines.contains("        No index.jelly."), "reasons of categories missing points");
        assertTrue(lines.contains("  Open pull requests  1 (1 from the modernizer)"));
        assertTrue(lines.contains("    ★ #42    [draft] Migrate to JUnit 5 · bot · 3d"), lines::toString);
    }

    @Test
    void reportsErrors() {
        PluginStatus status = new PluginStatus(
                "gone", null, null, null, null, List.of(), false, false, List.of(), List.of("Plugin not found"));
        assertEquals(List.of("gone", "  ! Plugin not found"), StatusReport.lines(status, NOW));
    }

    @Test
    void summarizesWorstScoreFirst() {
        PluginStatus missing = new PluginStatus(
                "gone", null, null, null, null, List.of(), false, false, List.of(), List.of("Plugin not found"));
        List<String> lines = StatusReport.summary(List.of(status(), missing));
        assertEquals(
                List.of(
                        "PLUGIN        SCORE  VERSION                        INSTALLS  TO IMPROVE",
                        "gone              ?  ?                                     ?  ! Plugin not found",
                        "login-theme    87.5  1.2.3                             1,234  documentation 40"),
                lines);
    }

    @Test
    void formatsAges() {
        assertEquals("?", StatusReport.age(null, NOW));
        assertEquals("5m", StatusReport.age(NOW.minus(Duration.ofMinutes(5)), NOW));
        assertEquals("5h", StatusReport.age(NOW.minus(Duration.ofHours(5)), NOW));
        assertEquals("45d", StatusReport.age(NOW.minus(Duration.ofDays(45)), NOW));
        assertEquals("4mo", StatusReport.age(NOW.minus(Duration.ofDays(130)), NOW));
        assertEquals("3y", StatusReport.age(NOW.minus(Duration.ofDays(1100)), NOW));
    }

    @Test
    void serializesToJson() {
        String json = JsonUtils.toJson(status());
        assertTrue(json.contains("\"createdAt\":\"2026-12-03T12:00:00Z\""), json);
        assertTrue(json.contains("\"healthScore\":87.5"), json);
    }
}
