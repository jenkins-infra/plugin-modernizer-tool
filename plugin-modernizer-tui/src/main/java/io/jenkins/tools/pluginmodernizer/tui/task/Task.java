package io.jenkins.tools.pluginmodernizer.tui.task;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.Supplier;

/**
 * Unit of work started from the terminal UI, with its own logs
 */
public final class Task {

    private static final int MAX_LOG_LINES = 2000;

    private final int id;
    private final String name;
    private final TaskSpec spec;
    private final Callable<Boolean> work;
    private final LogBuffer logs;
    /** Tells the queue that the status changed */
    private final Runnable onChange;

    private volatile TaskStatus status = TaskStatus.QUEUED;
    private volatile Instant startedAt;
    private volatile Instant endedAt;

    Task(int id, String name, TaskSpec spec, Callable<Boolean> work, Runnable onChange) {
        this.id = id;
        this.name = name;
        this.spec = spec;
        this.work = work;
        this.logs = new LogBuffer(MAX_LOG_LINES);
        this.onChange = onChange;
    }

    /**
     * A task of a previous session. A task that was queued or running is interrupted.
     * @param logs reads the logs on first use
     */
    Task(SavedTask saved, Callable<Boolean> work, Supplier<List<String>> logs, Runnable onChange) {
        this.id = saved.id();
        this.name = saved.name();
        this.spec = saved.spec();
        this.work = work;
        this.logs = new LogBuffer(MAX_LOG_LINES, logs);
        this.onChange = onChange;
        this.status = saved.status().isDone() ? saved.status() : TaskStatus.INTERRUPTED;
        this.startedAt = saved.startedAt();
        // The end of a task interrupted by a crash is unknown
        this.endedAt = saved.endedAt() != null ? saved.endedAt() : saved.startedAt();
    }

    public int id() {
        return id;
    }

    public String name() {
        return name;
    }

    /**
     * @return what the task does, null for a task that cannot be queued again after a restart
     */
    public TaskSpec spec() {
        return spec;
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

    /**
     * @return the task as written to disk, without its logs
     */
    public synchronized SavedTask save() {
        return new SavedTask(id, name, status, spec, startedAt, endedAt);
    }

    Callable<Boolean> work() {
        return work;
    }

    synchronized void started() {
        startedAt = Instant.now();
        status = TaskStatus.RUNNING;
        onChange.run();
    }

    synchronized void cancelling() {
        if (status == TaskStatus.RUNNING) {
            status = TaskStatus.CANCELLING;
            onChange.run();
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
        onChange.run();
    }

    /**
     * End a queued or running task because the terminal UI closes, so it can be restarted in the next session
     */
    synchronized void interrupt() {
        if (status.isDone()) {
            return;
        }
        endedAt = startedAt == null ? null : Instant.now();
        status = status == TaskStatus.CANCELLING ? TaskStatus.CANCELLED : TaskStatus.INTERRUPTED;
        onChange.run();
    }
}
