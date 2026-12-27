package io.jenkins.tools.pluginmodernizer.cli.command;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import io.jenkins.tools.pluginmodernizer.cli.StatusReport;
import io.jenkins.tools.pluginmodernizer.cli.VersionProvider;
import io.jenkins.tools.pluginmodernizer.cli.options.EnvOptions;
import io.jenkins.tools.pluginmodernizer.cli.options.GitHubOptions;
import io.jenkins.tools.pluginmodernizer.cli.options.GlobalOptions;
import io.jenkins.tools.pluginmodernizer.cli.options.PluginLabelOptions;
import io.jenkins.tools.pluginmodernizer.cli.options.PluginOptions;
import io.jenkins.tools.pluginmodernizer.core.config.Config;
import io.jenkins.tools.pluginmodernizer.core.config.Settings;
import io.jenkins.tools.pluginmodernizer.core.impl.PluginModernizer;
import io.jenkins.tools.pluginmodernizer.core.model.ModernizerException;
import io.jenkins.tools.pluginmodernizer.core.model.Plugin;
import io.jenkins.tools.pluginmodernizer.core.model.PluginStatus;
import io.jenkins.tools.pluginmodernizer.core.utils.JsonUtils;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Stack;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.logging.Handler;
import java.util.logging.LogManager;
import org.jboss.logmanager.ExtHandler;
import org.jboss.logmanager.handlers.ConsoleHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import picocli.CommandLine;

/**
 * Show the health score and the open pull requests of plugins, without cloning or changing anything
 */
@CommandLine.Command(
        name = "status",
        mixinStandardHelpOptions = true,
        versionProvider = VersionProvider.class,
        preprocessor = StatusCommand.JsonOutput.class,
        description = "Show the health score and the open pull requests of plugins")
@SuppressFBWarnings(value = "CRLF_INJECTION_LOGS", justification = "report lines from trusted services")
public class StatusCommand implements ICommand {

    private static final Logger LOG = LoggerFactory.getLogger(StatusCommand.class);

    /**
     * Maximum number of plugin status lookups to run at once.
     */
    static final int STATUS_CONCURRENCY = 5;

    @CommandLine.Spec
    private CommandLine.Model.CommandSpec spec;

    @CommandLine.ArgGroup(exclusive = false, multiplicity = "1")
    private Selection selection;

    static class Selection {
        @CommandLine.ArgGroup(exclusive = false)
        PluginOptions plugins = new PluginOptions();

        @CommandLine.ArgGroup
        PluginLabelOptions labels = new PluginLabelOptions();
    }

    @CommandLine.Option(
            names = {"--json"},
            description = "Print the status as JSON.")
    private boolean json;

    @CommandLine.Option(
            names = {"--summary"},
            description = "Print one line per plugin, worst health score first, without the pull requests.")
    private boolean summary;

    @CommandLine.Mixin
    private GitHubOptions githubOptions;

    @CommandLine.Mixin
    private GlobalOptions options = GlobalOptions.getInstance();

    @CommandLine.Mixin
    private EnvOptions envOptions;

    @Override
    public Config setup(Config.Builder builder) {
        options.config(builder);
        envOptions.config(builder);
        githubOptions.config(builder);
        selection.plugins.config(builder);
        selection.labels.config(builder);
        return builder.withRecipe(Settings.FETCH_METADATA_RECIPE)
                .withDryRun(true)
                .build();
    }

    @Override
    public Integer call() {
        PluginModernizer modernizer = getModernizer();
        List<Plugin> plugins;
        try {
            plugins = modernizer.getPlugins();
        } catch (ModernizerException e) {
            LOG.error(e.getMessage());
            return 1;
        }

        List<PluginStatus> statuses = fetchStatuses(modernizer, plugins, !summary);
        if (json) {
            spec.commandLine().getOut().println(JsonUtils.toJson(statuses));
        } else if (summary) {
            StatusReport.summary(statuses).forEach(LOG::info);
        } else {
            Instant now = Instant.now();
            for (PluginStatus status : statuses) {
                StatusReport.lines(status, now).forEach(LOG::info);
            }
        }
        return statuses.stream().allMatch(status -> status.errors().isEmpty()) ? 0 : 1;
    }

    /**
     * Fetch plugin statuses using a bounded pool while retaining the input order.
     *
     * @param modernizer the service used to fetch each status
     * @param plugins the plugins to inspect
     * @param withPullRequests whether to include pull requests in the result
     * @return statuses in the same order as the plugins
     */
    static List<PluginStatus> fetchStatuses(
            PluginModernizer modernizer, List<Plugin> plugins, boolean withPullRequests) {
        if (plugins.isEmpty()) {
            return List.of();
        }

        // Prime the shared PluginService caches before starting concurrent lookups. The first
        // status lookup loads the update-center and installation-statistics datasets, whose
        // cache files must not be read while another worker is writing them.
        List<PluginStatus> statuses = new ArrayList<>(plugins.size());
        try {
            statuses.add(modernizer.getStatus(plugins.get(0), withPullRequests));
        } catch (RuntimeException e) {
            LOG.error("Failed to fetch status for plugin {}", plugins.get(0).getName(), e);
            statuses.add(failedStatus(plugins.get(0), e));
        }
        if (plugins.size() == 1) {
            return statuses;
        }

        int remainingPlugins = plugins.size() - 1;
        int concurrency = Math.min(STATUS_CONCURRENCY, remainingPlugins);
        ExecutorService executor = Executors.newFixedThreadPool(concurrency);
        try {
            List<Future<PluginStatus>> futures = new ArrayList<>(remainingPlugins);
            for (Plugin plugin : plugins.subList(1, plugins.size())) {
                futures.add(executor.submit(() -> modernizer.getStatus(plugin, withPullRequests)));
            }

            for (int i = 0; i < futures.size(); i++) {
                try {
                    statuses.add(futures.get(i).get());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new ModernizerException("Interrupted while fetching plugin statuses", e);
                } catch (ExecutionException e) {
                    Throwable cause = e.getCause();
                    Plugin plugin = plugins.get(i + 1);
                    LOG.error("Failed to fetch status for plugin {}", plugin.getName(), cause);
                    statuses.add(failedStatus(plugin, cause));
                }
            }
            return statuses;
        } finally {
            executor.shutdown();
            try {
                if (!executor.awaitTermination(1, TimeUnit.MINUTES)) {
                    executor.shutdownNow();
                }
            } catch (InterruptedException e) {
                executor.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }
    }

    /**
     * Turn an unexpected lookup failure into a plugin result so other results remain reportable.
     */
    private static PluginStatus failedStatus(Plugin plugin, Throwable failure) {
        String message = failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
        return new PluginStatus(
                plugin.getName(),
                null,
                null,
                null,
                null,
                List.of(),
                false,
                false,
                List.of(),
                List.of("Status lookup: " + message),
                List.of());
    }

    public static class JsonOutput implements CommandLine.IParameterPreprocessor {
        @Override
        public boolean preprocess(
                Stack<String> args,
                CommandLine.Model.CommandSpec commandSpec,
                CommandLine.Model.ArgSpec argSpec,
                Map<String, Object> info) {
            // Redirect before parsing because option converters can also log messages.
            if (args.stream().anyMatch(arg -> arg.equals("--json") || arg.equalsIgnoreCase("--json=true"))) {
                redirectConsoleLogs(LogManager.getLogManager().getLogger("").getHandlers());
            }
            return false;
        }

        private static void redirectConsoleLogs(Handler[] handlers) {
            for (Handler handler : handlers) {
                if (handler instanceof ConsoleHandler console) {
                    console.setTarget(ConsoleHandler.Target.SYSTEM_ERR);
                } else if (handler instanceof ExtHandler ext) {
                    redirectConsoleLogs(ext.getHandlers());
                }
            }
        }
    }
}
