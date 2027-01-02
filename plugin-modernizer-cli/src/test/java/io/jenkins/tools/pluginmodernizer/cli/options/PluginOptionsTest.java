package io.jenkins.tools.pluginmodernizer.cli.options;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.jenkins.tools.pluginmodernizer.cli.Main;
import io.jenkins.tools.pluginmodernizer.cli.command.ICommand;
import io.jenkins.tools.pluginmodernizer.core.config.Config;
import io.jenkins.tools.pluginmodernizer.core.model.ModernizerException;
import io.jenkins.tools.pluginmodernizer.core.model.Plugin;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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

    private static Config parse(String... args) {
        var parsed = new CommandLine(new Main()).parseArgs(args).subcommand();
        ICommand command = parsed.commandSpec().commandLine().getCommand();
        return command.setup(Config.builder().withMaintainer(null));
    }

    @Test
    public void testMaintainedByDefaultMaintainer() {
        Config config = parse("status", "--maintained-by");
        assertTrue(config.isMaintainedPlugins());
        assertNull(config.getMaintainer());
        assertTrue(config.getPlugins().isEmpty());
    }

    @Test
    public void testMaintainedByGivenMaintainer() {
        Config config = parse("status", "--maintained-by", "jonesbusy");
        assertTrue(config.isMaintainedPlugins());
        assertEquals("jonesbusy", config.getMaintainer());
    }

    @Test
    public void testLabels() {
        assertEquals(List.of(), parse("status", "--maintained-by").getPluginLabels());
        assertEquals(
                List.of("api-plugin", "ui"),
                parse("status", "--maintained-by", "--label", "api-plugin, ui").getPluginLabels());
    }

    @ParameterizedTest
    @ValueSource(strings = {"run --recipe AddCodeOwner", "dry-run --recipe AddCodeOwner", "build-metadata"})
    void filterMaintainedPluginsByLabel(String command) {
        Config config = parse((command + " --maintained-by alice --label api-plugin").split(" "));
        assertTrue(config.isMaintainedPlugins());
        assertEquals("alice", config.getMaintainer());
        assertEquals(List.of("api-plugin"), config.getPluginLabels());
    }

    @Test
    void statusRequiresPluginSelection() {
        assertThrows(CommandLine.MissingParameterException.class, () -> parse("status", "--summary"));
    }

    @Test
    void rejectMultiplePluginSources() {
        assertThrows(
                ModernizerException.class,
                () -> parse("build-metadata", "--maintained-by", "alice", "--plugins", "git"));
    }

    @Test
    public void testExcludePluginsCanBeRepeated() {
        Config config = parse(
                "run",
                "--recipe",
                "AddCodeOwner",
                "--maintained-by",
                "--exclude-plugins",
                "git",
                "--exclude-plugins",
                "workflow-job");
        assertEquals(List.of("git", "workflow-job"), config.getExcludedPlugins());
    }

    @Test
    public void testExcludePluginsCanBeUsedWithExplicitPlugins() {
        Config config =
                parse("run", "--recipe", "AddCodeOwner", "--plugins", "git,credentials", "--exclude-plugins", "git");
        assertEquals(
                List.of("git", "credentials"),
                config.getPlugins().stream().map(Plugin::getName).toList());
        assertEquals(List.of("git"), config.getExcludedPlugins());
    }

    @Test
    public void testExcludePluginsCanBeUsedWithTopPlugins() {
        Config config = parse(
                "run", "--recipe", "AddCodeOwner", "--top-plugins", "10", "--exclude-plugins", "git,workflow-job");
        assertEquals(10, config.getTopPluginsCount());
        assertEquals(List.of("git", "workflow-job"), config.getExcludedPlugins());
    }

    @Test
    public void testExcludePluginsAcceptsOneOrMultipleNames() {
        Config config = parse(
                "run", "--recipe", "AddCodeOwner", "--maintained-by", "--exclude-plugins", "git, workflow-job,git");
        assertEquals(List.of("git", "workflow-job"), config.getExcludedPlugins());
    }

    @Test
    public void testExcludePluginsCanBeCombinedWithLabelsAndMaintainer() {
        Config config = parse(
                "run",
                "--recipe",
                "AddCodeOwner",
                "--maintained-by",
                "alice",
                "--label",
                "api-plugin, ui",
                "--exclude-plugins",
                "git,workflow-job");
        assertEquals("alice", config.getMaintainer());
        assertEquals(List.of("api-plugin", "ui"), config.getPluginLabels());
        assertEquals(List.of("git", "workflow-job"), config.getExcludedPlugins());
    }

    @Test
    public void testExcludePluginsDefaultsToEmpty() {
        assertEquals(
                List.of(),
                parse("run", "--recipe", "AddCodeOwner", "--maintained-by").getExcludedPlugins());
    }

    @Test
    public void testMaintainedByExcludesPluginList() {
        assertThrows(ModernizerException.class, () -> parse("status", "--maintained-by", "--plugins", "git"));
    }

    @Test
    public void testLocalPluginInEffectivePluginsSetsDryRun(@TempDir Path tempDir) throws Exception {
        Config.Builder builder = Config.builder();
        PluginOptions pluginOptions = new PluginOptions();

        Field field = ReflectionUtils.findFields(
                        PluginOptions.class,
                        f -> f.getName().equals("plugins"),
                        ReflectionUtils.HierarchyTraversalMode.TOP_DOWN)
                .get(0);
        field.setAccessible(true);
        field.set(pluginOptions, List.of(Plugin.build("local-test-plugin", tempDir)));
        pluginOptions.config(builder);

        Config config = builder.build();
        assertTrue(config.isDryRun(), "Local plugin in effectivePlugins should enable dry-run");
        assertEquals(1, config.getPlugins().size());
        assertTrue(config.getPlugins().get(0).isLocal());
    }

    @Test
    public void testExplicitRemotePluginDoesNotSetDryRun() {
        Config config = parse("run", "--recipe", "AddCodeOwner", "--plugins", "one-plugin");
        assertFalse(config.isDryRun(), "Remote plugin should not force dry-run");
    }

    @Test
    public void testNegativeTopPluginsThrowsException() {
        CommandLine.ParameterException ex = assertThrows(
                CommandLine.ParameterException.class,
                () -> parse("run", "--recipe", "AddCodeOwner", "--top-plugins", "-5"));
        assertTrue(ex.getMessage().contains("non-negative"));
    }

    @Test
    public void testNegativeTopPluginsWithMaintainedByThrowsException() {
        assertThrows(
                CommandLine.ParameterException.class, () -> parse("status", "--maintained-by", "--top-plugins", "-1"));
    }

    @Test
    public void testFallbackDirectorySetsDryRun(@TempDir Path tempDir) throws Exception {
        Files.writeString(tempDir.resolve("pom.xml"), """
                <project>
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>io.jenkins.plugins</groupId>
                    <artifactId>local-test-plugin</artifactId>
                    <version>1.0.0</version>
                    <packaging>hpi</packaging>
                </project>
                """);
        Config.Builder builder = Config.builder();
        PluginOptions pluginOptions = new PluginOptions(tempDir.toString());
        pluginOptions.config(builder);

        Config config = builder.build();
        assertTrue(config.isDryRun(), "Fallback current-directory local plugin should enable dry-run");
        assertEquals(1, config.getPlugins().size());
        assertEquals("local-test-plugin", config.getPlugins().get(0).getName());
        assertTrue(config.getPlugins().get(0).isLocal());
    }

    @Test
    public void testPluginPathOptionDescription() {
        CommandLine cmd = new CommandLine(new Main());
        CommandLine.Model.OptionSpec pluginPathSpec =
                cmd.getSubcommands().get("run").getCommandSpec().findOption("--plugin-path");
        assertEquals(
                "Path to a local plugin directory.",
                pluginPathSpec.description()[0],
                "--plugin-path description should refer to a local plugin directory");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "# No plugins to process"})
    void rejectsEmptyPluginFile(String contents, @TempDir Path tempDir) throws Exception {
        Path file = Files.writeString(tempDir.resolve("plugins.txt"), contents);
        ModernizerException error =
                assertThrows(ModernizerException.class, () -> parse("status", "--plugin-file", file.toString()));
        assertEquals("No plugins specified by --plugins or --plugin-file", error.getMessage());
    }

    @Test
    void ignoresBlankEntriesInPlugins() {
        Config config = parse("run", "--recipe", "AddCodeOwner", "--plugins", "git, ,junit");
        assertEquals(
                List.of("git", "junit"),
                config.getPlugins().stream().map(Plugin::getName).toList());
    }

    @Test
    void trimsWhitespaceAroundPluginNames() {
        Config config = parse("run", "--recipe", "AddCodeOwner", "--plugins", "git, junit");
        assertEquals(
                List.of("git", "junit"),
                config.getPlugins().stream().map(Plugin::getName).toList());
    }

    @Test
    void ignoresTrailingCommaInPlugins() {
        Config config = parse("run", "--recipe", "AddCodeOwner", "--plugins", "git,");
        assertEquals(
                List.of("git"),
                config.getPlugins().stream().map(Plugin::getName).toList());
    }
}
