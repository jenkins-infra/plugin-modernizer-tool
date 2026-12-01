package io.jenkins.tools.pluginmodernizer.tui;

import java.util.List;

/**
 * Operations the terminal UI delegates to the modernizer
 */
public interface ModernizerBackend {

    /**
     * @return the available recipes
     */
    List<RecipeInfo> recipes();

    /**
     * Collect the metadata of a plugin. Called from a task thread.
     * @param plugin plugin name or local plugin path
     * @return true if the metadata was collected without errors
     * @throws Exception if the plugin cannot be processed
     */
    boolean fetchMetadata(String plugin) throws Exception;
}
