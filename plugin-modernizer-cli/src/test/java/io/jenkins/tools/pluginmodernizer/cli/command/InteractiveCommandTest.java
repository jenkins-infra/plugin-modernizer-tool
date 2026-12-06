package io.jenkins.tools.pluginmodernizer.cli.command;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.jenkins.tools.pluginmodernizer.core.model.PluginStatus;
import io.jenkins.tools.pluginmodernizer.tui.PluginStatusInfo;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class InteractiveCommandTest {

    @Test
    void mapsStatusForTheTerminalUi() {
        Instant now = Instant.parse("2026-12-06T12:00:00Z");
        PluginStatus status = new PluginStatus(
                "login-theme",
                "login-theme-plugin",
                "1.2.3",
                10,
                60.0,
                List.of(new PluginStatus.HealthCategory(
                        "documentation",
                        40,
                        0.5,
                        List.of("No index.jelly.", "Other"),
                        List.of("Move the description https://www.jenkins.io/doc/"))),
                true,
                false,
                List.of(new PluginStatus.PullRequest(
                        7,
                        "Title",
                        null,
                        "https://example.org/7",
                        false,
                        "main",
                        now.minus(Duration.ofDays(2)),
                        false)),
                List.of());

        PluginStatusInfo info = InteractiveCommand.toInfo(status, now);

        assertEquals(List.of("deprecated"), info.flags());
        assertEquals(
                new PluginStatusInfo.Category("documentation", 40, "No index.jelly.", "https://www.jenkins.io/doc/"),
                info.categories().getFirst());
        assertEquals(
                new PluginStatusInfo.PullRequest(7, "Title", "?", "https://example.org/7", false, "2d", false),
                info.pullRequests().getFirst());
        assertEquals("https://plugin-health.jenkins.io/scores/login-theme", info.healthUrl());
        assertEquals("https://github.com/jenkinsci/login-theme-plugin", info.repositoryUrl());
    }
}
