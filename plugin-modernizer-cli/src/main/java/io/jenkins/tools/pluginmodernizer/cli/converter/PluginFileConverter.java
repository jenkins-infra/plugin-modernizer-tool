package io.jenkins.tools.pluginmodernizer.cli.converter;

import io.jenkins.tools.pluginmodernizer.core.model.ModernizerException;
import io.jenkins.tools.pluginmodernizer.core.model.Plugin;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import picocli.CommandLine;

/**
 * Custom converter to get a list of plugin from a file
 */
public final class PluginFileConverter implements CommandLine.ITypeConverter<List<Plugin>> {
    @Override
    public List<Plugin> convert(String value) {
        if (value.trim().isBlank()) {
            return List.of();
        }
        try (Stream<String> lines = Files.lines(Path.of(value))) {
            AtomicBoolean firstLine = new AtomicBoolean(true);
            return lines.map(line -> cleanLine(line, firstLine.getAndSet(false)))
                    .filter(line -> !line.isEmpty())
                    .map(line -> line.split(":", -1)[0].strip())
                    .filter(line -> !line.isEmpty())
                    .map(Plugin::build)
                    .collect(Collectors.toList());
        } catch (NoSuchFileException e) {
            throw new ModernizerException("File not found: " + value);
        } catch (UncheckedIOException e) {
            IOException cause = e.getCause();
            throw new ModernizerException(
                    "Error reading plugins from file " + value + ": " + cause.getMessage(), cause);
        } catch (IOException e) {
            throw new ModernizerException("Error reading plugins from file: " + e.getMessage());
        }
    }

    private static String cleanLine(String line, boolean firstLine) {
        String cleaned = line.strip();
        if (firstLine && cleaned.startsWith("\uFEFF")) {
            cleaned = cleaned.substring(1).strip();
        }
        if (cleaned.startsWith("#")) {
            return "";
        }
        return cleaned.replaceFirst("\\s+#.*$", "").strip();
    }
}
