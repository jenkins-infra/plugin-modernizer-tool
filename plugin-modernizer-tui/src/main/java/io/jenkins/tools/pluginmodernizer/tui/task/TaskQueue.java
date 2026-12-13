package io.jenkins.tools.pluginmodernizer.tui.task;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import java.util.function.IntFunction;

/**
 * Run tasks one at a time, in queue order, on a single background thread.
 * <p>
 * Log lines are routed to the running task. One task runs at a time because the core services share
 * one configuration and are not safe for concurrent plugin processing.
 */
public final class TaskQueue implements AutoCloseable {

    private static final int MAX_GLOBAL_LOG_LINES = 500;

    private final List<Task> tasks = new ArrayList<>();
    private final LogBuffer globalLogs = new LogBuffer(MAX_GLOBAL_LOG_LINES);
    private final AtomicInteger ids = new AtomicInteger();
    /** Incremented when a task is added, moved, removed or changes status */
    private final AtomicLong changes = new AtomicLong();

    private final Thread worker;
    private static final ThreadLocal<Boolean> SILENT = ThreadLocal.withInitial(() -> false);

    /**
     * Run work whose outcome is shown in its own pane, so its log lines go to neither a task nor the global logs
     */
    public static Runnable silent(Runnable work) {
        return () -> {
            SILENT.set(true);
            work.run();
        };
    }

    private volatile Task running;
    private boolean closed;

    public TaskQueue() {
        this.worker = Thread.ofPlatform().name("modernizer-queue").daemon(true).unstarted(this::work);
        this.worker.start();
    }

    /**
     * Add a task at the end of the queue
     * @param name name displayed in the task list
     * @param work returns true on success
     * @return the queued task
     */
    public Task submit(String name, Callable<Boolean> work) {
        return submit(name, null, work);
    }

    /**
     * Add a task at the end of the queue
     * @param name name displayed in the task list
     * @param spec what the task does, to queue it again in a later session, null if it cannot be
     * @param work returns true on success
     * @return the queued task
     */
    public synchronized Task submit(String name, TaskSpec spec, Callable<Boolean> work) {
        if (closed) {
            throw new IllegalStateException("Queue is closed");
        }
        Task task = new Task(ids.incrementAndGet(), name, spec, work, this::changed);
        tasks.add(task);
        changed();
        notifyAll();
        return task;
    }

    /**
     * Add the tasks of a previous session before the queued ones. None of them runs: those that were queued or running
     * are interrupted and can be restarted.
     * @param saved the tasks, in queue order
     * @param works the work of a task, to restart it
     * @param logs reads the logs of a task by id, called on first use of its logs
     */
    public synchronized void restore(
            List<SavedTask> saved, Function<TaskSpec, Callable<Boolean>> works, IntFunction<List<String>> logs) {
        List<Task> restored = new ArrayList<>();
        for (SavedTask task : saved) {
            Callable<Boolean> work = task.spec() == null
                    ? () -> {
                        throw new IllegalStateException("The task cannot be restarted");
                    }
                    : works.apply(task.spec());
            restored.add(new Task(task, work, () -> logs.apply(task.id()), this::changed));
            ids.accumulateAndGet(task.id(), Math::max);
        }
        tasks.addAll(0, restored);
        changed();
    }

    /**
     * @return a number that changes when a task is added, moved, removed or changes status
     */
    public long changes() {
        return changes.get();
    }

    /**
     * Queue a finished task again as a new task with the same name and work
     * @param task the finished task
     * @return the new task, or empty if the task is queued or running
     */
    public synchronized Optional<Task> restart(Task task) {
        if (!task.status().isDone()) {
            return Optional.empty();
        }
        return Optional.of(submit(task.name(), task.spec(), task.work()));
    }

    /**
     * Append a log line to the running task, or to the global logs when the queue is idle
     * @param line the formatted line
     */
    public void log(String line) {
        if (SILENT.get()) {
            return;
        }
        Task task = running;
        (task != null ? task.logs() : globalLogs).add(line);
    }

    /**
     * @return all tasks, in queue order
     */
    public synchronized List<Task> tasks() {
        return List.copyOf(tasks);
    }

    public Optional<Task> running() {
        return Optional.ofNullable(running);
    }

    public synchronized long count(TaskStatus status) {
        return tasks.stream().filter(task -> task.status() == status).count();
    }

    public LogBuffer globalLogs() {
        return globalLogs;
    }

    /**
     * Skip a queued task, or ask a running task to stop.
     * The core does not check interruptions, so a running task may keep working until its plugin is processed.
     * @param task the task
     * @return false if the task is already done
     */
    public synchronized boolean cancel(Task task) {
        switch (task.status()) {
            case QUEUED -> task.ended(TaskStatus.CANCELLED);
            case RUNNING -> {
                task.cancelling();
                if (task == running) {
                    worker.interrupt();
                }
            }
            case CANCELLING -> {
                // Already requested
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    /**
     * Remove a queued or finished task from the list
     * @param task the task
     * @return false if the task is running
     */
    public synchronized boolean remove(Task task) {
        if (task.status() == TaskStatus.RUNNING || task.status() == TaskStatus.CANCELLING) {
            return false;
        }
        task.ended(TaskStatus.CANCELLED);
        boolean removed = tasks.remove(task);
        changed();
        return removed;
    }

    /**
     * Remove all finished tasks
     * @return the number of removed tasks
     */
    public synchronized int clearFinished() {
        int before = tasks.size();
        tasks.removeIf(task -> task.status().isDone());
        changed();
        return before - tasks.size();
    }

    /**
     * Swap a queued task with the previous or next queued task
     * @param task the queued task
     * @param delta negative to run it earlier, positive to run it later
     * @return true if the task moved
     */
    public synchronized boolean move(Task task, int delta) {
        if (task.status() != TaskStatus.QUEUED || delta == 0) {
            return false;
        }
        int from = tasks.indexOf(task);
        int step = delta < 0 ? -1 : 1;
        for (int i = from + step; i >= 0 && i < tasks.size(); i += step) {
            if (tasks.get(i).status() == TaskStatus.QUEUED) {
                tasks.set(from, tasks.get(i));
                tasks.set(i, task);
                changed();
                return true;
            }
        }
        return false;
    }

    /**
     * Mark the queued and running tasks interrupted, stop the running one and wait for it to stop
     * @param timeout maximum time to wait
     * @return true if the worker stopped in time
     */
    public boolean shutdown(Duration timeout) {
        synchronized (this) {
            closed = true;
            tasks.forEach(Task::interrupt);
            notifyAll();
        }
        worker.interrupt();
        try {
            worker.join(timeout);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return !worker.isAlive();
    }

    @Override
    public void close() {
        shutdown(Duration.ZERO);
    }

    private void work() {
        while (true) {
            Task task;
            synchronized (this) {
                task = next();
                while (!closed && task == null) {
                    try {
                        wait();
                    } catch (InterruptedException e) {
                        // Woken by shutdown
                    }
                    task = next();
                }
                if (closed) {
                    return;
                }
                running = task;
                task.started();
            }
            execute(task);
            synchronized (this) {
                running = null;
                // Clear an interrupt sent to cancel the task that just ended
                Thread.interrupted();
            }
        }
    }

    private void changed() {
        changes.incrementAndGet();
    }

    private Task next() {
        return tasks.stream()
                .filter(task -> task.status() == TaskStatus.QUEUED)
                .findFirst()
                .orElse(null);
    }

    private static void execute(Task task) {
        try {
            task.ended(task.work().call() ? TaskStatus.SUCCEEDED : TaskStatus.FAILED);
        } catch (InterruptedException e) {
            task.ended(TaskStatus.CANCELLED);
        } catch (Exception | LinkageError | StackOverflowError | AssertionError e) {
            // Errors such as a class missing from the native image must not kill the worker and stall the queue
            task.logs().add("ERROR " + (e.getMessage() == null ? e.getClass().getName() : e.getMessage()));
            task.ended(TaskStatus.FAILED);
        }
    }
}
