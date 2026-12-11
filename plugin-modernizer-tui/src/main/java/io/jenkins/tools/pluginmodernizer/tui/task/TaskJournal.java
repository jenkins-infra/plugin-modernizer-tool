package io.jenkins.tools.pluginmodernizer.tui.task;

import java.time.Duration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Keep the task list in a {@link TaskStore} so it survives a restart of the terminal UI.
 * <p>
 * The list is saved in the background when it changes. The logs of a task are saved once it ends, one file per task,
 * so a long history is not read at startup: the logs of a restored task are read when it is first shown.
 */
public final class TaskJournal implements AutoCloseable {

    private static final Duration SAVE_INTERVAL = Duration.ofSeconds(1);

    private final TaskQueue queue;
    private final TaskStore store;
    private final ScheduledExecutorService saver;

    /** {@link TaskQueue#changes()} when the list was last saved */
    private long savedChanges;
    /** {@link LogBuffer#version()} of the saved logs, by task id */
    private final Map<Integer, Long> savedLogs = new HashMap<>();

    private TaskJournal(TaskQueue queue, TaskStore store) {
        this.queue = queue;
        this.store = store;
        this.saver = Executors.newSingleThreadScheduledExecutor(
                Thread.ofPlatform().name("modernizer-journal").daemon(true).factory());
    }

    /**
     * Restore the tasks of the previous session into the queue, then save its changes in the background
     * @param queue a queue without tasks
     * @param store where the tasks are kept
     * @param works the work of a restored task, to restart it
     * @return the journal, to close after the queue is shut down
     */
    public static TaskJournal open(TaskQueue queue, TaskStore store, Function<TaskSpec, Callable<Boolean>> works) {
        TaskJournal journal = new TaskJournal(queue, store);
        journal.restore(works);
        journal.saver.scheduleWithFixedDelay(
                journal::saveQuietly, SAVE_INTERVAL.toMillis(), SAVE_INTERVAL.toMillis(), TimeUnit.MILLISECONDS);
        return journal;
    }

    private synchronized void restore(Function<TaskSpec, Callable<Boolean>> works) {
        List<SavedTask> saved = store.loadTasks();
        queue.restore(saved, works, store::loadLogs);
        Set<Integer> ids = saved.stream().map(SavedTask::id).collect(Collectors.toSet());
        store.pruneLogs(ids);
        // The logs on disk match the restored tasks until they change
        ids.forEach(id -> savedLogs.put(id, 0L));
        savedChanges = queue.changes();
    }

    /**
     * Save the task list if it changed, the logs of the tasks that ended, and delete the logs of removed tasks
     */
    public synchronized void save() {
        long changes = queue.changes();
        List<Task> tasks = queue.tasks();
        if (changes != savedChanges) {
            store.saveTasks(tasks.stream().map(Task::save).toList());
            savedChanges = changes;
        }
        Set<Integer> current = new HashSet<>();
        for (Task task : tasks) {
            current.add(task.id());
            if (!task.status().isDone()) {
                continue;
            }
            long version = task.logs().version();
            Long saved = savedLogs.get(task.id());
            if (saved == null || saved != version) {
                store.saveLogs(task.id(), task.logs().snapshot());
                savedLogs.put(task.id(), version);
            }
        }
        savedLogs.keySet().removeIf(id -> {
            if (current.contains(id)) {
                return false;
            }
            store.deleteLogs(id);
            return true;
        });
    }

    /**
     * Stop saving in the background and save a last time. Call it once the queue is shut down so the tasks that were
     * queued or running are saved as interrupted, with their logs.
     */
    @Override
    public void close() {
        saver.shutdown();
        try {
            saver.awaitTermination(SAVE_INTERVAL.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        save();
    }

    private void saveQuietly() {
        try {
            save();
        } catch (RuntimeException e) {
            // A failed save must not stop the next ones, the store reports its own errors
        }
    }
}
