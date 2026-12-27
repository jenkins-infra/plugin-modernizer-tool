package io.jenkins.tools.pluginmodernizer.cli.store;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.jenkins.tools.pluginmodernizer.tui.task.SavedTask;
import io.jenkins.tools.pluginmodernizer.tui.task.TaskSpec;
import io.jenkins.tools.pluginmodernizer.tui.task.TaskStatus;
import io.jenkins.tools.pluginmodernizer.tui.task.TaskStore;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Tasks in {@code tasks.json} of the state directory, and the logs of each task in {@code logs/<id>.log}.
 * Read as a JSON tree, so the native image needs no reflection configuration.
 */
public final class FileTaskStore implements TaskStore {

    private static final Logger LOG = LoggerFactory.getLogger(FileTaskStore.class);

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .enable(
                    DeserializationFeature.FAIL_ON_TRAILING_TOKENS,
                    DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY);

    private static final int FORMAT = 1;

    private static final Pattern LOG_FILE = Pattern.compile("(\\d+)\\.log");

    private static final String TASKS_FILE = "tasks.json";

    private final Path directory;
    private final Path tasksFile;
    private final Path logsDirectory;

    // A partial restore can reuse task IDs. Keep the original list and logs intact for the whole session.
    private boolean readOnly;

    /**
     * @param directory the state directory, created on first save
     */
    public FileTaskStore(Path directory) {
        this.directory = directory;
        this.tasksFile = directory.resolve(TASKS_FILE);
        this.logsDirectory = directory.resolve("logs");
    }

    @Override
    public List<SavedTask> loadTasks() {
        if (Files.notExists(tasksFile, LinkOption.NOFOLLOW_LINKS)) {
            return List.of();
        }
        try {
            if (!Files.isRegularFile(tasksFile)) {
                throw new IOException("Expected a regular file");
            }
            JsonNode root = MAPPER.readTree(tasksFile.toFile());
            if (root == null || !root.path("tasks").isArray()) {
                throw new IOException("Expected a tasks array");
            }
            JsonNode format = root.get("format");
            if (format != null && (!format.isInt() || format.intValue() != FORMAT)) {
                throw new IOException("Unsupported task history format");
            }
            List<SavedTask> tasks = new ArrayList<>();
            for (JsonNode node : root.path("tasks")) {
                SavedTask task = toTask(node);
                if (task != null) {
                    tasks.add(task);
                } else {
                    readOnly = true;
                }
            }
            return tasks;
        } catch (IOException e) {
            readOnly = true;
            LOG.warn("Cannot read {}. Task history is read-only for this session: {}", tasksFile, e.getMessage());
            return List.of();
        }
    }

    @Override
    public void saveTasks(List<SavedTask> tasks) {
        if (readOnly) {
            return;
        }
        ObjectNode root = MAPPER.createObjectNode();
        root.put("format", FORMAT);
        ArrayNode array = root.putArray("tasks");
        tasks.forEach(task -> array.add(toNode(task)));
        try {
            AtomicFiles.write(directory, TASKS_FILE, MAPPER.writeValueAsBytes(root));
        } catch (IOException e) {
            LOG.warn("Cannot save the tasks to {}: {}", tasksFile, e.getMessage());
        }
    }

    @Override
    public List<String> loadLogs(int id) {
        Path file = logFile(id);
        if (!Files.isRegularFile(file)) {
            return List.of();
        }
        try {
            return Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOG.warn("Cannot read the logs of task #{} from {}: {}", id, file, e.getMessage());
            return List.of();
        }
    }

    @Override
    public void saveLogs(int id, List<String> lines) {
        if (readOnly) {
            return;
        }
        String content = lines.isEmpty() ? "" : String.join("\n", lines) + "\n";
        try {
            AtomicFiles.write(logsDirectory, logName(id), content.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            LOG.warn("Cannot save the logs of task #{} to {}: {}", id, logFile(id), e.getMessage());
        }
    }

    @Override
    public void deleteLogs(int id) {
        if (readOnly) {
            return;
        }
        try {
            Files.deleteIfExists(logFile(id));
        } catch (IOException e) {
            LOG.warn("Cannot delete the logs of task #{}: {}", id, e.getMessage());
        }
    }

    @Override
    public void pruneLogs(Set<Integer> keep) {
        if (readOnly || !Files.isDirectory(logsDirectory)) {
            return;
        }
        try (DirectoryStream<Path> files = Files.newDirectoryStream(logsDirectory)) {
            for (Path file : files) {
                Matcher matcher = LOG_FILE.matcher(String.valueOf(file.getFileName()));
                if (matcher.matches() && !keep.contains(Integer.parseInt(matcher.group(1)))) {
                    Files.deleteIfExists(file);
                }
            }
        } catch (IOException | NumberFormatException e) {
            LOG.warn("Cannot delete old task logs in {}: {}", logsDirectory, e.getMessage());
        }
    }

    private Path logFile(int id) {
        return logsDirectory.resolve(logName(id));
    }

    private static String logName(int id) {
        return id + ".log";
    }

    private static ObjectNode toNode(SavedTask task) {
        ObjectNode node = MAPPER.createObjectNode();
        node.put("id", task.id());
        node.put("name", task.name());
        node.put("status", task.status().name());
        if (task.startedAt() != null) {
            node.put("startedAt", task.startedAt().toString());
        }
        if (task.endedAt() != null) {
            node.put("endedAt", task.endedAt().toString());
        }
        TaskSpec spec = task.spec();
        if (spec != null) {
            ObjectNode specNode = node.putObject("spec");
            specNode.put("kind", spec.kind().name());
            specNode.put("plugin", spec.plugin());
            if (spec.recipe() != null) {
                specNode.put("recipe", spec.recipe());
            }
            specNode.put("dryRun", spec.dryRun());
            specNode.put("batch", spec.batch());
        }
        return node;
    }

    /**
     * @return the task, null if it cannot be read, like a task of a newer version
     */
    private static SavedTask toTask(JsonNode node) {
        try {
            if (!node.path("id").isInt() || node.path("id").asInt() <= 0) {
                throw new IllegalArgumentException("Invalid task ID");
            }
            TaskSpec spec = null;
            JsonNode specNode = node.get("spec");
            if (specNode != null && specNode.isObject()) {
                spec = new TaskSpec(
                        TaskSpec.Kind.valueOf(specNode.path("kind").asText()),
                        specNode.path("plugin").asText(),
                        specNode.path("recipe").asText(null),
                        specNode.path("dryRun").asBoolean(true),
                        specNode.path("batch").asInt());
            }
            return new SavedTask(
                    node.path("id").asInt(),
                    node.path("name").asText(),
                    TaskStatus.valueOf(node.path("status").asText()),
                    spec,
                    instant(node, "startedAt"),
                    instant(node, "endedAt"));
        } catch (IllegalArgumentException | DateTimeParseException e) {
            LOG.warn("Skipping unreadable task. Task history is read-only for this session: {}", e.getMessage());
            return null;
        }
    }

    private static Instant instant(JsonNode node, String field) {
        String value = node.path(field).asText(null);
        return value == null ? null : Instant.parse(value);
    }
}
