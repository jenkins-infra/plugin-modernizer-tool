package io.jenkins.tools.pluginmodernizer.tui.task;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.function.Supplier;

/**
 * Thread-safe buffer keeping the last log lines
 */
public final class LogBuffer {

    private final int capacity;
    private final Deque<String> lines;
    /** Reads the lines of a restored task on first use, null once read */
    private Supplier<List<String>> loader;
    /** Incremented on each change, to save the lines only when they changed */
    private long version;

    public LogBuffer(int capacity) {
        this(capacity, null);
    }

    LogBuffer(int capacity, Supplier<List<String>> loader) {
        this.capacity = capacity;
        this.lines = new ArrayDeque<>(capacity);
        this.loader = loader;
    }

    public synchronized void add(String line) {
        load();
        append(line);
        version++;
    }

    /**
     * Remove all the lines, new lines are kept from then on
     */
    public synchronized void clear() {
        loader = null;
        lines.clear();
        version++;
    }

    public synchronized List<String> snapshot() {
        load();
        return List.copyOf(lines);
    }

    /**
     * @return a number that changes when lines are added or cleared, 0 for unchanged restored lines
     */
    public synchronized long version() {
        return version;
    }

    private void load() {
        if (loader == null) {
            return;
        }
        Supplier<List<String>> restored = loader;
        loader = null;
        restored.get().forEach(this::append);
    }

    private void append(String line) {
        if (lines.size() == capacity) {
            lines.removeFirst();
        }
        lines.addLast(line);
    }
}
