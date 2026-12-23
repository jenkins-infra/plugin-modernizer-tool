package io.jenkins.tools.pluginmodernizer.tui.task;

import java.time.Instant;

/**
 * A task as written to disk, without its logs
 * @param spec what the task does, null if it cannot be queued again
 * @param startedAt null if the task never ran
 * @param endedAt null if the task never ran or did not end
 */
public record SavedTask(int id, String name, TaskStatus status, TaskSpec spec, Instant startedAt, Instant endedAt) {}
