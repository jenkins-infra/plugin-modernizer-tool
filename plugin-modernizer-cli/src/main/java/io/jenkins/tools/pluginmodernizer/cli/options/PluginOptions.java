package io.jenkins.tools.pluginmodernizer.cli.options;

import io.jenkins.tools.pluginmodernizer.cli.converter.PluginConverter;
import io.jenkins.tools.pluginmodernizer.cli.converter.PluginFileConverter;
import io.jenkins.tools.pluginmodernizer.cli.converter.PluginPathConverter;
import io.jenkins.tools.pluginmodernizer.core.config.Config;
import io.jenkins.tools.pluginmodernizer.core.model.ModernizerException;
import io.jenkins.tools.pluginmodernizer.core.model.Plugin;
import java.util.List;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import picocli.CommandLine;

/**
 * Plugin option that are mutually exclusive.
 */
public final class PluginOptions implements IOption {

    /**
     * Logger
     */
    private static final Logger LOG = LoggerFactory.getLogger(PluginOptions.class);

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
    @CommandLine.Option(
            names = {"--top-plugins"},
            description =
                    "Run the recipe on the N most-installed plugins according to Jenkins installation stats instead of an explicit list.",
            defaultValue = "0")
    private int topPluginsCount = 0;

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

    /**
     * Keep only the plugins with one of these labels
     */
    @CommandLine.Option(
            names = {"--label"},
            split = ",",
            paramLabel = "<label>",
            description =
                    "Keep only the plugins with one of these labels in the update center, like api-plugin. The labels come from the topics of the repositories.")
    private List<String> labels;

    /**
     * Default path used when no plugin option is provided
     */
    private final String defaultPluginPath;

    /**
     * Default constructor used by Picocli.
     */
    public PluginOptions() {
        this(".");
    }

    /**
     * Package-private constructor for testing the fallback plugin path.
     * @param defaultPluginPath Default path used when no plugin option is provided
     */
    PluginOptions(String defaultPluginPath) {
        this.defaultPluginPath = defaultPluginPath;
    }

    @Override
    public void config(Config.Builder builder) {
        if (topPluginsCount < 0) {
            throw new ModernizerException("--top-plugins must be non-negative");
        }
        builder.withPluginLabels(
                labels == null ? List.of() : labels.stream().map(String::strip).toList());
        if (maintainedBy != null) {
            if (topPluginsCount > 0
                    || (plugins != null && !plugins.isEmpty())
                    || (pluginsFromFile != null && !pluginsFromFile.isEmpty())
                    || pluginPath != null) {
                throw new ModernizerException(
                        "--maintained-by cannot be combined with --plugins, --plugin-file, --plugin-path or --top-plugins");
            }
            builder.withMaintainedPlugins(true).withPlugins(List.of());
            if (!maintainedBy.isBlank()) {
                builder.withMaintainer(maintainedBy.strip());
            }
            return;
        }
        if (topPluginsCount > 0
                && ((plugins != null && !plugins.isEmpty())
                        || (pluginsFromFile != null && !pluginsFromFile.isEmpty())
                        || pluginPath != null)) {
            throw new ModernizerException(
                    "--top-plugins cannot be combined with --plugins, --plugin-file, or --plugin-path");
        }
        if (topPluginsCount <= 0) {
            List<Plugin> effectivePlugins = getEffectivePlugins();
            builder.withPlugins(effectivePlugins);
            effectivePlugins.stream()
                    .filter(Plugin::isLocal)
                    .findFirst()
                    .ifPresent(localPlugin -> {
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
        if (plugins == null) {
            plugins = List.of();
        }
        if (pluginsFromFile == null) {
            pluginsFromFile = List.of();
        }
        List<Plugin> effectivePlugins = Stream.concat(
                        pluginPath != null ? Stream.of(pluginPath) : Stream.empty(),
                        Stream.concat(plugins.stream(), pluginsFromFile.stream()))
                .toList();

        // Use current folder as plugin if no plugin is provided
        if (effectivePlugins.isEmpty()) {
            try {
                return List.of(new PluginPathConverter().convert(defaultPluginPath));
            } catch (Exception e) {
                throw new ModernizerException("Current directory doesn't seem to contains a plugin", e);
            }
        }
        return effectivePlugins;
    }
}
