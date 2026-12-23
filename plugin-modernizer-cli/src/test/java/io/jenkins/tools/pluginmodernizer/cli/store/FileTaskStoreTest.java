package io.jenkins.tools.pluginmodernizer.cli.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.jenkins.tools.pluginmodernizer.tui.task.SavedTask;
import io.jenkins.tools.pluginmodernizer.tui.task.TaskSpec;
import io.jenkins.tools.pluginmodernizer.tui.task.TaskStatus;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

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

        store.saveTasks(tasks);

        assertEquals(tasks, store.loadTasks());
        assertTrue(Files.isRegularFile(directory.resolve("state/tasks.json")));
    }

    @Test
    void startsEmptyWithoutFileOrWithBrokenFile() throws Exception {
        FileTaskStore store = new FileTaskStore(directory);
        assertEquals(List.of(), store.loadTasks());

        Files.writeString(directory.resolve("tasks.json"), "{ not json");
        assertEquals(List.of(), store.loadTasks());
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
