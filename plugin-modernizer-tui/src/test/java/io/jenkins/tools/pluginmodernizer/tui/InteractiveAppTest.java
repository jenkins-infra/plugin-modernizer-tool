package io.jenkins.tools.pluginmodernizer.tui;

import static org.junit.jupiter.api.Assertions.assertEquals;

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
    void keepsShortPaths() {
        assertEquals("/cache/git/sources", InteractiveApp.shortenLeft("/cache/git/sources", 20));
    }

    @Test
    void shortensLongPathsFromTheLeft() {
        assertEquals("…he/git/sources", InteractiveApp.shortenLeft("/home/user/.cache/git/sources", 15));
    }
}
