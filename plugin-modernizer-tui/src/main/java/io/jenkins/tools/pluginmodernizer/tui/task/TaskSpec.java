package io.jenkins.tools.pluginmodernizer.tui.task;

/**
 * What a task does, kept to queue it again after a restart of the terminal UI
 * @param kind the action
 * @param plugin plugin name or local plugin path
 * @param recipe recipe name, null to fetch the metadata
 * @param dryRun true to only apply the recipe locally
 * @param batch tasks queued together share a batch number, 0 to fetch the metadata
 */
public record TaskSpec(Kind kind, String plugin, String recipe, boolean dryRun, int batch) {

    public enum Kind {
        FETCH_METADATA,
        RECIPE
    }

    public static TaskSpec fetchMetadata(String plugin) {
        return new TaskSpec(Kind.FETCH_METADATA, plugin, null, true, 0);
    }

    public static TaskSpec recipe(String recipe, String plugin, boolean dryRun, int batch) {
        return new TaskSpec(Kind.RECIPE, plugin, recipe, dryRun, batch);
    }

    public boolean isRecipe() {
        return kind == Kind.RECIPE;
    }
}
