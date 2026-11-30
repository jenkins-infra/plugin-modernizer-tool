package io.jenkins.tools.pluginmodernizer.tui;

/**
 * What the user chose in the interactive terminal UI
 * @param action the action to run
 * @param plugin the plugin name or local plugin path
 */
public record Selection(Action action, String plugin) {}
