package io.jenkins.tools.pluginmodernizer.tui.task;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.Callable;

/**
 * Unit of work started from the terminal UI, with its own logs
 */
public final class Task {

    private static final int MAX_LOG_LINES = 2000;

    private final int id;
    private final String name;
    private final Callable<Boolean> work;
    private final LogBuffer logs = new LogBuffer(MAX_LOG_LINES);
    private volatile TaskStatus status = TaskStatus.QUEUED;
    private volatile Instant startedAt;
    private volatile Instant endedAt;

    Task(int id, String name, Callable<Boolean> work) {
        this.id = id;
        this.name = name;
        this.work = work;
    }

    public int id() {
        return id;
    }

    public String name() {
        return name;
    }

    public TaskStatus status() {
        return status;
    }

    public LogBuffer logs() {
        return logs;
    }

    /**
     * @return time spent running, up to now for a running task
     */
    public Duration elapsed() {
        Instant start = startedAt;
        if (start == null) {
            return Duration.ZERO;
        }
        Instant end = endedAt;
        return Duration.between(start, end == null ? Instant.now() : end);
    }

    /**
     * @return false for a task skipped before it ran
     */
    public boolean hasStarted() {
        return startedAt != null;
    }

    Callable<Boolean> work() {
        return work;
    }

    synchronized void started() {
        startedAt = Instant.now();
        status = TaskStatus.RUNNING;
    }

    synchronized void cancelling() {
        if (status == TaskStatus.RUNNING) {
            status = TaskStatus.CANCELLING;
        }
    }

    /**
     * The first final status wins, and a task being cancelled ends cancelled whatever its result
     */
    synchronized void ended(TaskStatus result) {
        if (status.isDone()) {
            return;
        }
        endedAt = Instant.now();
        status = status == TaskStatus.CANCELLING ? TaskStatus.CANCELLED : result;
    }
}
