package io.jenkins.tools.pluginmodernizer.tui.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class TaskJournalTest {

    private static final TaskSpec SPEC = TaskSpec.fetchMetadata("git-client");

    @Test
    void savesTasksAndLogsAcrossSessions() throws Exception {
        MemoryStore store = new MemoryStore();

        TaskQueue first = new TaskQueue();
        TaskJournal journal = TaskJournal.open(first, store, spec -> () -> true);
        CountDownLatch release = new CountDownLatch(1);
        Task done = first.submit("done", SPEC, () -> {
            first.log("done line");
            return true;
        });
        awaitDone(done);
        Task running = first.submit("running", SPEC, () -> {
            first.log("running line");
            return release.await(5, TimeUnit.SECONDS);
        });
        Task queued = first.submit("queued", SPEC, () -> true);
        await(() -> running.logs().version() > 0);
        journal.save();
        assertEquals(List.of("done line"), store.logs.get(done.id()));
        assertFalse(store.logs.containsKey(running.id()));

        assertTrue(first.shutdown(Duration.ofSeconds(5)));
        journal.close();
        release.countDown();

        assertEquals(
                List.of(TaskStatus.SUCCEEDED, TaskStatus.INTERRUPTED, TaskStatus.INTERRUPTED),
                store.tasks.stream().map(SavedTask::status).toList());
        assertEquals(List.of("running line"), store.logs.get(running.id()));
        assertEquals(List.of(), store.logs.get(queued.id()));

        try (TaskQueue second = new TaskQueue()) {
            TaskJournal again = TaskJournal.open(second, store, spec -> () -> true);
            List<Task> tasks = second.tasks();
            assertEquals(
                    List.of("done", "running", "queued"),
                    tasks.stream().map(Task::name).toList());
            assertEquals(SPEC, tasks.get(1).spec());
            assertEquals(0, store.logReads);

            // Unchanged restored logs are neither read nor written again
            again.save();
            assertEquals(0, store.logReads);
            assertEquals(List.of("running line"), tasks.get(1).logs().snapshot());
            assertEquals(1, store.logReads);

            second.remove(tasks.get(0));
            tasks.get(1).logs().clear();
            again.close();
            assertFalse(store.logs.containsKey(done.id()));
            assertEquals(List.of(), store.logs.get(running.id()));
            assertEquals(
                    List.of("running", "queued"),
                    store.tasks.stream().map(SavedTask::name).toList());
        }
    }

    @Test
    void prunesLogsOfUnknownTasks() {
        MemoryStore store = new MemoryStore();
        store.tasks = List.of(new SavedTask(2, "kept", TaskStatus.FAILED, SPEC, null, null));
        store.logs.put(1, List.of("orphan"));
        store.logs.put(2, List.of("kept"));
        try (TaskQueue queue = new TaskQueue()) {
            TaskJournal.open(queue, store, spec -> () -> true).close();
        }
        assertEquals(Set.of(2), store.logs.keySet());
    }

    private static void awaitDone(Task task) throws InterruptedException {
        await(() -> task.status().isDone());
    }

    private static void await(java.util.function.BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("Timeout");
            }
            Thread.sleep(10);
        }
    }

    private static final class MemoryStore implements TaskStore {
        private volatile List<SavedTask> tasks = List.of();
        private final Map<Integer, List<String>> logs = new HashMap<>();
        private int logReads;

        @Override
        public List<SavedTask> loadTasks() {
            return tasks;
        }

        @Override
        public void saveTasks(List<SavedTask> tasks) {
            this.tasks = new ArrayList<>(tasks);
        }

        @Override
        public synchronized List<String> loadLogs(int id) {
            logReads++;
            return logs.getOrDefault(id, List.of());
        }

        @Override
        public synchronized void saveLogs(int id, List<String> lines) {
            logs.put(id, lines);
        }

        @Override
        public synchronized void deleteLogs(int id) {
            logs.remove(id);
        }

        @Override
        public synchronized void pruneLogs(Set<Integer> keep) {
            logs.keySet().retainAll(keep);
        }
    }
}
