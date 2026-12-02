package io.jenkins.tools.pluginmodernizer.tui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.jenkins.tools.pluginmodernizer.tui.PathCompleter.Candidate;
import io.jenkins.tools.pluginmodernizer.tui.PathCompleter.Token;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PathCompleterTest {

    @TempDir
    Path base;

    @TempDir
    Path home;

    private PathCompleter completer;

    @BeforeEach
    void setUp() throws Exception {
        Files.createDirectories(base.resolve("plugins/login-theme"));
        Files.createDirectories(base.resolve("plugins/login-utils"));
        Files.createDirectories(base.resolve(".hidden"));
        Files.writeString(base.resolve("plugins.txt"), "login-theme\n");
        Files.createDirectories(home.resolve("git"));
        completer = new PathCompleter(base, home);
    }

    @Test
    void findsTokenUnderCursor() {
        String text = "badge @plugins/lo, other";
        assertEquals(Optional.of(new Token(6, 17, "plugins/lo")), PathCompleter.tokenAt(text, 12));
        assertEquals(Optional.empty(), PathCompleter.tokenAt(text, 3));
        assertEquals(Optional.of(new Token(0, 1, "")), PathCompleter.tokenAt("@", 1));
    }

    @Test
    void listsDirectoriesFirstAndHidesDotEntries() {
        assertEquals(
                List.of(new Candidate("plugins", true), new Candidate("plugins.txt", false)), completer.candidates(""));
        assertEquals(List.of(new Candidate(".hidden", true)), completer.candidates("."));
    }

    @Test
    void filtersByLastSegment() {
        assertEquals(
                List.of(new Candidate("login-theme", true), new Candidate("login-utils", true)),
                completer.candidates("plugins/LOG"));
        assertTrue(completer.candidates("missing/").isEmpty());
    }

    @Test
    void resolvesHomeAndRelativePaths() {
        assertEquals(home.resolve("git"), completer.resolve("~/git"));
        assertEquals(base.resolve("plugins"), completer.resolve("plugins/../plugins"));
        assertEquals(List.of(new Candidate("git", true)), completer.candidates("~/"));
    }

    @Test
    void choicesReplaceThePathAfterTheMarker() {
        assertEquals(
                Optional.of(new InputCompletion.Span(7, 17, "plugins/lo")), completer.spanAt("badge @plugins/lo", 12));
        assertEquals(
                List.of(
                        new InputCompletion.Choice("plugins/login-theme/", "login-theme/", true),
                        new InputCompletion.Choice("plugins/login-utils/", "login-utils/", true)),
                completer.choices(new InputCompletion.Span(7, 17, "plugins/lo")));
        assertEquals(
                List.of(new InputCompletion.Choice("plugins.txt", "plugins.txt", false)),
                completer.choices(new InputCompletion.Span(1, 6, "plugins.")));
    }
}
