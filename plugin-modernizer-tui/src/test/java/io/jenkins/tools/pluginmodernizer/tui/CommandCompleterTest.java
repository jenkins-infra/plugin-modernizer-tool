package io.jenkins.tools.pluginmodernizer.tui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CommandCompleterTest {

    @TempDir
    Path base;

    private CommandCompleter completer;

    @BeforeEach
    void setUp() throws Exception {
        Files.writeString(base.resolve("plugins.txt"), "badge\n");
        List<RecipeInfo> recipes = List.of(
                new RecipeInfo("AddCodeOwner", ""),
                new RecipeInfo("AddIncrementals", ""),
                new RecipeInfo("EnableCD", ""),
                new RecipeInfo("SetupCodeQL", ""));
        completer = new CommandCompleter(() -> recipes, new PathCompleter(base, base));
    }

    @Test
    void completesCommandNamesAndAliases() {
        assertEquals(List.of("recipes", "run"), values("r", 1));
        assertEquals(List.of("fetch-metadata"), values("fm", 2));
    }

    @Test
    void completesRecipesAfterRecipeCommands() {
        Optional<InputCompletion.Span> span = completer.spanAt("r ", 2);
        assertEquals(Optional.of(new InputCompletion.Span(2, 2, "")), span);
        assertEquals(4, completer.choices(span.get()).size());
        // Names starting with the text first, then names containing it
        assertEquals(List.of("AddCodeOwner", "SetupCodeQL"), values("dry-run code", 12));
        assertEquals(List.of("AddCodeOwner", "AddIncrementals"), values("recipes add", 11));
    }

    @Test
    void completesPathsForPlugins() {
        assertEquals(List.of("plugins.txt"), values("dr AddCodeOwner @plu", 20));
        assertEquals(List.of("plugins.txt"), values("fm @plu", 7));
        assertEquals(List.of("plugins.txt"), values("r AddCodeOwner @plu", 19));
        assertTrue(completer.spanAt("dr AddCodeOwner badge", 21).isEmpty());
        assertTrue(completer.spanAt("tasks now", 9).isEmpty());
        assertTrue(completer.spanAt("unknown x", 9).isEmpty());
    }

    private List<String> values(String text, int cursor) {
        return completer.choices(completer.spanAt(text, cursor).orElseThrow()).stream()
                .map(InputCompletion.Choice::value)
                .toList();
    }
}
