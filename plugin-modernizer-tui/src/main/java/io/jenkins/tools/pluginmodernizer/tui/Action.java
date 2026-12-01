package io.jenkins.tools.pluginmodernizer.tui;

/**
 * Actions available from the interactive terminal UI
 */
public enum Action {
    FETCH_METADATA("fetch-metadata", "Build local metadata of a plugin"),
    RECIPES("recipes", "Available recipes");

    private final String label;
    private final String description;

    Action(String label, String description) {
        this.label = label;
        this.description = description;
    }

    public String label() {
        return label;
    }

    public String description() {
        return description;
    }
}
