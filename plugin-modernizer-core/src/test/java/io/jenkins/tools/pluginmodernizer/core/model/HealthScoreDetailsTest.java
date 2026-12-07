package io.jenkins.tools.pluginmodernizer.core.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.List;
import org.junit.jupiter.api.Test;

class HealthScoreDetailsTest {

    private static final JsonObject SCORES = JsonParser.parseString("""
            {
              "my-plugin": {
                "value": 76,
                "details": {
                  "security": {
                    "value": 100.0, "weight": 1.0,
                    "components": [{"value": 100, "weight": 1.0, "reasons": ["No advisory."], "resolutions": []}]
                  },
                  "repository-configuration": {
                    "value": 40.0, "weight": 0.5,
                    "components": [
                      {"value": 100, "weight": 20.0, "reasons": ["Code owners found."], "resolutions": []},
                      {"value": 0, "weight": 50.0, "reasons": ["Jenkinsfile not detected."],
                       "resolutions": [{"text": "See how to add a Jenkinsfile", "link": "https://www.jenkins.io/jf/"}]}
                    ]
                  },
                  "documentation": {
                    "value": 40.0, "weight": 0.8,
                    "components": [
                      {"value": 0, "weight": 4.0, "reasons": ["No index.jelly."],
                       "resolutions": [{"text": "https://www.jenkins.io/doc/", "link": "https://www.jenkins.io/doc/"}]}
                    ]
                  }
                }
              },
              "no-details": {"value": 12}
            }
            """).getAsJsonObject();

    @Test
    void readsTheScoreWorstCategoriesFirst() {
        HealthScoreDetails details =
                HealthScoreDetails.from(SCORES, "my-plugin").orElseThrow();

        assertEquals(76.0, details.value());
        assertEquals(
                List.of("documentation", "repository-configuration", "security"),
                details.categories().stream()
                        .map(PluginStatus.HealthCategory::name)
                        .toList());
        PluginStatus.HealthCategory repository = details.categories().get(1);
        assertEquals(40.0, repository.value());
        assertEquals(List.of("Jenkinsfile not detected.", "Code owners found."), repository.reasons());
        assertEquals(List.of("See how to add a Jenkinsfile https://www.jenkins.io/jf/"), repository.resolutions());
        assertEquals(
                List.of("https://www.jenkins.io/doc/"),
                details.categories().get(0).resolutions());
        assertTrue(details.categories().get(2).isMax());
    }

    @Test
    void toleratesMissingDetails() {
        HealthScoreDetails details =
                HealthScoreDetails.from(SCORES, "no-details").orElseThrow();
        assertEquals(12.0, details.value());
        assertTrue(details.categories().isEmpty());
    }

    @Test
    void isEmptyForUnknownPlugin() {
        assertTrue(HealthScoreDetails.from(SCORES, "unknown").isEmpty());
    }
}
