package io.jenkins.tools.pluginmodernizer.cli.options;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.jenkins.tools.pluginmodernizer.core.config.Config;
import io.jenkins.tools.pluginmodernizer.core.model.ModernizerException;
import io.jenkins.tools.pluginmodernizer.core.model.Plugin;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.platform.commons.util.ReflectionUtils;
import picocli.CommandLine;

/**
 * Test for {@link PluginOptions}
 */
public class PluginOptionsTest {

    @Test
    public void testWithoutPluginSetToDefault() {
        Config.Builder builder = Config.builder();
        PluginOptions pluginOptions = new PluginOptions();
        // Test
        assertThrows(
                ModernizerException.class,
                () -> {
                    pluginOptions.config(builder);
                },
                "Path does not contain a Jenkins plugin: .");
    }

    @Test
    public void testWithOnePlugin() throws Exception {

        Config.Builder builder = Config.builder();
        PluginOptions pluginOptions = new PluginOptions();

        // Set one plugin
        Field field = ReflectionUtils.findFields(
                        PluginOptions.class,
                        f -> f.getName().equals("plugins"),
                        ReflectionUtils.HierarchyTraversalMode.TOP_DOWN)
                .get(0);
        field.setAccessible(true);
        field.set(pluginOptions, List.of(Plugin.build("one-plugin")));
        pluginOptions.config(builder);

        // Check only one plugin on the list
        Config config = builder.build();
        assertEquals(1, config.getPlugins().size(), "Only one plugin should be on the list");
        assertEquals("one-plugin", config.getPlugins().get(0).getName(), "Plugin name should be 'one-plugin'");
    }

    @CommandLine.Command
    static class Holder {
        @CommandLine.ArgGroup(exclusive = false)
        PluginOptions options;
    }

    private static Config parse(String... args) {
        Holder holder = new Holder();
        new CommandLine(holder).parseArgs(args);
        Config.Builder builder = Config.builder().withMaintainer(null);
        holder.options.config(builder);
        return builder.build();
    }

    @Test
    public void testMaintainedByDefaultMaintainer() {
        Config config = parse("--maintained-by");
        assertTrue(config.isMaintainedPlugins());
        assertNull(config.getMaintainer());
        assertTrue(config.getPlugins().isEmpty());
    }

    @Test
    public void testMaintainedByGivenMaintainer() {
        Config config = parse("--maintained-by", "jonesbusy");
        assertTrue(config.isMaintainedPlugins());
        assertEquals("jonesbusy", config.getMaintainer());
    }

    @Test
    public void testLabels() {
        assertEquals(List.of(), parse("--maintained-by").getPluginLabels());
        assertEquals(
                List.of("api-plugin", "ui"),
                parse("--maintained-by", "--label", "api-plugin, ui").getPluginLabels());
    }

    @Test
    public void testMaintainedByExcludesPluginList() {
        assertThrows(ModernizerException.class, () -> parse("--maintained-by", "--plugins", "git"));
    }

    @Test
    public void testDefaultFallbackSetsDryRun(@TempDir Path tempDir) throws Exception {
        Files.writeString(tempDir.resolve("pom.xml"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>io.jenkins.plugins</groupId>
                    <artifactId>local-test-plugin</artifactId>
                    <version>1.0.0-SNAPSHOT</version>
                    <packaging>hpi</packaging>
                </project>
                """);

        Config.Builder builder = Config.builder();
        PluginOptions pluginOptions = new PluginOptions(tempDir.toString());
        pluginOptions.config(builder);

        Config config = builder.build();
        assertTrue(config.isDryRun(), "Implicit local plugin fallback should enable dry-run");
        assertEquals(1, config.getPlugins().size());
        assertEquals("local-test-plugin", config.getPlugins().get(0).getName());
        assertTrue(config.getPlugins().get(0).isLocal());
    }

    @Test
    public void testExplicitRemotePluginDoesNotSetDryRun() {
        Config config = parse("--plugins", "one-plugin");
        assertFalse(config.isDryRun(), "Remote plugin should not force dry-run");
    }

    @Test
    public void testNegativeTopPluginsThrowsException() {
        ModernizerException ex =
                assertThrows(ModernizerException.class, () -> parse("--top-plugins", "-5"));
        assertTrue(ex.getMessage().contains("non-negative"));
    }

    @Test
    public void testNegativeTopPluginsWithMaintainedByThrowsException() {
        assertThrows(ModernizerException.class, () -> parse("--maintained-by", "--top-plugins", "-1"));
    }

    @Test
    public void testPluginPathOptionDescription() {
        CommandLine cmd = new CommandLine(new Holder());
        CommandLine.Model.OptionSpec pluginPathSpec = cmd.getCommandSpec().findOption("--plugin-path");
        CommandLine.Model.OptionSpec pluginFileSpec = cmd.getCommandSpec().findOption("--plugin-file");
        assertFalse(
                pluginPathSpec.description()[0].equals(pluginFileSpec.description()[0]),
                "--plugin-path description should not match --plugin-file description");
    }
}
