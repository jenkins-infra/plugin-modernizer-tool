package io.jenkins.tools.pluginmodernizer.cli.command;

import io.jenkins.tools.pluginmodernizer.cli.ConsoleLogFilter;
import io.jenkins.tools.pluginmodernizer.cli.DoctorReport;
import io.jenkins.tools.pluginmodernizer.cli.StatusReport;
import io.jenkins.tools.pluginmodernizer.cli.TuiLogHandler;
import io.jenkins.tools.pluginmodernizer.cli.VersionProvider;
import io.jenkins.tools.pluginmodernizer.cli.converter.PluginConverter;
import io.jenkins.tools.pluginmodernizer.cli.converter.PluginFileConverter;
import io.jenkins.tools.pluginmodernizer.cli.converter.PluginPathConverter;
import io.jenkins.tools.pluginmodernizer.cli.converter.RecipeConverter;
import io.jenkins.tools.pluginmodernizer.cli.options.EnvOptions;
import io.jenkins.tools.pluginmodernizer.cli.options.GitHubOptions;
import io.jenkins.tools.pluginmodernizer.cli.options.GlobalOptions;
import io.jenkins.tools.pluginmodernizer.cli.store.FileTaskStore;
import io.jenkins.tools.pluginmodernizer.core.config.Config;
import io.jenkins.tools.pluginmodernizer.core.config.Settings;
import io.jenkins.tools.pluginmodernizer.core.impl.PluginModernizer;
import io.jenkins.tools.pluginmodernizer.core.model.ModernizerException;
import io.jenkins.tools.pluginmodernizer.core.model.Plugin;
import io.jenkins.tools.pluginmodernizer.core.model.PluginStatus;
import io.jenkins.tools.pluginmodernizer.core.utils.TemplateUtils;
import io.jenkins.tools.pluginmodernizer.tui.DoctorCheck;
import io.jenkins.tools.pluginmodernizer.tui.InteractiveApp;
import io.jenkins.tools.pluginmodernizer.tui.ModernizerBackend;
import io.jenkins.tools.pluginmodernizer.tui.PluginStatusInfo;
import io.jenkins.tools.pluginmodernizer.tui.RecipeInfo;
import io.jenkins.tools.pluginmodernizer.tui.task.TaskJournal;
import io.jenkins.tools.pluginmodernizer.tui.task.TaskQueue;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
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

    private static final Duration SHUTDOWN_TIMEOUT = Duration.ofSeconds(10);

    private static final Pattern URL = Pattern.compile("https?://\\S+");

    @CommandLine.Option(
            names = {"--draft"},
            description = "Open draft pull requests when running a recipe.")
    private boolean draft;

    @CommandLine.Mixin
    private GitHubOptions githubOptions;

    @CommandLine.Mixin
    private GlobalOptions options = GlobalOptions.getInstance();

    @CommandLine.Mixin
    private EnvOptions envOptions;

    /**
     * Start with fetch-metadata in dry-run. Each task then sets its own recipe and dry-run mode.
     */
    @Override
    public Config setup(Config.Builder builder) {
        options.config(builder);
        envOptions.config(builder);
        githubOptions.config(builder);
        return builder.withPlugins(List.of())
                .withRecipe(Settings.FETCH_METADATA_RECIPE)
                .withDryRun(true)
                .withDraft(draft)
                .build();
    }

    @Override
    public Integer call() throws Exception {
        TaskQueue queue = new TaskQueue();
        TuiLogHandler handler = new TuiLogHandler(queue::log);
        java.util.logging.Logger root = java.util.logging.Logger.getLogger("");
        root.addHandler(handler);
        ConsoleLogFilter.mute(true);
        TaskJournal journal = null;
        try {
            PluginModernizer modernizer = getModernizer();
            try {
                modernizer.validate();
            } catch (ModernizerException e) {
                ConsoleLogFilter.mute(false);
                LOG.error("Validation error");
                LOG.error(e.getMessage());
                return 1;
            }
            ModernizerBackend backend = backend(modernizer, draft);
            journal = TaskJournal.open(queue, new FileTaskStore(Settings.DEFAULT_STATE_PATH), backend::work);
            new InteractiveApp(backend, queue).run();
        } finally {
            // Keep the console quiet while interrupted tasks wind down
            boolean stopped = queue.shutdown(SHUTDOWN_TIMEOUT);
            if (journal != null) {
                // After the shutdown, so the tasks that were queued or running are saved as interrupted
                journal.close();
            }
            root.removeHandler(handler);
            ConsoleLogFilter.mute(false);
            if (!stopped) {
                LOG.warn("Some tasks did not stop within {} seconds", SHUTDOWN_TIMEOUT.toSeconds());
            }
        }
        return 0;
    }

    private static ModernizerBackend backend(PluginModernizer modernizer, boolean draft) {
        return new ModernizerBackend() {
            @Override
            public String version() {
                try {
                    return new VersionProvider().getMavenVersion();
                } catch (Exception e) {
                    return "unknown";
                }
            }

            @Override
            public List<RecipeInfo> recipes() {
                return Settings.AVAILABLE_RECIPES.stream()
                        .sorted()
                        .map(recipe -> new RecipeInfo(
                                TemplateUtils.shortRecipeName(recipe.getName()),
                                recipe.getDescription(),
                                recipe.getTags()))
                        .toList();
            }

            @Override
            public List<String> expandPlugins(String value) {
                if (!Files.isRegularFile(Path.of(value))) {
                    return List.of(value);
                }
                try {
                    return new PluginFileConverter()
                            .convert(value).stream().map(Plugin::getName).toList();
                } catch (ModernizerException e) {
                    throw new IllegalArgumentException(e.getMessage(), e);
                }
            }

            @Override
            public boolean fetchMetadata(String value) {
                Plugin plugin = toPlugin(value);
                // Always dry-run: outside dry-run, fetch-metadata forks and pushes the metadata repository
                modernizer.start(List.of(plugin), Settings.FETCH_METADATA_RECIPE, true);
                return !plugin.hasErrors();
            }

            @Override
            public boolean applyRecipe(String recipe, String value, boolean dryRun) {
                Plugin plugin = toPlugin(value);
                modernizer.start(List.of(plugin), new RecipeConverter().convert(recipe), dryRun);
                return !plugin.hasErrors();
            }

            @Override
            public Path sources(String value) {
                Path path = Path.of(value);
                if (Files.isDirectory(path)) {
                    return path.toAbsolutePath().normalize();
                }
                return Path.of(modernizer.getCachePath()).resolve(value).resolve("sources");
            }

            @Override
            public List<DoctorCheck> doctor() {
                return DoctorReport.collect(modernizer);
            }

            @Override
            public PluginStatusInfo status(String value) {
                return toInfo(modernizer.getStatus(toPlugin(value)), Instant.now());
            }

            @Override
            public List<PluginStatusInfo> maintainedPlugins() {
                Instant now = Instant.now();
                return modernizer.getMaintainedPlugins().stream()
                        .map(plugin -> toInfo(modernizer.getStatus(plugin, false), now))
                        .toList();
            }

            @Override
            public boolean draft() {
                return draft;
            }
        };
    }

    static PluginStatusInfo toInfo(PluginStatus status, Instant now) {
        List<String> flags = new ArrayList<>();
        if (status.deprecated()) {
            flags.add("deprecated");
        }
        if (status.forAdoption()) {
            flags.add("up for adoption");
        }
        return new PluginStatusInfo(
                status.name(),
                status.version(),
                status.installations(),
                status.healthScore(),
                status.healthScoreUrl(),
                status.repositoryUrl(),
                flags,
                status.health().stream()
                        .map(category -> new PluginStatusInfo.Category(
                                category.name(),
                                category.value(),
                                category.reasons().isEmpty()
                                        ? ""
                                        : category.reasons().getFirst(),
                                category.resolutions().stream()
                                        .map(URL::matcher)
                                        .filter(Matcher::find)
                                        .map(Matcher::group)
                                        .findFirst()
                                        .orElse(null)))
                        .toList(),
                status.pullRequests().stream()
                        .map(pr -> new PluginStatusInfo.PullRequest(
                                pr.number(),
                                pr.title(),
                                pr.author() == null ? "?" : pr.author(),
                                pr.url(),
                                pr.draft(),
                                StatusReport.age(pr.createdAt(), now),
                                pr.fromModernizer()))
                        .toList(),
                status.errors(),
                status.labels());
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
