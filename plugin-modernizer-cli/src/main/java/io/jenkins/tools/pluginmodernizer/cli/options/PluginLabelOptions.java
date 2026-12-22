package io.jenkins.tools.pluginmodernizer.cli.options;

import io.jenkins.tools.pluginmodernizer.core.config.Config;
import java.util.List;
import picocli.CommandLine;

public final class PluginLabelOptions implements IOption {
    @CommandLine.Option(
            names = {"--label"},
            split = ",",
            paramLabel = "<label>",
            description =
                    "Keep only the plugins with one of these labels in the update center, like api-plugin. The labels come from the topics of the repositories.")
    private List<String> labels;

    @Override
    public void config(Config.Builder builder) {
        builder.withPluginLabels(
                labels == null ? List.of() : labels.stream().map(String::strip).toList());
    }
}
