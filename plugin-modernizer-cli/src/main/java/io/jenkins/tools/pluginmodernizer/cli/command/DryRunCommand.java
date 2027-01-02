package io.jenkins.tools.pluginmodernizer.cli.command;

import io.jenkins.tools.pluginmodernizer.cli.VersionProvider;
import io.jenkins.tools.pluginmodernizer.cli.converter.RecipeConverter;
import io.jenkins.tools.pluginmodernizer.cli.options.EnvOptions;
import io.jenkins.tools.pluginmodernizer.cli.options.GitHubOptions;
import io.jenkins.tools.pluginmodernizer.cli.options.GlobalOptions;
import io.jenkins.tools.pluginmodernizer.cli.options.PluginExclusionOptions;
import io.jenkins.tools.pluginmodernizer.cli.options.PluginLabelOptions;
import io.jenkins.tools.pluginmodernizer.cli.options.PluginOptions;
import io.jenkins.tools.pluginmodernizer.core.config.Config;
import io.jenkins.tools.pluginmodernizer.core.impl.PluginModernizer;
import io.jenkins.tools.pluginmodernizer.core.model.ModernizerException;
import io.jenkins.tools.pluginmodernizer.core.model.Recipe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import picocli.CommandLine;

/**
 * Dry Run command
 */
@CommandLine.Command(
        name = "dry-run",
        mixinStandardHelpOptions = true,
        versionProvider = VersionProvider.class,
        description = "Dry Run")
public class DryRunCommand implements ICommand {

    /**
     * Logger
     */
    private static final Logger LOG = LoggerFactory.getLogger(DryRunCommand.class);

    /**
     * Plugins options
     */
    @CommandLine.ArgGroup(exclusive = false)
    private PluginOptions pluginOptions;

    @CommandLine.Mixin
    private PluginLabelOptions pluginLabels;

    @CommandLine.Mixin
    private PluginExclusionOptions pluginExclusionOptions;

    /**
     * Recipe to be applied
     */
    @CommandLine.Option(
            names = {"-r", "--recipe"},
            required = true,
            description = "Recipe to be applied.",
            completionCandidates = RecipeConverter.class,
            converter = RecipeConverter.class)
    private Recipe recipe;

    /**
     * Skip modernization metadata
     */
    @CommandLine.Option(
            names = {"--skip-metadata"},
            description = "Disable collection and pushing of modernization metadata")
    private boolean skipMetadata;

    /**
     * Environment options
     */
    @CommandLine.Mixin
    private EnvOptions envOptions;

    /**
     * Global options for all commands
     */
    @CommandLine.Mixin
    private GlobalOptions options = GlobalOptions.getInstance();

    /**
     * GitHub options
     */
    @CommandLine.Mixin
    private GitHubOptions githubOptions;

    @Override
    public Config setup(Config.Builder builder) {
        options.config(builder);
        if (pluginOptions == null) {
            pluginOptions = new PluginOptions();
        }
        pluginOptions.config(builder);
        pluginExclusionOptions.config(builder);
        pluginLabels.config(builder);
        githubOptions.config(builder);
        envOptions.config(builder);
        return builder.withDryRun(true)
                .withRecipe(recipe)
                .withSkipMetadata(skipMetadata)
                .build();
    }

    @Override
    public Integer call() throws Exception {
        LOG.info("Run Plugin Modernizer in dry-run mode");
        PluginModernizer modernizer = getModernizer();
        try {
            modernizer.validate();
        } catch (ModernizerException e) {
            LOG.error("Validation error");
            LOG.error(e.getMessage());
            return 1;
        }
        return modernizer.startWithResult() ? 0 : 1;
    }
}
