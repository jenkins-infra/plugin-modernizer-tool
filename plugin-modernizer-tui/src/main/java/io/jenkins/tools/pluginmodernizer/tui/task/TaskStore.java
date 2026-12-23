package io.jenkins.tools.pluginmodernizer.tui.task;

import java.util.List;
import java.util.Set;

/**
 * Where the task list and the logs of each task are kept between two sessions.
 * Implementations report their own errors and do not throw: a store that cannot be read is empty.
 */
public interface TaskStore {

    /**
     * Store that keeps nothing
     */
    TaskStore NONE = new TaskStore() {
        @Override
        public List<SavedTask> loadTasks() {
            return List.of();
        }

        @Override
        public void saveTasks(List<SavedTask> tasks) {}

        @Override
        public List<String> loadLogs(int id) {
            return List.of();
        }

        @Override
        public void saveLogs(int id, List<String> lines) {}

        @Override
        public void deleteLogs(int id) {}

        @Override
        public void pruneLogs(Set<Integer> keep) {}
    };

    /**
     * @return the tasks in queue order
     */
    List<SavedTask> loadTasks();

    void saveTasks(List<SavedTask> tasks);

    List<String> loadLogs(int id);

    void saveLogs(int id, List<String> lines);

    void deleteLogs(int id);

    /**
     * Delete the logs of the tasks that are no longer listed
     * @param keep ids of the listed tasks
     */
    void pruneLogs(Set<Integer> keep);
}
