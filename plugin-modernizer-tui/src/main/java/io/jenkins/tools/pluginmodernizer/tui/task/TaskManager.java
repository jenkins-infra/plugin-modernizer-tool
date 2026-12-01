package io.jenkins.tools.pluginmodernizer.tui.task;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Run tasks in the background and route log lines to the task that produced them
 */
public final class TaskManager implements AutoCloseable {

    private static final int MAX_GLOBAL_LOG_LINES = 500;

    private final ExecutorService executor;
    private final List<Task> tasks = new CopyOnWriteArrayList<>();
    private final LogBuffer globalLogs = new LogBuffer(MAX_GLOBAL_LOG_LINES);
    private final ThreadLocal<Task> current = new ThreadLocal<>();
    private final AtomicInteger ids = new AtomicInteger();

    /**
     * @param parallelism maximum number of tasks running at the same time
     */
    public TaskManager(int parallelism) {
        this.executor = Executors.newFixedThreadPool(
                parallelism,
                Thread.ofPlatform().name("modernizer-task-", 1).daemon(true).factory());
    }

    /**
     * Queue a task
     * @param name name displayed in the task list
     * @param work returns true on success
     * @return the queued task
     */
    public Task submit(String name, Callable<Boolean> work) {
        Task task = new Task(ids.incrementAndGet(), name);
        tasks.add(task);
        executor.submit(() -> run(task, work));
        return task;
    }

    /**
     * Append a log line to the task running on the calling thread, or to the global logs
     * @param line the formatted line
     */
    public void log(String line) {
        Task task = current.get();
        (task != null ? task.logs() : globalLogs).add(line);
    }

    public List<Task> tasks() {
        return List.copyOf(tasks);
    }

    public LogBuffer globalLogs() {
        return globalLogs;
    }

    public boolean hasRunningTasks() {
        return tasks.stream().anyMatch(task -> !task.status().isDone());
    }

    private void run(Task task, Callable<Boolean> work) {
        current.set(task);
        task.started();
        try {
            task.ended(work.call() ? TaskStatus.SUCCEEDED : TaskStatus.FAILED);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            task.ended(TaskStatus.CANCELLED);
        } catch (Exception e) {
            task.logs().add("ERROR " + e.getMessage());
            task.ended(TaskStatus.FAILED);
        } finally {
            current.remove();
        }
    }

    /**
     * Interrupt running tasks, drop queued ones and wait for the running ones to stop
     * @param timeout maximum time to wait
     * @return true if all tasks stopped in time
     */
    public boolean shutdown(Duration timeout) {
        executor.shutdownNow();
        tasks.stream().filter(task -> !task.status().isDone()).forEach(task -> task.ended(TaskStatus.CANCELLED));
        try {
            return executor.awaitTermination(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    @Override
    public void close() {
        shutdown(Duration.ZERO);
    }
}
