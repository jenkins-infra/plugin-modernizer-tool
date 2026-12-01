package io.jenkins.tools.pluginmodernizer.cli.command;

import io.jenkins.tools.pluginmodernizer.cli.ConsoleLogFilter;
import io.jenkins.tools.pluginmodernizer.cli.TuiLogHandler;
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
import io.jenkins.tools.pluginmodernizer.tui.ModernizerBackend;
import io.jenkins.tools.pluginmodernizer.tui.RecipeInfo;
import io.jenkins.tools.pluginmodernizer.tui.task.Task;
import io.jenkins.tools.pluginmodernizer.tui.task.TaskManager;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import picocli.CommandLine;

/**
 * Start actions from a terminal UI and follow their tasks and logs
 */
@CommandLine.Command(
        name = "interactive",
        mixinStandardHelpOptions = true,
        versionProvider = VersionProvider.class,
        description = "Start the interactive terminal UI (experimental)")
public class InteractiveCommand implements ICommand {

    private static final Logger LOG = LoggerFactory.getLogger(InteractiveCommand.class);

    /**
     * The core services share one configuration and are not safe for concurrent plugin processing yet
     */
    private static final int PARALLELISM = 1;

    private static final Duration SHUTDOWN_TIMEOUT = Duration.ofSeconds(10);

    @CommandLine.Option(
            names = {"--ssh-private-key"},
            description = "Path to the authentication key for GitHub. Default to ~/.ssh/id_rsa")
    private Path sshPrivateKey = Settings.SSH_PRIVATE_KEY;

    @CommandLine.Mixin
    private GlobalOptions options = GlobalOptions.getInstance();

    @CommandLine.Mixin
    private EnvOptions envOptions;

    /**
     * Dry-run because the configuration is shared by all tasks: outside dry-run, processing a plugin
     * also forks and pushes the modernization metadata repository
     */
    @Override
    public Config setup(Config.Builder builder) {
        options.config(builder);
        envOptions.config(builder);
        return builder.withPlugins(List.of())
                .withSshPrivateKey(sshPrivateKey)
                .withRecipe(Settings.FETCH_METADATA_RECIPE)
                .withDryRun(true)
                .build();
    }

    @Override
    public Integer call() throws Exception {
        PluginModernizer modernizer = getModernizer();
        try {
            modernizer.validate();
        } catch (ModernizerException e) {
            LOG.error("Validation error");
            LOG.error(e.getMessage());
            return 1;
        }
        TaskManager taskManager = new TaskManager(PARALLELISM);
        TuiLogHandler handler = new TuiLogHandler(taskManager::log);
        java.util.logging.Logger root = java.util.logging.Logger.getLogger("");
        ConsoleLogFilter.mute(true);
        root.addHandler(handler);
        try {
            new InteractiveApp(backend(modernizer), taskManager).run();
        } finally {
            // Keep the console quiet while interrupted tasks wind down
            boolean stopped = taskManager.shutdown(SHUTDOWN_TIMEOUT);
            root.removeHandler(handler);
            ConsoleLogFilter.mute(false);
            if (!stopped) {
                LOG.warn("Some tasks did not stop within {} seconds", SHUTDOWN_TIMEOUT.toSeconds());
            }
        }
        List<Task> tasks = taskManager.tasks();
        tasks.forEach(task -> LOG.info("#{} {}: {}", task.id(), task.name(), task.status()));
        return 0;
    }

    private static ModernizerBackend backend(PluginModernizer modernizer) {
        return new ModernizerBackend() {
            @Override
            public List<RecipeInfo> recipes() {
                return Settings.AVAILABLE_RECIPES.stream()
                        .sorted()
                        .map(recipe -> new RecipeInfo(
                                recipe.getName().replace(Settings.RECIPE_FQDN_PREFIX + ".", ""),
                                recipe.getDescription()))
                        .toList();
            }

            @Override
            public boolean fetchMetadata(String value) {
                Plugin plugin = toPlugin(value);
                modernizer.start(List.of(plugin));
                return !plugin.hasErrors();
            }
        };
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
