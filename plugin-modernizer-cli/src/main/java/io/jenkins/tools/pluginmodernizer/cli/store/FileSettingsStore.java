package io.jenkins.tools.pluginmodernizer.cli.store;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.jenkins.tools.pluginmodernizer.tui.SettingsStore;
import io.jenkins.tools.pluginmodernizer.tui.UserSettings;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * User settings in {@code settings.json} of the configuration directory.
 * Read as a JSON tree, so the native image needs no reflection configuration.
 */
public final class FileSettingsStore implements SettingsStore {

    private static final Logger LOG = LoggerFactory.getLogger(FileSettingsStore.class);

    private static final ObjectMapper MAPPER = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    private static final String FILE = "settings.json";

    private final Path directory;
    private final Path file;

    /**
     * @param directory the configuration directory, created on first save
     */
    public FileSettingsStore(Path directory) {
        this.directory = directory;
        this.file = directory.resolve(FILE);
    }

    @Override
    public UserSettings load() {
        if (!Files.isRegularFile(file)) {
            return UserSettings.DEFAULT;
        }
        try {
            JsonNode root = MAPPER.readTree(file.toFile());
            return new UserSettings(root.path("theme").asText(null));
        } catch (IOException e) {
            LOG.warn("Cannot read the settings from {}, using the defaults: {}", file, e.getMessage());
            return UserSettings.DEFAULT;
        }
    }

    @Override
    public void save(UserSettings settings) {
        ObjectNode root = MAPPER.createObjectNode();
        root.put("theme", settings.theme());
        try {
            AtomicFiles.write(directory, FILE, MAPPER.writeValueAsBytes(root));
        } catch (IOException e) {
            LOG.warn("Cannot save the settings to {}: {}", file, e.getMessage());
        }
    }
}
