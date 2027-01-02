package io.jenkins.tools.pluginmodernizer.cli.command;

import io.jenkins.tools.pluginmodernizer.cli.VersionProvider;
import io.jenkins.tools.pluginmodernizer.cli.options.EnvOptions;
import io.jenkins.tools.pluginmodernizer.cli.options.GlobalOptions;
import io.jenkins.tools.pluginmodernizer.cli.options.PluginExclusionOptions;
import io.jenkins.tools.pluginmodernizer.cli.options.PluginLabelOptions;
import io.jenkins.tools.pluginmodernizer.cli.options.PluginOptions;
import io.jenkins.tools.pluginmodernizer.core.config.Config;
import io.jenkins.tools.pluginmodernizer.core.config.Settings;
import io.jenkins.tools.pluginmodernizer.core.impl.PluginModernizer;
import io.jenkins.tools.pluginmodernizer.core.model.ModernizerException;
import java.nio.file.Path;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import picocli.CommandLine;

/**
 * Run command
 */
@CommandLine.Command(
        name = "build-metadata",
        aliases = {"fetch-metadata"},
        mixinStandardHelpOptions = true,
        versionProvider = VersionProvider.class,
        description = "Build local metadata")
public class BuildMetadataCommand implements ICommand {

    /**
     * Logger
     */
    private static final Logger LOG = LoggerFactory.getLogger(BuildMetadataCommand.class);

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
     * Path to the authentication key in case of private repo
     */
    @CommandLine.Option(
            names = {"--ssh-private-key"},
            description = "Path to the authentication key for GitHub. Default to ~/.ssh/id_rsa")
    private Path sshPrivateKey = Settings.SSH_PRIVATE_KEY;

    /**
     * Global options for all commands
     */
    @CommandLine.Mixin
    private GlobalOptions options = GlobalOptions.getInstance();

    /**
     * Environment options
     */
    @CommandLine.Mixin
    private EnvOptions envOptions;

    @Override
    public Config setup(Config.Builder builder) {
        options.config(builder);
        envOptions.config(builder);
        if (pluginOptions == null) {
            pluginOptions = new PluginOptions();
        }
        pluginOptions.config(builder);
        pluginExclusionOptions.config(builder);
        pluginLabels.config(builder);
        return builder.withSshPrivateKey(sshPrivateKey)
                .withRecipe(Settings.FETCH_METADATA_RECIPE)
                .build();
    }

    @Override
    public Integer call() {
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
