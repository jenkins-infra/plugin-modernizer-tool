package io.jenkins.tools.pluginmodernizer.tui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class InteractiveAppTest {

    @Test
    void shortTextTakesOneLine() {
        assertEquals(1, InteractiveApp.wrappedLines("Upgrade the parent", 20));
    }

    @Test
    void wrapsOnWords() {
        assertEquals(2, InteractiveApp.wrappedLines("Upgrade the parent pom", 20));
    }

    @Test
    void splitsWordsLongerThanTheWidth() {
        assertEquals(3, InteractiveApp.wrappedLines("io.jenkins.tools.pluginmodernizer.Upgrade", 16));
    }

    @Test
    void wrapTextJoinsWrappedLines() {
        String error =
                "No plugins found for this GitHub user. Set PLUGIN_MODERNIZER_MAINTAINER or --maintained-by to your Jenkins account ID";
        String wrapped = InteractiveApp.wrapText(error, 40);
        assertTrue(wrapped.contains("\n"));
        assertTrue(wrapped.contains("PLUGIN_MODERNIZER_MAINTAINER"));
        assertEquals(
                InteractiveApp.wrappedLines(error, 40),
                InteractiveApp.wrapTextLines(error, 40).size());
    }

    @Test
    void myPluginsMessageWidthSubtractsActionsSidebar() {
        assertEquals(48, InteractiveApp.myPluginsMessageWidth(InteractiveApp.MIN_WIDTH));
        assertEquals(68, InteractiveApp.myPluginsMessageWidth(100));
        assertEquals(108, InteractiveApp.myPluginsMessageWidth(140));
        assertEquals(20, InteractiveApp.myPluginsMessageWidth(40));
    }

    @Test
    void myPluginsErrorFitsWithinRightPane() {
        String error =
                "No plugins found for this GitHub user. Set PLUGIN_MODERNIZER_MAINTAINER or --maintained-by to your Jenkins account ID";
        for (int terminalWidth : List.of(80, 100, 140)) {
            int innerPaneWidth = terminalWidth - InteractiveApp.ACTIONS_WIDTH - 3;
            List<String> lines =
                    InteractiveApp.wrapTextLines(error, InteractiveApp.myPluginsMessageWidth(terminalWidth));
            assertTrue(lines.stream().allMatch(line -> line.length() <= innerPaneWidth));
            assertEquals(error, String.join(" ", lines));
        }
    }

    @Test
    void keepsShortPaths() {
        assertEquals("/cache/git/sources", InteractiveApp.shortenLeft("/cache/git/sources", 20));
    }

    @Test
    void shortensLongPathsFromTheLeft() {
        assertEquals("…he/git/sources", InteractiveApp.shortenLeft("/home/user/.cache/git/sources", 15));
    }

    @Test
    void displaysTheFolderOfLocalPlugins() {
        assertEquals("login-theme", InteractiveApp.displayName("login-theme"));
        assertEquals("my-plugin", InteractiveApp.displayName("/home/user/my-plugin/"));
        assertEquals("my-plugin", InteractiveApp.displayName("C:\\Users\\me\\my-plugin\\"));
    }

    private static PluginStatusInfo plugin(String name, Double score, List<String> errors) {
        return new PluginStatusInfo(
                name,
                null,
                null,
                score,
                "",
                null,
                List.of(),
                List.of(
                        new PluginStatusInfo.Category("security", 100, "", null),
                        new PluginStatusInfo.Category("documentation", 40, "No index.jelly", null),
                        new PluginStatusInfo.Category("junit4-ban", 0, "Not banned", null)),
                List.of(),
                errors,
                List.of("api-plugin", "misc"));
    }

    @Test
    void sortsPluginsWorstScoreFirstThenUnknownScoresFirst() {
        List<PluginStatusInfo> sorted = InteractiveApp.sortedByScore(List.of(
                plugin("b", 90.0, List.of()),
                plugin("a", 90.0, List.of()),
                plugin("c", 40.0, List.of()),
                plugin("d", null, List.of())));
        assertEquals(
                List.of("d", "c", "a", "b"),
                sorted.stream().map(PluginStatusInfo::name).toList());
    }

    @Test
    void listsCategoriesToImproveOrErrors() {
        assertEquals("documentation, junit4-ban", InteractiveApp.toImprove(plugin("a", 50.0, List.of())));
        assertEquals(
                "! Health score: down", InteractiveApp.toImprove(plugin("a", null, List.of("Health score: down"))));
    }

    @Test
    void filtersPluginsByLabelPrefixOrName() {
        PluginStatusInfo plugin = plugin("json-path-api", 100.0, List.of());
        assertTrue(InteractiveApp.matchesPluginFilter(plugin, ""));
        assertTrue(InteractiveApp.matchesPluginFilter(plugin, "api-plugin"));
        assertTrue(InteractiveApp.matchesPluginFilter(plugin, "API"));
        assertTrue(InteractiveApp.matchesPluginFilter(plugin, "path"));
        assertTrue(InteractiveApp.matchesPluginFilter(plugin, "api misc"));
        assertFalse(InteractiveApp.matchesPluginFilter(plugin, "api ui"));
        assertFalse(InteractiveApp.matchesPluginFilter(plugin, "plugin"));
    }

    @Test
    void formatsScores() {
        assertEquals("100", InteractiveApp.score(100));
        assertEquals("87.5", InteractiveApp.score(87.5));
    }

    @Test
    void namesFocusedPanesForStatusLine() {
        assertEquals("My plugins", InteractiveApp.focusedPaneLabel("my-plugins"));
        assertEquals("Actions", InteractiveApp.focusedPaneLabel("actions"));
        assertEquals("Plugin status", InteractiveApp.focusedPaneLabel("status"));
        assertNull(InteractiveApp.focusedPaneLabel("apply-plugins"));
    }
}
