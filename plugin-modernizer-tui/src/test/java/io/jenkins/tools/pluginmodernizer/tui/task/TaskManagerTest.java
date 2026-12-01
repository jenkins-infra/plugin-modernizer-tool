package io.jenkins.tools.pluginmodernizer.tui.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class TaskManagerTest {

    @Test
    void routesLogsToTheRunningTask() throws Exception {
        try (TaskManager manager = new TaskManager(2)) {
            manager.log("before any task");
            Task first = manager.submit("first", () -> {
                manager.log("from first");
                return true;
            });
            Task second = manager.submit("second", () -> {
                manager.log("from second");
                return false;
            });
            awaitDone(first, second);

            assertEquals(TaskStatus.SUCCEEDED, first.status());
            assertEquals(TaskStatus.FAILED, second.status());
            assertEquals(List.of("from first"), first.logs().snapshot());
            assertEquals(List.of("from second"), second.logs().snapshot());
            assertEquals(List.of("before any task"), manager.globalLogs().snapshot());
        }
    }

    @Test
    void failsTaskOnException() throws Exception {
        try (TaskManager manager = new TaskManager(1)) {
            Task task = manager.submit("boom", () -> {
                throw new IllegalStateException("boom");
            });
            awaitDone(task);
            assertEquals(TaskStatus.FAILED, task.status());
            assertEquals(List.of("ERROR boom"), task.logs().snapshot());
        }
    }

    @Test
    void cancelsQueuedAndRunningTasksOnShutdown() throws Exception {
        TaskManager manager = new TaskManager(1);
        CountDownLatch started = new CountDownLatch(1);
        Task running = manager.submit("running", () -> {
            started.countDown();
            Thread.sleep(Duration.ofMinutes(1));
            return true;
        });
        Task queued = manager.submit("queued", () -> true);
        assertTrue(started.await(5, TimeUnit.SECONDS));
        assertTrue(manager.hasRunningTasks());

        assertTrue(manager.shutdown(Duration.ofSeconds(5)));
        assertEquals(TaskStatus.CANCELLED, running.status());
        assertEquals(TaskStatus.CANCELLED, queued.status());
        assertFalse(manager.hasRunningTasks());
    }

    @Test
    void logBufferKeepsLastLines() {
        LogBuffer buffer = new LogBuffer(2);
        buffer.add("a");
        buffer.add("b");
        buffer.add("c");
        assertEquals(List.of("b", "c"), buffer.snapshot());
    }

    private static void awaitDone(Task... tasks) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        for (Task task : tasks) {
            while (!task.status().isDone()) {
                if (System.nanoTime() > deadline) {
                    throw new AssertionError("Task did not finish: " + task.name());
                }
                Thread.sleep(10);
            }
        }
    }
}
