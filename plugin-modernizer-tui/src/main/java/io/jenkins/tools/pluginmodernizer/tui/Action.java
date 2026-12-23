package io.jenkins.tools.pluginmodernizer.tui;

import java.util.Arrays;
import java.util.Optional;

/**
 * Actions available from the interactive terminal UI
 */
public enum Action {
    MY_PLUGINS("my-plugins", "mp", "Plugins you maintain, worst health score first"),
    STATUS("status", "st", "Health score and open pull requests of a plugin"),
    RECIPES("recipes", "r", "Available recipes"),
    FETCH_METADATA("fetch-metadata", "fm", "Build local metadata of a plugin"),
    DOCTOR("doctor", "doc", "Check the environment and the installed JDKs");

    private final String label;
    private final String alias;
    private final String description;

    Action(String label, String alias, String description) {
        this.label = label;
        this.alias = alias;
        this.description = description;
    }

    public String label() {
        return label;
    }

    /**
     * @return short name accepted by the command prompt
     */
    public String alias() {
        return alias;
    }

    public String description() {
        return description;
    }

    /**
     * @param command a label or an alias
     * @return the matching action
     */
    public static Optional<Action> fromCommand(String command) {
        return Arrays.stream(values())
                .filter(action -> action.label.equals(command) || action.alias.equals(command))
                .findFirst();
    }
}
