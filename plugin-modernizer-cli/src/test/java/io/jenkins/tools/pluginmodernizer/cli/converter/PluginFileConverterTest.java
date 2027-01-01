package io.jenkins.tools.pluginmodernizer.cli.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.jenkins.tools.pluginmodernizer.core.model.ModernizerException;
import io.jenkins.tools.pluginmodernizer.core.model.Plugin;
import java.nio.charset.MalformedInputException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class PluginFileConverterTest {

    @ParameterizedTest(name = "{0}")
    @MethodSource("pluginFileCases")
    void convertsPluginFileCase(String caseName, String contents, List<String> expectedNames, @TempDir Path tempDir)
            throws Exception {
        Path pluginFile = tempDir.resolve("plugins.txt");
        Files.writeString(pluginFile, contents, StandardCharsets.UTF_8);

        List<String> pluginNames = new PluginFileConverter()
                .convert(pluginFile.toString()).stream().map(Plugin::getName).toList();

        assertEquals(expectedNames, pluginNames);
    }

    @Test
    void blankConverterValueReturnsNoPlugins() {
        assertEquals(List.of(), new PluginFileConverter().convert(""));
    }

    @Test
    void missingFileThrowsModernizerException(@TempDir Path tempDir) {
        Path missingFile = tempDir.resolve("missing.txt");

        assertThrows(ModernizerException.class, () -> new PluginFileConverter().convert(missingFile.toString()));
    }

    @Test
    void invalidUtf8ReportsPluginFileAndCause(@TempDir Path tempDir) throws Exception {
        Path pluginFile = tempDir.resolve("plugins.txt");
        Files.write(pluginFile, new byte[] {(byte) 0xc3, 0x28});

        ModernizerException error =
                assertThrows(ModernizerException.class, () -> new PluginFileConverter().convert(pluginFile.toString()));

        assertTrue(error.getMessage().contains(pluginFile.toString()));
        assertInstanceOf(MalformedInputException.class, error.getCause());
    }

    private static Stream<Arguments> pluginFileCases() {
        return Stream.of(
                Arguments.of("empty file", "", List.of()),
                Arguments.of("blank line", "\n", List.of()),
                Arguments.of("full-line comment", "# comment\n", List.of()),
                Arguments.of("indented full-line comment", "   # comment\n", List.of()),
                Arguments.of("inline comment", "blueocean # inline comment\n", List.of("blueocean")),
                Arguments.of(
                        "hash without preceding whitespace is part of the name",
                        "blueocean#inline-comment\n",
                        List.of("blueocean#inline-comment")),
                Arguments.of("leading and trailing whitespace", "  blueocean  \n", List.of("blueocean")),
                Arguments.of("BOM before plugin name", "\uFEFFblueocean\n", List.of("blueocean")),
                Arguments.of("BOM before comment", "\uFEFF# comment\n", List.of()),
                Arguments.of("artifact version", "blueocean:1.27\n", List.of("blueocean")),
                Arguments.of(
                        "artifact version and URL",
                        "blueocean:1.27:https://example.com/plugin.hpi\n",
                        List.of("blueocean")),
                Arguments.of("whitespace before version", "blueocean : 1.27\n", List.of("blueocean")),
                Arguments.of("artifact name with empty URL field", "blueocean::url\n", List.of("blueocean")),
                Arguments.of("colon-only line is skipped", ":\n", List.of()),
                Arguments.of(
                        "Windows line endings",
                        "# Format\r\n\r\ngit:5.6.0\r\nblueocean # latest release\r\nworkflow-job\r\n",
                        List.of("git", "blueocean", "workflow-job")));
    }
}
