package io.jenkins.tools.pluginmodernizer.cli.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.jenkins.tools.pluginmodernizer.core.impl.PluginModernizer;
import io.jenkins.tools.pluginmodernizer.core.model.Plugin;
import io.jenkins.tools.pluginmodernizer.core.model.PluginStatus;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import picocli.CommandLine;

class StatusCommandTest {

    @Test
    void passesConcurrencyAndPrintsOrderedJson() {
        AtomicInteger capturedConcurrency = new AtomicInteger();
        AtomicBoolean capturedWithPrs = new AtomicBoolean();
        PluginModernizer stub = new PluginModernizer() {
            @Override
            public List<Plugin> getPlugins() {
                return List.of(Plugin.build("alpha"), Plugin.build("beta"));
            }

            @Override
            public List<PluginStatus> getStatuses(List<Plugin> plugins, boolean withPullRequests, int maxConcurrency) {
                capturedConcurrency.set(maxConcurrency);
                capturedWithPrs.set(withPullRequests);
                return List.of(okStatus("alpha"), okStatus("beta"));
            }
        };

        StatusCommand command = new StatusCommand() {
            @Override
            public PluginModernizer getModernizer() {
                return stub;
            }
        };

        StringWriter out = new StringWriter();
        CommandLine cmd = new CommandLine(command);
        cmd.setOut(new PrintWriter(out));

        int exitCode = cmd.execute("--plugins", "alpha,beta", "--json", "--concurrency", "3");

        assertEquals(0, exitCode);
        assertEquals(3, capturedConcurrency.get());
        assertTrue(capturedWithPrs.get());
        String json = out.toString();
        assertTrue(json.indexOf("\"name\":\"alpha\"") < json.indexOf("\"name\":\"beta\""), json);
    }

    @Test
    void summaryDisablesPullRequestsAndReturnsNonZeroOnPartialError() {
        AtomicBoolean capturedWithPrs = new AtomicBoolean(true);
        PluginModernizer stub = new PluginModernizer() {
            @Override
            public List<Plugin> getPlugins() {
                return List.of(Plugin.build("alpha"), Plugin.build("broken"));
            }

            @Override
            public List<PluginStatus> getStatuses(List<Plugin> plugins, boolean withPullRequests, int maxConcurrency) {
                capturedWithPrs.set(withPullRequests);
                return List.of(
                        okStatus("alpha"),
                        new PluginStatus(
                                "broken",
                                null,
                                null,
                                null,
                                null,
                                List.of(),
                                false,
                                false,
                                List.of(),
                                List.of("Plugin not found")));
            }
        };

        StatusCommand command = new StatusCommand() {
            @Override
            public PluginModernizer getModernizer() {
                return stub;
            }
        };

        int exitCode = new CommandLine(command).execute("--plugins", "alpha,broken", "--summary");

        assertEquals(1, exitCode);
        assertFalse(capturedWithPrs.get());
    }

    @Test
    void rejectsNonPositiveConcurrency() {
        StatusCommand command = new StatusCommand();
        StringWriter err = new StringWriter();
        CommandLine cmd = new CommandLine(command);
        cmd.setErr(new PrintWriter(err));

        int exitCode = cmd.execute("--plugins", "alpha", "--concurrency", "0");

        assertEquals(CommandLine.ExitCode.USAGE, exitCode);
        assertTrue(err.toString().contains("--concurrency"), err.toString());
    }

    private static PluginStatus okStatus(String name) {
        return new PluginStatus(
                name, name + "-plugin", "1.0.0", 100, 90.0, List.of(), false, false, List.of(), List.of());
    }
}
