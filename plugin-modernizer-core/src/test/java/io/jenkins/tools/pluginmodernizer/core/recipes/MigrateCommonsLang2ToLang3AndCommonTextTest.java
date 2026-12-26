package io.jenkins.tools.pluginmodernizer.core.recipes;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class MigrateCommonsLang2ToLang3AndCommonTextTest {
    @Test
    void declaresCommonsTextDependencyForEveryMigratedType() throws Exception {
        String recipe =
                Files.readString(Path.of("src/main/resources/META-INF/rewrite/recipes.yml"), StandardCharsets.UTF_8);

        assertTrue(recipe.contains("onlyIfUsing: org.apache.commons.lang.StringEscapeUtils"));
        assertTrue(recipe.contains("onlyIfUsing: org.apache.commons.lang.WordUtils"));
        assertTrue(recipe.contains("onlyIfUsing: org.apache.commons.lang3.WordUtils"));
        assertTrue(recipe.contains("onlyIfUsing: org.apache.commons.lang3.StringEscapeUtils"));
    }
}
