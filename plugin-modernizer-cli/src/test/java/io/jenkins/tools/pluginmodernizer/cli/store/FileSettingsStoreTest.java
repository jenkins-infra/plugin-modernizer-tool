package io.jenkins.tools.pluginmodernizer.cli.store;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.jenkins.tools.pluginmodernizer.tui.UserSettings;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FileSettingsStoreTest {

    @TempDir
    private Path directory;

    @Test
    void savesAndLoadsSettings() {
        FileSettingsStore store = new FileSettingsStore(directory.resolve("config"));
        assertEquals(UserSettings.DEFAULT, store.load());

        store.save(UserSettings.DEFAULT.withTheme("nord"));

        assertEquals("nord", store.load().theme());
    }

    @Test
    void usesDefaultsForBrokenOrIncompleteFile() throws Exception {
        FileSettingsStore store = new FileSettingsStore(directory);
        Files.writeString(directory.resolve("settings.json"), "not json");
        assertEquals(UserSettings.DEFAULT, store.load());

        Files.writeString(directory.resolve("settings.json"), "{}");
        assertEquals(UserSettings.DEFAULT, store.load());
    }
}
