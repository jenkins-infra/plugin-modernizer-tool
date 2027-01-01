package io.jenkins.tools.pluginmodernizer.cli.converter;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class RecipeConverterTest {
    @Test
    void matchesOnlyTheLiteralLeadingPackage() {
        String builtIn = "io.jenkins.tools.pluginmodernizer.Example";
        String thirdParty = "other.io.jenkins.tools.pluginmodernizer.Example";
        assertTrue(RecipeConverter.matchesName(builtIn, "Example"));
        assertTrue(RecipeConverter.matchesName(thirdParty, thirdParty));
        assertFalse(RecipeConverter.matchesName(thirdParty, "other.Example"));
    }
}
