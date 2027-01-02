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
import java.util.List;
import java.util.Map;
import java.util.Stack;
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

    @CommandLine.Option(
            names = {"--concurrency"},
            defaultValue = "" + PluginModernizer.DEFAULT_STATUS_CONCURRENCY,
            description = "Maximum number of concurrent plugin status lookups (default: ${DEFAULT-VALUE}).")
    private int concurrency = PluginModernizer.DEFAULT_STATUS_CONCURRENCY;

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
        if (concurrency < 1) {
            throw new CommandLine.ParameterException(
                    spec.commandLine(), "Invalid value for option '--concurrency': must be at least 1");
        }
        PluginModernizer modernizer = getModernizer();
        List<Plugin> plugins;
        try {
            plugins = modernizer.getPlugins();
        } catch (ModernizerException e) {
            LOG.error(e.getMessage());
            return 1;
        }
        List<PluginStatus> statuses = modernizer.getStatuses(plugins, !summary, concurrency);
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
