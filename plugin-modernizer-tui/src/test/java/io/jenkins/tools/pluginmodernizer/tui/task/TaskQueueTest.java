package io.jenkins.tools.pluginmodernizer.tui.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class TaskQueueTest {

    @Test
    void runsTasksInOrderAndRoutesLogs() throws Exception {
        try (TaskQueue queue = new TaskQueue()) {
            queue.log("idle");
            List<String> order = new CopyOnWriteArrayList<>();
            Task first = queue.submit("first", () -> {
                order.add("first");
                queue.log("from first");
                return true;
            });
            Task second = queue.submit("second", () -> {
                order.add("second");
                queue.log("from second");
                return false;
            });
            awaitDone(first, second);

            assertEquals(List.of("first", "second"), order);
            assertEquals(TaskStatus.SUCCEEDED, first.status());
            assertEquals(TaskStatus.FAILED, second.status());
            assertEquals(List.of("from first"), first.logs().snapshot());
            assertEquals(List.of("from second"), second.logs().snapshot());
            assertEquals(List.of("idle"), queue.globalLogs().snapshot());
        }
    }

    @Test
    void failsTaskOnException() throws Exception {
        try (TaskQueue queue = new TaskQueue()) {
            Task task = queue.submit("boom", () -> {
                throw new IllegalStateException("boom");
            });
            awaitDone(task);
            assertEquals(TaskStatus.FAILED, task.status());
            assertEquals(List.of("ERROR boom"), task.logs().snapshot());
        }
    }

    @Test
    void keepsRunningTasksAfterAnError() throws Exception {
        try (TaskQueue queue = new TaskQueue()) {
            Task broken = queue.submit("broken", () -> {
                throw new NoClassDefFoundError("missing/Class");
            });
            Task next = queue.submit("next", () -> true);
            awaitDone(broken, next);
            assertEquals(TaskStatus.FAILED, broken.status());
            assertEquals(List.of("ERROR missing/Class"), broken.logs().snapshot());
            assertEquals(TaskStatus.SUCCEEDED, next.status());
        }
    }

    @Test
    void restartsFinishedTaskOnly() throws Exception {
        try (TaskQueue queue = new TaskQueue()) {
            CountDownLatch release = new CountDownLatch(1);
            List<String> runs = new CopyOnWriteArrayList<>();
            Task task = queue.submit("task", () -> runs.add("run"));
            awaitDone(task);
            Task blocker = awaitRunning(queue.submit("blocker", () -> release.await(5, TimeUnit.SECONDS)));
            Task queued = queue.submit("queued", () -> true);

            assertTrue(queue.restart(blocker).isEmpty());
            assertTrue(queue.restart(queued).isEmpty());
            Task again = queue.restart(task).orElseThrow();
            release.countDown();
            awaitDone(again);

            assertEquals("task", again.name());
            assertTrue(again.id() > task.id());
            assertEquals(TaskStatus.SUCCEEDED, again.status());
            assertEquals(List.of("run", "run"), runs);
            assertEquals(List.of(task, blocker, queued, again), queue.tasks());
        }
    }

    @Test
    void skipsRemovesAndReordersQueuedTasks() throws Exception {
        try (TaskQueue queue = new TaskQueue()) {
            CountDownLatch release = new CountDownLatch(1);
            List<String> order = new CopyOnWriteArrayList<>();
            Task blocker = queue.submit("blocker", () -> release.await(5, TimeUnit.SECONDS));
            Task a = queue.submit("a", () -> order.add("a"));
            Task b = queue.submit("b", () -> order.add("b"));
            Task c = queue.submit("c", () -> order.add("c"));
            Task d = queue.submit("d", () -> order.add("d"));

            assertFalse(queue.remove(awaitRunning(blocker)));
            assertTrue(queue.move(c, -1));
            assertTrue(queue.move(c, -1));
            assertFalse(queue.move(c, -1));
            assertTrue(queue.cancel(b));
            assertTrue(queue.remove(d));
            assertEquals(List.of(blocker, c, a, b), queue.tasks());

            release.countDown();
            awaitDone(blocker, a, c);
            assertEquals(List.of("c", "a"), order);
            assertEquals(TaskStatus.CANCELLED, b.status());
            assertEquals(4, queue.clearFinished());
            assertEquals(List.of(), queue.tasks());
        }
    }

    @Test
    void cancelsRunningTask() throws Exception {
        try (TaskQueue queue = new TaskQueue()) {
            Task running = queue.submit("running", () -> {
                Thread.sleep(Duration.ofMinutes(1));
                return true;
            });
            Task next = queue.submit("next", () -> true);
            assertTrue(queue.cancel(awaitRunning(running)));
            awaitDone(running, next);
            assertEquals(TaskStatus.CANCELLED, running.status());
            assertEquals(TaskStatus.SUCCEEDED, next.status());
        }
    }

    @Test
    void interruptsAllTasksOnShutdown() throws Exception {
        TaskQueue queue = new TaskQueue();
        Task running = queue.submit("running", () -> {
            Thread.sleep(Duration.ofMinutes(1));
            return true;
        });
        Task queued = queue.submit("queued", () -> true);
        awaitRunning(running);

        assertTrue(queue.shutdown(Duration.ofSeconds(5)));
        assertEquals(TaskStatus.INTERRUPTED, running.status());
        assertEquals(TaskStatus.INTERRUPTED, queued.status());
    }

    @Test
    void restoresTasksAsInterruptedAndRestartsThem() throws Exception {
        try (TaskQueue queue = new TaskQueue()) {
            Instant start = Instant.parse("2026-01-01T10:00:00Z");
            TaskSpec spec = TaskSpec.recipe("AddCodeOwner", "git-client", true, 3);
            List<String> runs = new CopyOnWriteArrayList<>();
            queue.restore(
                    List.of(
                            new SavedTask(4, "done", TaskStatus.SUCCEEDED, spec, start, start.plusSeconds(5)),
                            new SavedTask(7, "running", TaskStatus.RUNNING, spec, start, null),
                            new SavedTask(9, "queued", TaskStatus.QUEUED, null, null, null)),
                    restored -> () -> runs.add(restored.recipe()),
                    id -> List.of("line of " + id));

            List<Task> tasks = queue.tasks();
            assertEquals(List.of(4, 7, 9), tasks.stream().map(Task::id).toList());
            assertEquals(TaskStatus.SUCCEEDED, tasks.get(0).status());
            assertEquals(Duration.ofSeconds(5), tasks.get(0).elapsed());
            assertEquals(TaskStatus.INTERRUPTED, tasks.get(1).status());
            assertEquals(Duration.ZERO, tasks.get(1).elapsed());
            assertEquals(TaskStatus.INTERRUPTED, tasks.get(2).status());
            assertFalse(tasks.get(2).hasStarted());
            assertEquals(List.of("line of 7"), tasks.get(1).logs().snapshot());

            // Restored tasks do not run on their own, and new ids follow the restored ones
            Task again = queue.restart(tasks.get(1)).orElseThrow();
            assertEquals(10, again.id());
            assertEquals(spec, again.spec());
            awaitDone(again);
            assertEquals(List.of("AddCodeOwner"), runs);

            Task broken = queue.restart(tasks.get(2)).orElseThrow();
            awaitDone(broken);
            assertEquals(TaskStatus.FAILED, broken.status());
        }
    }

    @Test
    void countsChanges() throws Exception {
        try (TaskQueue queue = new TaskQueue()) {
            long before = queue.changes();
            Task task = queue.submit("task", () -> true);
            awaitDone(task);
            long done = queue.changes();
            assertTrue(done > before);
            task.logs().add("log lines are not a change of the list");
            assertEquals(done, queue.changes());
            queue.clearFinished();
            assertTrue(queue.changes() > done);
        }
    }

    @Test
    void logBufferKeepsLastLines() {
        LogBuffer buffer = new LogBuffer(2);
        buffer.add("a");
        buffer.add("b");
        buffer.add("c");
        assertEquals(List.of("b", "c"), buffer.snapshot());
    }

    private static Task awaitRunning(Task task) throws InterruptedException {
        await(() -> task.status() == TaskStatus.RUNNING, task);
        return task;
    }

    private static void awaitDone(Task... tasks) throws InterruptedException {
        for (Task task : tasks) {
            await(() -> task.status().isDone(), task);
        }
    }

    private static void await(java.util.function.BooleanSupplier condition, Task task) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("Timeout waiting for " + task.name() + " (" + task.status() + ")");
            }
            Thread.sleep(10);
        }
    }
}
