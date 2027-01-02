package io.jenkins.tools.pluginmodernizer.cli.converter;

import io.jenkins.tools.pluginmodernizer.core.config.Settings;
import io.jenkins.tools.pluginmodernizer.core.model.Recipe;
import io.jenkins.tools.pluginmodernizer.core.utils.TemplateUtils;
import java.util.Iterator;
import picocli.CommandLine;

/**
 * Custom converter for Recipe interface.
 */
public final class RecipeConverter implements CommandLine.ITypeConverter<Recipe>, Iterable<String> {
    @Override
    public Recipe convert(String value) {
        return Settings.AVAILABLE_RECIPES.stream()
                // Compare without and without the FQDN prefix
                .filter(recipe -> matchesName(recipe.getName(), value))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Invalid recipe name: " + value));
    }

    static boolean matchesName(String name, String value) {
        return name.equals(value) || TemplateUtils.shortRecipeName(name).equals(value);
    }

    @Override
    public Iterator<String> iterator() {
        return Settings.AVAILABLE_RECIPES.stream()
                .map(r -> TemplateUtils.shortRecipeName(r.getName()))
                .iterator();
    }
}
