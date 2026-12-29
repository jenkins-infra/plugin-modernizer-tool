package io.jenkins.tools.pluginmodernizer.core.utils;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class JsonUtilsNestedArrayTest {
    @Test
    void ignoresNestedArrayOrder() {
        assertTrue(JsonUtils.equals("{\"items\":[[1,2],[3,4]]}", "{\"items\":[[4,3],[2,1]]}"));
        assertTrue(JsonUtils.equals(
                "{\"items\":[{\"values\":[1,2],\"name\":\"a\"}]}", "{\"items\":[{\"name\":\"a\",\"values\":[2,1]}]}"));
    }

    @Test
    void preservesDuplicateCountsAndFieldValues() {
        assertFalse(JsonUtils.equals("{\"items\":[[1,1,2]]}", "{\"items\":[[1,2,2]]}"));
        assertFalse(JsonUtils.equals("{\"items\":[[1],[1],[2]]}", "{\"items\":[[1],[2],[2]]}"));
        assertFalse(JsonUtils.equals("{\"items\":[{\"a\":1}]}", "{\"items\":[{\"b\":1}]}"));
    }
}
