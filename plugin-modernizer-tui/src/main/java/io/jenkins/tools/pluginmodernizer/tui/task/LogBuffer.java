package io.jenkins.tools.pluginmodernizer.tui.task;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/**
 * Thread-safe buffer keeping the last log lines
 */
public final class LogBuffer {

    private final int capacity;
    private final Deque<String> lines;

    public LogBuffer(int capacity) {
        this.capacity = capacity;
        this.lines = new ArrayDeque<>(capacity);
    }

    public synchronized void add(String line) {
        if (lines.size() == capacity) {
            lines.removeFirst();
        }
        lines.addLast(line);
    }

    public synchronized List<String> snapshot() {
        return List.copyOf(lines);
    }
}
