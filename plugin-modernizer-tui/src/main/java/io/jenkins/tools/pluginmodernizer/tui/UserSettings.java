package io.jenkins.tools.pluginmodernizer.tui;

/**
 * Preferences of the user, kept between two sessions
 * @param theme name of the color theme
 */
public record UserSettings(String theme) {

    public static final String DEFAULT_THEME = "default";

    public static final UserSettings DEFAULT = new UserSettings(DEFAULT_THEME);

    public UserSettings {
        theme = theme == null || theme.isBlank() ? DEFAULT_THEME : theme;
    }

    public UserSettings withTheme(String theme) {
        return new UserSettings(theme);
    }
}
