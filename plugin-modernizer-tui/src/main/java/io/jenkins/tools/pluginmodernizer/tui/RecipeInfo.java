package io.jenkins.tools.pluginmodernizer.tui;

/**
 * Recipe as displayed by the terminal UI
 * @param name short name of the recipe
 * @param description description of the recipe
 */
public record RecipeInfo(String name, String description) {}
