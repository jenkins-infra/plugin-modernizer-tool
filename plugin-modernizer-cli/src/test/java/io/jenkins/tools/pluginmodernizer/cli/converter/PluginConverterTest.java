package io.jenkins.tools.pluginmodernizer.cli.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import io.jenkins.tools.pluginmodernizer.core.model.Plugin;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Test for {@link PluginConverter}.
 */
public class PluginConverterTest {

    private final PluginConverter converter = new PluginConverter();

    @Test
    void trimsWhitespaceAroundPluginName() {
        Plugin plugin = converter.convert("  git  ");
        assertEquals("git", plugin.getName());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "\t"})
    void returnsNullForBlankValues(String value) {
        assertNull(converter.convert(value));
    }
}
