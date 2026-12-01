package io.jenkins.tools.pluginmodernizer.tui;

import static dev.tamboui.toolkit.Toolkit.column;
import static dev.tamboui.toolkit.Toolkit.list;
import static dev.tamboui.toolkit.Toolkit.panel;
import static dev.tamboui.toolkit.Toolkit.row;
import static dev.tamboui.toolkit.Toolkit.text;
import static dev.tamboui.toolkit.Toolkit.textInput;

import dev.tamboui.style.Color;
import dev.tamboui.style.Overflow;
import dev.tamboui.toolkit.app.ToolkitApp;
import dev.tamboui.toolkit.element.Element;
import dev.tamboui.toolkit.element.StyledElement;
import dev.tamboui.toolkit.elements.ListElement;
import dev.tamboui.toolkit.elements.TextElement;
import dev.tamboui.toolkit.event.EventResult;
import dev.tamboui.tui.event.KeyEvent;
import dev.tamboui.widgets.input.TextInputState;
import io.jenkins.tools.pluginmodernizer.tui.task.Task;
import io.jenkins.tools.pluginmodernizer.tui.task.TaskManager;
import java.util.Arrays;
import java.util.List;

/**
 * Terminal UI to start actions and follow the tasks they run.
 * <p>
 * Lists are kept as fields because their selection lives in the element.
 */
public class InteractiveApp extends ToolkitApp {

    private static final String ACTIONS = "actions";
    private static final String PLUGIN = "plugin";
    private static final String RECIPES = "recipes";
    private static final String TASKS = "tasks";
    private static final String LOGS = "logs";

    private final ModernizerBackend backend;
    private final TaskManager taskManager;
    private final List<Action> actions = Arrays.asList(Action.values());
    private final TextInputState pluginInput = new TextInputState();

    private final ListElement<?> actionsList;
    private final ListElement<?> recipesList;
    private final ListElement<?> tasksList;
    private final ListElement<?> logsList;

    private List<RecipeInfo> recipes;
    private String error;

    public InteractiveApp(ModernizerBackend backend, TaskManager taskManager) {
        this.backend = backend;
        this.taskManager = taskManager;
        this.actionsList = list(actions.stream().map(Action::label).toList())
                .id(ACTIONS)
                .focusable()
                .highlightSymbol("> ")
                .highlightColor(Color.CYAN)
                .onKeyEvent(this::openAction);
        this.recipesList = list().id(RECIPES)
                .focusable()
                .highlightSymbol("> ")
                .highlightColor(Color.CYAN)
                .scrollbar()
                .onKeyEvent(this::backToActions);
        this.tasksList = list().id(TASKS)
                .focusable()
                .highlightSymbol("> ")
                .highlightColor(Color.CYAN)
                .scrollbar();
        this.logsList =
                list().id(LOGS).focusable().highlightSymbol("").stickyScroll().scrollbar();
    }

    @Override
    protected void onStart() {
        setWindowTitle("Plugin Modernizer");
    }

    @Override
    protected Element render() {
        Action action = actions.get(actionsList.selected());
        return column(
                text("Jenkins Plugin Modernizer (experimental, dry-run)")
                        .bold()
                        .cyan()
                        .length(1),
                row(
                                panel("Actions", actionsList)
                                        .rounded()
                                        .borderColor(borderColor(ACTIONS))
                                        .length(24),
                                switch (action) {
                                    case FETCH_METADATA -> fetchMetadata();
                                    case RECIPES -> recipes();
                                })
                        .fill(),
                row(tasks(), logs()).fill(),
                text("[Tab/Shift+Tab] switch pane  [↑↓] navigate  [→/Enter] open  [Esc] back  [q/Ctrl+C] quit")
                        .dim()
                        .length(1));
    }

    private Element fetchMetadata() {
        return panel(
                        Action.FETCH_METADATA.label(),
                        text(Action.FETCH_METADATA.description()).dim().length(1),
                        textInput(pluginInput)
                                .id(PLUGIN)
                                .title("Plugin name or path")
                                .placeholder("e.g. login-theme or ./my-plugin")
                                .rounded()
                                .focusedBorderColor(Color.CYAN)
                                .onSubmit(this::submitFetchMetadata)
                                .onKeyEvent(this::backToActions)
                                .length(3),
                        text(error == null ? "[Enter] start a task" : error)
                                .fg(error == null ? Color.GRAY : Color.RED)
                                .length(1))
                .rounded()
                .fill();
    }

    private Element recipes() {
        if (recipes == null) {
            recipes = backend.recipes();
            recipesList.items(recipes.stream().map(RecipeInfo::name).toList());
        }
        String description = recipes.isEmpty()
                ? ""
                : recipes.get(Math.min(recipesList.selected(), recipes.size() - 1))
                        .description();
        return panel(
                        Action.RECIPES.label() + " (" + recipes.size() + ")",
                        recipesList.fill(),
                        text(description).overflow(Overflow.WRAP_WORD).length(3))
                .rounded()
                .borderColor(borderColor(RECIPES))
                .fill();
    }

    private Element tasks() {
        List<Task> tasks = taskManager.tasks();
        tasksList.elements(tasks.stream().map(InteractiveApp::taskLine).toArray(StyledElement[]::new));
        long running = tasks.stream().filter(task -> !task.status().isDone()).count();
        return panel("Tasks (" + running + " active)", tasksList)
                .rounded()
                .borderColor(borderColor(TASKS))
                .length(44);
    }

    private Element logs() {
        List<Task> tasks = taskManager.tasks();
        Task task = tasks.isEmpty() ? null : tasks.get(Math.min(tasksList.selected(), tasks.size() - 1));
        List<String> lines =
                task == null ? taskManager.globalLogs().snapshot() : task.logs().snapshot();
        logsList.items(lines);
        String title = task == null ? "Logs" : "Logs #" + task.id() + " " + task.name();
        return panel(title, logsList).rounded().borderColor(borderColor(LOGS)).fill();
    }

    private static TextElement taskLine(Task task) {
        String line = "#%d %s %s %ds"
                .formatted(task.id(), symbol(task), task.name(), task.elapsed().toSeconds());
        return switch (task.status()) {
            case QUEUED -> text(line).dim();
            case RUNNING -> text(line).yellow();
            case SUCCEEDED -> text(line).green();
            case FAILED -> text(line).red();
            case CANCELLED -> text(line).gray();
        };
    }

    private static String symbol(Task task) {
        return switch (task.status()) {
            case QUEUED -> "…";
            case RUNNING -> "⟳";
            case SUCCEEDED -> "✓";
            case FAILED -> "✗";
            case CANCELLED -> "-";
        };
    }

    private void submitFetchMetadata() {
        String plugin = pluginInput.text().strip();
        if (plugin.isEmpty()) {
            error = "A plugin name or path is required";
            return;
        }
        error = null;
        pluginInput.clear();
        taskManager.submit(Action.FETCH_METADATA.label() + " " + plugin, () -> backend.fetchMetadata(plugin));
        tasksList.selected(taskManager.tasks().size() - 1);
    }

    // Lists only propagate handled results, so focus is moved here instead of returning FOCUS_NEXT
    private EventResult openAction(KeyEvent event) {
        if (event.isRight() || event.isConfirm()) {
            Action action = actions.get(actionsList.selected());
            runner().focusManager().setFocus(action == Action.FETCH_METADATA ? PLUGIN : RECIPES);
            return EventResult.HANDLED;
        }
        return EventResult.UNHANDLED;
    }

    private EventResult backToActions(KeyEvent event) {
        if (event.isCancel()) {
            runner().focusManager().setFocus(ACTIONS);
            return EventResult.HANDLED;
        }
        return EventResult.UNHANDLED;
    }

    private Color borderColor(String id) {
        return id.equals(runner().focusManager().focusedId()) ? Color.CYAN : Color.GRAY;
    }
}
