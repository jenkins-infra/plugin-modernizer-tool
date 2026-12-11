package io.jenkins.tools.pluginmodernizer.tui.task;

public enum TaskStatus {
    QUEUED,
    RUNNING,
    /**
     * Cancel requested while running, waiting for the work to stop
     */
    CANCELLING,
    SUCCEEDED,
    FAILED,
    CANCELLED,
    /**
     * Queued or running when the terminal UI was closed
     */
    INTERRUPTED;

    public boolean isDone() {
        return this == SUCCEEDED || this == FAILED || this == CANCELLED || this == INTERRUPTED;
    }
}
