package io.jenkins.tools.pluginmodernizer.tui;

import io.jenkins.tools.pluginmodernizer.tui.task.TaskSpec;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;

/**
 * Operations the terminal UI delegates to the modernizer
 */
public interface ModernizerBackend {

    /**
     * @return the version of the modernizer
     */
    String version();

    /**
     * @return the available recipes
     */
    List<RecipeInfo> recipes();

    /**
     * Expand what a user typed for one plugin: a file lists plugins one per line (like {@code --plugin-file}), a
     * directory is a local plugin (like {@code --plugin-path}) and anything else is a plugin name.
     * @param value a plugin name, a directory or a file, as an absolute path for files and directories
     * @return the plugin names or paths to process
     * @throws IllegalArgumentException if a file cannot be read
     */
    List<String> expandPlugins(String value);

    /**
     * Collect the metadata of a plugin. Called from a task thread.
     * @param plugin plugin name or local plugin path
     * @return true if the metadata was collected without errors
     * @throws Exception if the plugin cannot be processed
     */
    boolean fetchMetadata(String plugin) throws Exception;

    /**
     * Apply a recipe to a plugin. Called from a task thread.
     * @param recipe recipe name, as listed by {@link #recipes()}
     * @param plugin plugin name or local plugin path
     * @param dryRun true to only apply the recipe locally, false to also open a pull request
     * @return true if the recipe was applied without errors
     * @throws Exception if the plugin cannot be processed
     */
    boolean applyRecipe(String recipe, String plugin, boolean dryRun) throws Exception;

    /**
     * The work of a task
     * @param spec what the task does
     * @return the work, returning true on success
     */
    default Callable<Boolean> work(TaskSpec spec) {
        return switch (spec.kind()) {
            case FETCH_METADATA -> () -> fetchMetadata(spec.plugin());
            case RECIPE -> () -> applyRecipe(spec.recipe(), spec.plugin(), spec.dryRun());
        };
    }

    /**
     * Directory holding the sources of a plugin: the directory itself for a local plugin, its clone in the cache
     * otherwise. A remote plugin is only cloned once a task processes it.
     * @param plugin plugin name or local plugin path
     * @return the absolute path of the sources, which may not exist yet
     */
    Path sources(String plugin);

    /**
     * Validate the configuration and describe the environment: Java, Maven, GitHub, cache and installed JDKs.
     * Called from a background thread.
     * @return the checks, grouped by section in display order
     */
    List<DoctorCheck> doctor();

    /**
     * Collect the health score and the open pull requests of a plugin. Called from a background thread.
     * @param plugin plugin name or local plugin path
     * @return the status, with the parts that could not be collected in its errors
     */
    PluginStatusInfo status(String plugin);

    /**
     * The plugins of the maintainer with their health score, without pull requests. Called from a background thread.
     * @return the plugins
     * @throws RuntimeException with a message for the user if the maintainer is unknown
     */
    List<PluginStatusInfo> maintainedPlugins();

    /**
     * @return true if pull requests are opened as drafts
     */
    boolean draft();
}
