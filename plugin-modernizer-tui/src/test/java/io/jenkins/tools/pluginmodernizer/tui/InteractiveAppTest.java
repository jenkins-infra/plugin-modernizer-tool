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
}
