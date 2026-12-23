package io.jenkins.tools.pluginmodernizer.core.model;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Health score of one plugin with the details of each category.
 * <p>
 * Read from the JSON tree of the health score API rather than mapped to classes: the full payload is large and only
 * one plugin is needed at a time, and a tree needs no reflection in the native image.
 *
 * @param value total score, null if unknown
 * @param categories categories, worst first then by weight
 */
public record HealthScoreDetails(Double value, List<PluginStatus.HealthCategory> categories) {

    public HealthScoreDetails {
        categories = List.copyOf(categories);
    }

    /**
     * @param scores the {@code plugins} object of the health score API
     * @param plugin the plugin name
     * @return the score of the plugin, empty if it has none
     */
    public static Optional<HealthScoreDetails> from(JsonObject scores, String plugin) {
        JsonElement entry = scores.get(plugin);
        if (entry == null || !entry.isJsonObject()) {
            return Optional.empty();
        }
        JsonObject score = entry.getAsJsonObject();
        List<PluginStatus.HealthCategory> categories = new ArrayList<>();
        JsonElement details = score.get("details");
        if (details != null && details.isJsonObject()) {
            for (Map.Entry<String, JsonElement> category :
                    details.getAsJsonObject().entrySet()) {
                if (category.getValue().isJsonObject()) {
                    categories.add(
                            category(category.getKey(), category.getValue().getAsJsonObject()));
                }
            }
        }
        categories.sort(Comparator.comparingDouble(PluginStatus.HealthCategory::value)
                .thenComparing(Comparator.comparingDouble(PluginStatus.HealthCategory::weight)
                        .reversed())
                .thenComparing(PluginStatus.HealthCategory::name));
        return Optional.of(new HealthScoreDetails(number(score, "value"), categories));
    }

    private static PluginStatus.HealthCategory category(String name, JsonObject category) {
        List<String> missing = new ArrayList<>();
        List<String> reasons = new ArrayList<>();
        List<String> resolutions = new ArrayList<>();
        JsonElement components = category.get("components");
        if (components != null && components.isJsonArray()) {
            for (JsonElement component : components.getAsJsonArray()) {
                if (component.isJsonObject()) {
                    // Reasons of the components that miss points explain the score, keep them first
                    JsonObject object = component.getAsJsonObject();
                    Double value = number(object, "value");
                    List<String> componentReasons = strings(object.get("reasons"));
                    if (value != null && value < 100) {
                        missing.addAll(componentReasons);
                    } else {
                        reasons.addAll(componentReasons);
                    }
                    resolutions.addAll(resolutions(object.get("resolutions")));
                }
            }
        }
        missing.addAll(reasons);
        Double value = number(category, "value");
        Double weight = number(category, "weight");
        return new PluginStatus.HealthCategory(
                name, value == null ? 0 : value, weight == null ? 0 : weight, missing, resolutions);
    }

    private static Double number(JsonObject object, String member) {
        JsonElement value = object.get(member);
        return value != null
                        && value.isJsonPrimitive()
                        && value.getAsJsonPrimitive().isNumber()
                ? value.getAsDouble()
                : null;
    }

    private static List<String> strings(JsonElement array) {
        List<String> values = new ArrayList<>();
        if (array != null && array.isJsonArray()) {
            for (JsonElement value : array.getAsJsonArray()) {
                if (value.isJsonPrimitive()) {
                    values.add(value.getAsString());
                }
            }
        }
        return values;
    }

    /**
     * Resolutions are links with a text, or plain strings
     */
    private static List<String> resolutions(JsonElement array) {
        List<String> values = new ArrayList<>();
        if (array == null || !array.isJsonArray()) {
            return values;
        }
        for (JsonElement value : (JsonArray) array) {
            if (value.isJsonPrimitive()) {
                values.add(value.getAsString());
            } else if (value.isJsonObject()) {
                JsonObject link = value.getAsJsonObject();
                String text = link.has("text") ? link.get("text").getAsString() : null;
                String url = link.has("link") ? link.get("link").getAsString() : null;
                if (text != null && url != null && !text.equals(url)) {
                    values.add(text + " " + url);
                } else if (url != null) {
                    values.add(url);
                } else if (text != null) {
                    values.add(text);
                }
            }
        }
        return values;
    }
}
