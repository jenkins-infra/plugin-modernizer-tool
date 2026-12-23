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
        description = "Show the health score and the open pull requests of plugins")
@SuppressFBWarnings(value = "CRLF_INJECTION_LOGS", justification = "report lines from trusted services")
public class StatusCommand implements ICommand {

    private static final Logger LOG = LoggerFactory.getLogger(StatusCommand.class);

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
        List<PluginStatus> statuses = new ArrayList<>();
        for (Plugin plugin : plugins) {
            statuses.add(modernizer.getStatus(plugin, !summary));
        }
        if (json) {
            LOG.info(JsonUtils.toJson(statuses));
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
}
