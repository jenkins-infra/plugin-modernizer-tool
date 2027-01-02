package io.jenkins.tools.pluginmodernizer.cli.options;

import io.jenkins.tools.pluginmodernizer.cli.converter.PluginConverter;
import io.jenkins.tools.pluginmodernizer.cli.converter.PluginFileConverter;
import io.jenkins.tools.pluginmodernizer.cli.converter.PluginPathConverter;
import io.jenkins.tools.pluginmodernizer.core.config.Config;
import io.jenkins.tools.pluginmodernizer.core.model.ModernizerException;
import io.jenkins.tools.pluginmodernizer.core.model.Plugin;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import picocli.CommandLine;

/**
 * Plugin selection options.
 */
public final class PluginOptions implements IOption {

    /**
     * Logger
     */
    private static final Logger LOG = LoggerFactory.getLogger(PluginOptions.class);

    private final String defaultPluginPath;

    /**
     * Default constructor for Picocli.
     */
    public PluginOptions() {
        this(".");
    }

    /**
     * Package-private constructor for testing the fallback plugin directory.
     * @param defaultPluginPath Fallback directory path when no plugin source options are provided
     */
    PluginOptions(String defaultPluginPath) {
        this.defaultPluginPath = defaultPluginPath;
    }

    @CommandLine.Spec
    private CommandLine.Model.CommandSpec spec;

    /**
     * List of plugins from CLI
     */
    @CommandLine.Option(
            names = {"--plugins"},
            description = "List of Plugins to Modernize.",
            split = ",",
            converter = PluginConverter.class)
    private List<Plugin> plugins;

    /**
     * List of plugins from file
     */
    @CommandLine.Option(
            names = {"--plugin-file"},
            description = "Path to the file that contains a list of plugins.",
            converter = PluginFileConverter.class)
    private List<Plugin> pluginsFromFile;

    /**
     * Path to a local plugin
     */
    @CommandLine.Option(
            names = {"--plugin-path"},
            description = "Path to a local plugin directory.",
            converter = PluginPathConverter.class)
    private Plugin pluginPath;

    /**
     * Run the recipe on the N most-installed plugins according to Jenkins stats.
     * Mutually exclusive with --plugins, --plugin-file, and --plugin-path.
     */
    private int topPluginsCount = 0;

    /**
     * Set and validate the number of top plugins to process.
     * @param topPluginsCount Number of top plugins (must be non-negative)
     */
    @CommandLine.Option(
            names = {"--top-plugins"},
            description =
                    "Run the recipe on the N most-installed plugins according to Jenkins installation stats instead of an explicit list.",
            defaultValue = "0")
    public void setTopPluginsCount(int topPluginsCount) {
        if (topPluginsCount < 0) {
            throw new CommandLine.ParameterException(
                    spec != null ? spec.commandLine() : new CommandLine(this), "--top-plugins must be non-negative");
        }
        this.topPluginsCount = topPluginsCount;
    }

    /**
     * Plugins of a maintainer, from the developers listed in the update center
     */
    @CommandLine.Option(
            names = {"--maintained-by"},
            arity = "0..1",
            fallbackValue = "",
            paramLabel = "<jenkins-id>",
            description =
                    "Process the plugins of a maintainer. With a Jenkins account ID, or PLUGIN_MODERNIZER_MAINTAINER, the plugins listing it as developer in the update center. Otherwise the plugins whose repository the user of the GitHub token can push to.")
    private String maintainedBy;

    @Override
    public void config(Config.Builder builder) {
        int selectedSources = 0;
        selectedSources += plugins != null && !plugins.isEmpty() ? 1 : 0;
        selectedSources += pluginsFromFile != null && !pluginsFromFile.isEmpty() ? 1 : 0;
        selectedSources += pluginPath != null ? 1 : 0;
        selectedSources += topPluginsCount > 0 ? 1 : 0;
        selectedSources += maintainedBy != null ? 1 : 0;
        if (selectedSources > 1) {
            throw new ModernizerException(
                    "--plugins, --plugin-file, --plugin-path, --top-plugins and --maintained-by are mutually exclusive");
        }
        if (maintainedBy != null) {
            builder.withMaintainedPlugins(true).withPlugins(List.of());
            if (!maintainedBy.isBlank()) {
                builder.withMaintainer(maintainedBy.strip());
            }
            return;
        }
        if (topPluginsCount <= 0) {
            List<Plugin> effectivePlugins = getEffectivePlugins();
            builder.withPlugins(effectivePlugins);
            effectivePlugins.stream().filter(Plugin::isLocal).findFirst().ifPresent(localPlugin -> {
                LOG.info("Running in dry-run because of local plugin: {}", localPlugin);
                builder.withDryRun(true);
            });
        }
        builder.withTopPluginsCount(topPluginsCount);
    }

    /**
     * Get effective plugins
     * @return List of plugins from CLI and/or file
     */
    private List<Plugin> getEffectivePlugins() {
        List<Plugin> effectivePlugins = Stream.concat(
                        Stream.ofNullable(pluginPath),
                        Stream.of(plugins, pluginsFromFile)
                                .filter(Objects::nonNull)
                                .flatMap(List::stream))
                .filter(Objects::nonNull)
                .toList();

        if (effectivePlugins.isEmpty()) {
            if (plugins != null || pluginsFromFile != null) {
                throw new ModernizerException("No plugins specified by --plugins or --plugin-file");
            }
            try {
                return List.of(new PluginPathConverter().convert(defaultPluginPath));
            } catch (Exception e) {
                throw new ModernizerException("Current directory doesn't seem to contains a plugin", e);
            }
        }
        return effectivePlugins;
    }
}
