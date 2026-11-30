package io.jenkins.tools.pluginmodernizer.cli.command;

import io.jenkins.tools.pluginmodernizer.cli.VersionProvider;
import io.jenkins.tools.pluginmodernizer.cli.converter.PluginConverter;
import io.jenkins.tools.pluginmodernizer.cli.converter.PluginPathConverter;
import io.jenkins.tools.pluginmodernizer.cli.options.EnvOptions;
import io.jenkins.tools.pluginmodernizer.cli.options.GlobalOptions;
import io.jenkins.tools.pluginmodernizer.core.config.Config;
import io.jenkins.tools.pluginmodernizer.core.config.Settings;
import io.jenkins.tools.pluginmodernizer.core.impl.PluginModernizer;
import io.jenkins.tools.pluginmodernizer.core.model.ModernizerException;
import io.jenkins.tools.pluginmodernizer.core.model.Plugin;
import io.jenkins.tools.pluginmodernizer.tui.InteractiveApp;
import io.jenkins.tools.pluginmodernizer.tui.Selection;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import picocli.CommandLine;

/**
 * Prompt for the action to run in a terminal UI, then run it like the matching command
 */
@CommandLine.Command(
        name = "interactive",
        mixinStandardHelpOptions = true,
        versionProvider = VersionProvider.class,
        description = "Start the interactive terminal UI (experimental)")
public class InteractiveCommand implements ICommand {

    private static final Logger LOG = LoggerFactory.getLogger(InteractiveCommand.class);

    @CommandLine.Option(
            names = {"--ssh-private-key"},
            description = "Path to the authentication key for GitHub. Default to ~/.ssh/id_rsa")
    private Path sshPrivateKey = Settings.SSH_PRIVATE_KEY;

    @CommandLine.Mixin
    private GlobalOptions options = GlobalOptions.getInstance();

    @CommandLine.Mixin
    private EnvOptions envOptions;

    private Selection selection;

    @Override
    public Config setup(Config.Builder builder) {
        options.config(builder);
        envOptions.config(builder);
        Plugin plugin = toPlugin(selection.plugin());
        if (plugin.isLocal()) {
            builder.withDryRun(true);
        }
        return switch (selection.action()) {
            case FETCH_METADATA ->
                builder.withPlugins(List.of(plugin))
                        .withSshPrivateKey(sshPrivateKey)
                        .withRecipe(Settings.FETCH_METADATA_RECIPE)
                        .build();
        };
    }

    @Override
    public Integer call() throws Exception {
        Optional<Selection> chosen = new InteractiveApp().prompt();
        if (chosen.isEmpty()) {
            return 0;
        }
        selection = chosen.get();
        PluginModernizer modernizer = getModernizer();
        try {
            modernizer.validate();
        } catch (ModernizerException e) {
            LOG.error("Validation error");
            LOG.error(e.getMessage());
            return 1;
        }
        modernizer.start();
        return 0;
    }

    private static Plugin toPlugin(String value) {
        try {
            return Files.isDirectory(Path.of(value))
                    ? new PluginPathConverter().convert(value)
                    : new PluginConverter().convert(value);
        } catch (Exception e) {
            throw new ModernizerException("Invalid plugin: " + value, e);
        }
    }
}
