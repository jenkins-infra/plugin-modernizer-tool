package io.jenkins.tools.pluginmodernizer.tui;

import java.util.Set;

/**
 * Recipe as displayed by the terminal UI
 * @param name short name of the recipe
 * @param description description of the recipe
 * @param tags tags of the recipe
 */
public record RecipeInfo(String name, String description, Set<String> tags) {
    public RecipeInfo {
        tags = tags == null ? Set.of() : Set.copyOf(tags);
    }

    public RecipeInfo(String name, String description) {
        this(name, description, Set.of());
    }
}
