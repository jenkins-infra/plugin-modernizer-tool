package io.jenkins.tools.pluginmodernizer.core.recipes;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.jenkins.tools.pluginmodernizer.core.model.DetachedPlugins;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;

@Isolated
class DetachedPluginLocaleTest {
    @Test
    void resolvesPluginIdsInTurkishLocale() {
        Locale original = Locale.getDefault();
        Locale display = Locale.getDefault(Locale.Category.DISPLAY);
        Locale format = Locale.getDefault(Locale.Category.FORMAT);
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            assertEquals(DetachedPlugins.JUNIT, AddDetachedPluginDependency.detachedPlugin("junit"));
            assertEquals(DetachedPlugins.MATRIX_AUTH, AddDetachedPluginDependency.detachedPlugin("matrix-auth"));
        } finally {
            Locale.setDefault(original);
            Locale.setDefault(Locale.Category.DISPLAY, display);
            Locale.setDefault(Locale.Category.FORMAT, format);
        }
    }
}
