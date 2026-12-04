package io.jenkins.tools.pluginmodernizer.tui.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class LogBufferTest {

    @Test
    void clearRemovesAllLinesAndKeepsNewOnes() {
        LogBuffer buffer = new LogBuffer(10);
        buffer.add("first");
        buffer.add("second");

        buffer.clear();
        assertTrue(buffer.snapshot().isEmpty());

        buffer.add("third");
        assertEquals(List.of("third"), buffer.snapshot());
    }

    @Test
    void clearOnEmptyBufferIsNoOp() {
        LogBuffer buffer = new LogBuffer(10);

        buffer.clear();

        assertTrue(buffer.snapshot().isEmpty());
    }
}
