package io.jenkins.tools.pluginmodernizer.cli.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.abort;

import io.jenkins.tools.pluginmodernizer.tui.task.SavedTask;
import io.jenkins.tools.pluginmodernizer.tui.task.TaskJournal;
import io.jenkins.tools.pluginmodernizer.tui.task.TaskQueue;
import io.jenkins.tools.pluginmodernizer.tui.task.TaskSpec;
import io.jenkins.tools.pluginmodernizer.tui.task.TaskStatus;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class FileTaskStoreTest {

    @TempDir
    private Path directory;

    @Test
    void savesAndLoadsTasks() {
        FileTaskStore store = new FileTaskStore(directory.resolve("state"));
        Instant start = Instant.parse("2026-01-01T10:00:00Z");
        List<SavedTask> tasks = List.of(
                new SavedTask(
                        1,
                        "dry-run AddCodeOwner git-client",
                        TaskStatus.SUCCEEDED,
                        TaskSpec.recipe("AddCodeOwner", "git-client", true, 2),
                        start,
                        start.plusSeconds(3)),
                new SavedTask(
                        2, "fetch-metadata local", TaskStatus.QUEUED, TaskSpec.fetchMetadata("/tmp/local"), null, null),
                new SavedTask(3, "other", TaskStatus.FAILED, null, start, start));

        assertEquals(List.of(), store.loadTasks());
        store.saveTasks(tasks);

        assertEquals(tasks, store.loadTasks());
        assertTrue(Files.isRegularFile(directory.resolve("state/tasks.json")));
    }

    @Test
    void preservesHistoryOnIdReuseAfterFailedRestore() throws Exception {
        FileTaskStore store = new FileTaskStore(directory);
        Path file = Files.writeString(directory.resolve("tasks.json"), "{ not json");
        store.saveLogs(1, List.of("previous run"));

        try (TaskQueue queue = new TaskQueue();
                TaskJournal ignored = TaskJournal.open(queue, store, spec -> () -> true)) {
            assertTrue(queue.tasks().isEmpty());
            assertEquals(List.of("previous run"), store.loadLogs(1));
            var task = queue.submit("new task", () -> true);
            assertEquals(1, task.id());
            assertTrue(queue.shutdown(Duration.ofSeconds(5)));
        }

        assertEquals("{ not json", Files.readString(file));
        assertEquals(List.of("previous run"), store.loadLogs(1));
    }

    @Test
    void skipsTasksThatCannotBeRead() throws Exception {
        Files.writeString(directory.resolve("tasks.json"), """
                {"format":1,"tasks":[
                  {"id":1,"name":"future","status":"PAUSED"},
                  {"id":2,"name":"ok","status":"FAILED"}
                ]}
                """);
        List<SavedTask> tasks = new FileTaskStore(directory).loadTasks();
        assertEquals(List.of("ok"), tasks.stream().map(SavedTask::name).toList());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                "{}",
                "{\"tasks\":null}",
                "{\"tasks\":[]} {}",
                "{\"tasks\":[{\"id\":1,\"status\":\"FAILED\"}],\"tasks\":[]}",
                "{\"format\":2,\"tasks\":[]}",
                "{\"tasks\":[{\"name\":\"missing ID\",\"status\":\"FAILED\"}]}"
            })
    void leavesInvalidTaskListsUntouched(String contents) throws Exception {
        FileTaskStore store = new FileTaskStore(directory);
        Path file = Files.writeString(directory.resolve("tasks.json"), contents);

        assertEquals(List.of(), store.loadTasks());
        store.saveTasks(List.of());
        assertEquals(contents, Files.readString(file));
    }

    @Test
    void preservesLogsWhenTaskListIsADirectory() throws Exception {
        Files.createDirectory(directory.resolve("tasks.json"));
        assertLogsSurvivePruning();
    }

    @Test
    void preservesLogsWhenTaskListIsADanglingSymlink() {
        try {
            Files.createSymbolicLink(directory.resolve("tasks.json"), Path.of("missing.json"));
        } catch (IOException | UnsupportedOperationException e) {
            abort("Cannot create symbolic links: " + e);
        }
        assertLogsSurvivePruning();
    }

    private void assertLogsSurvivePruning() {
        FileTaskStore store = new FileTaskStore(directory);
        store.saveLogs(1, List.of("previous run"));
        assertEquals(List.of(), store.loadTasks());
        store.pruneLogs(Set.of());
        assertEquals(List.of("previous run"), store.loadLogs(1));
    }

    @Test
    void preservesHistoryWhenOnlySomeTasksCanBeRestored() throws Exception {
        FileTaskStore store = new FileTaskStore(directory);
        String contents = """
                {"format":1,"tasks":[
                  {"id":1,"name":"ok","status":"FAILED"},
                  {"id":2,"name":"future","status":"PAUSED"}
                ]}
                """;
        Path file = Files.writeString(directory.resolve("tasks.json"), contents);
        store.saveLogs(1, List.of("first"));
        store.saveLogs(2, List.of("second"));

        try (TaskQueue queue = new TaskQueue();
                TaskJournal ignored = TaskJournal.open(queue, store, spec -> () -> true)) {
            assertEquals(1, queue.tasks().size());
            assertEquals(List.of("first"), queue.tasks().getFirst().logs().snapshot());
            queue.clearFinished();
        }

        assertEquals(contents, Files.readString(file));
        assertEquals(List.of("first"), store.loadLogs(1));
        assertEquals(List.of("second"), store.loadLogs(2));
    }

    @Test
    void prunesOrphanLogsAfterReadingAnEmptyTaskList() {
        FileTaskStore store = new FileTaskStore(directory);
        store.saveTasks(List.of());
        store.saveLogs(1, List.of("orphan"));
        try (TaskQueue queue = new TaskQueue()) {
            TaskJournal.open(queue, store, spec -> () -> true).close();
        }
        assertFalse(Files.exists(directory.resolve("logs/1.log")));
    }

    @Test
    void keepsLogsInOneFilePerTask() {
        FileTaskStore store = new FileTaskStore(directory);
        store.saveLogs(1, List.of("first", "second"));
        store.saveLogs(2, List.of());
        store.saveLogs(3, List.of("third"));

        assertEquals(List.of("first", "second"), store.loadLogs(1));
        assertEquals(List.of(), store.loadLogs(2));
        assertEquals(List.of(), store.loadLogs(42));

        store.deleteLogs(1);
        assertFalse(Files.exists(directory.resolve("logs/1.log")));

        store.pruneLogs(Set.of(2));
        assertTrue(Files.exists(directory.resolve("logs/2.log")));
        assertFalse(Files.exists(directory.resolve("logs/3.log")));
    }
}
