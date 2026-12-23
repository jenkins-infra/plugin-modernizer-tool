package io.jenkins.tools.pluginmodernizer.tui;

/**
 * Where the user settings are kept. Implementations report their own errors and do not throw.
 */
public interface SettingsStore {

    /**
     * @return the saved settings, the defaults if none are saved or they cannot be read
     */
    UserSettings load();

    void save(UserSettings settings);
}
