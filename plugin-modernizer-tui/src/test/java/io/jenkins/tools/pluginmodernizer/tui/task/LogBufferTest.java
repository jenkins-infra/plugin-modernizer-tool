package io.jenkins.tools.pluginmodernizer.tui.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class LogBufferTest {

    @Test
    void readsRestoredLinesOnFirstUse() {
        AtomicInteger reads = new AtomicInteger();
        LogBuffer buffer = new LogBuffer(2, () -> {
            reads.incrementAndGet();
            return List.of("a", "b", "c");
        });
        assertEquals(0, reads.get());
        assertEquals(0, buffer.version());

        assertEquals(List.of("b", "c"), buffer.snapshot());
        assertEquals(List.of("b", "c"), buffer.snapshot());
        assertEquals(1, reads.get());
        assertEquals(0, buffer.version());

        buffer.add("d");
        assertEquals(List.of("c", "d"), buffer.snapshot());
        assertEquals(1, buffer.version());
    }

    @Test
    void clearSkipsRestoredLines() {
        AtomicInteger reads = new AtomicInteger();
        LogBuffer buffer = new LogBuffer(10, () -> {
            reads.incrementAndGet();
            return List.of("old");
        });
        buffer.clear();
        assertTrue(buffer.snapshot().isEmpty());
        assertEquals(0, reads.get());
        assertEquals(1, buffer.version());
    }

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
