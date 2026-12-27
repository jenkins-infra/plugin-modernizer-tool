package io.jenkins.tools.pluginmodernizer.cli.options;

import io.jenkins.tools.pluginmodernizer.core.config.Config;
import java.util.List;
import picocli.CommandLine;

/**
 * Plugin exclusion options, independent of the mutually exclusive plugin selection group.
 */
public final class PluginExclusionOptions implements IOption {

    /** Plugin short names to exclude from bulk processing. */
    @CommandLine.Option(
            names = {"--exclude-plugins"},
            split = ",",
            paramLabel = "<plugin-names>",
            description = "Plugin short names to exclude from bulk processing, separated by commas.")
    private List<String> excludedPlugins;

    @Override
    public void config(Config.Builder builder) {
        builder.withExcludedPlugins(
                excludedPlugins == null
                        ? List.of()
                        : excludedPlugins.stream()
                                .map(String::strip)
                                .filter(name -> !name.isEmpty())
                                .distinct()
                                .toList());
    }
}
