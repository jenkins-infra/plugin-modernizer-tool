package io.jenkins.tools.pluginmodernizer.tui;

import static dev.tamboui.toolkit.Toolkit.column;
import static dev.tamboui.toolkit.Toolkit.list;
import static dev.tamboui.toolkit.Toolkit.markupText;
import static dev.tamboui.toolkit.Toolkit.panel;
import static dev.tamboui.toolkit.Toolkit.row;
import static dev.tamboui.toolkit.Toolkit.spacer;
import static dev.tamboui.toolkit.Toolkit.text;
import static dev.tamboui.toolkit.Toolkit.textInput;

import dev.tamboui.layout.Constraint;
import dev.tamboui.layout.Rect;
import dev.tamboui.style.Color;
import dev.tamboui.style.Overflow;
import dev.tamboui.style.Style;
import dev.tamboui.toolkit.app.ToolkitApp;
import dev.tamboui.toolkit.element.Element;
import dev.tamboui.toolkit.element.StyledElement;
import dev.tamboui.toolkit.elements.ListElement;
import dev.tamboui.toolkit.elements.TextElement;
import dev.tamboui.toolkit.event.EventResult;
import dev.tamboui.tui.TuiConfig;
import dev.tamboui.tui.event.Event;
import dev.tamboui.tui.event.KeyEvent;
import dev.tamboui.tui.event.MouseEvent;
import dev.tamboui.widgets.input.TextInputState;
import dev.tamboui.widgets.table.Cell;
import dev.tamboui.widgets.table.Row;
import io.jenkins.tools.pluginmodernizer.tui.task.Task;
import io.jenkins.tools.pluginmodernizer.tui.task.TaskQueue;
import io.jenkins.tools.pluginmodernizer.tui.task.TaskStatus;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Terminal UI to start actions and follow the queue of tasks they create.
 * <p>
 * A title bar with context at the top, a status line and the keys of the focused pane at the bottom,
 * {@code :} to run a command, {@code /} to filter, Tab or a mouse click to move between panes.
 * Colors follow the Jenkins palette.
 */
public class InteractiveApp extends ToolkitApp {

    private static final String ACTIONS = "actions";
    private static final String PLUGIN = "plugin";
    private static final String RECIPES = "recipes";
    private static final String TASKS = "tasks";
    private static final String LOGS = "logs";
    private static final String PROMPT = "prompt";
    private static final String CONFIRM = "confirm";

    static final Color NAVY = Color.rgb(51, 80, 97);
    static final Color SKY = Color.rgb(129, 176, 196);
    private static final Color ORANGE = Color.rgb(230, 130, 40);
    private static final Color LIGHT_BLUE = Color.rgb(160, 210, 235);
    private static final Color JENKINS_RED = Color.rgb(210, 73, 57);
    private static final Color ACCENT = SKY;
    private static final Duration FLASH_DURATION = Duration.ofSeconds(6);
    private static final List<String> LOGO = List.of(
            " █▀█ █▀▄▀█  ", //
            " █▀▀ █ ▀ █  ");

    private enum Prompt {
        NONE,
        COMMAND,
        FILTER,
        DRY_RUN,
        RUN
    }

    /**
     * A run waiting for confirmation, because it opens pull requests
     */
    private record PendingRun(String recipe, List<String> plugins) {}

    private final ModernizerBackend backend;
    private final TaskQueue queue;
    private final List<Action> actions = List.of(Action.values());
    private final TextInputState pluginInput = new TextInputState();
    private final TextInputState promptInput = new TextInputState();
    private final TableView actionsTable = new TableView(ACTIONS, this::onActionsKey);
    private final TableView recipesTable = new TableView(RECIPES, this::onRecipesKey);
    private final TableView tasksTable = new TableView(TASKS, this::onTasksKey);
    private final ListElement<?> logsList;
    private final Map<Task, TaskStatus> lastStatus = new HashMap<>();
    private final List<Map.Entry<String, StyledElement<?>>> clickTargets = new ArrayList<>();

    private List<RecipeInfo> recipes;
    private List<RecipeInfo> shownRecipes = List.of();
    private String promptRecipe;
    private String lastPlugins = "";
    private PendingRun pendingRun;
    private Prompt prompt = Prompt.NONE;
    private String focusBeforePrompt;
    private String filter = "";
    private String flash;
    private Color flashColor;
    private Instant flashUntil = Instant.MIN;

    public InteractiveApp(ModernizerBackend backend, TaskQueue queue) {
        this.backend = backend;
        this.queue = queue;
        this.logsList = list().id(LOGS)
                .focusable()
                .highlightSymbol("")
                .stickyScroll()
                .scrollbar()
                .scrollbarThumbColor(ACCENT);
    }

    @Override
    protected TuiConfig configure() {
        return TuiConfig.builder().mouseCapture(true).build();
    }

    @Override
    protected void onStart() {
        setWindowTitle("Plugin Modernizer");
        runner().eventRouter().addGlobalHandler(this::onGlobalEvent);
    }

    @Override
    protected Element render() {
        clickTargets.clear();
        notifyFinishedTasks();
        Action action = actions.get(actionsTable.selected());
        List<Element> rows = new ArrayList<>();
        rows.add(header());
        if (pendingRun != null) {
            rows.add(confirmBar());
        } else if (prompt != Prompt.NONE) {
            rows.add(promptBar());
        }
        rows.add(row(
                        actionsPane().length(26),
                        switch (action) {
                            case FETCH_METADATA -> fetchMetadataPane();
                            case RECIPES -> recipesPane();
                        })
                .fill());
        rows.add(row(tasksPane().length(62), logsPane()).fill());
        rows.add(statusLine(action));
        rows.add(keyBar());
        return column(rows.toArray(Element[]::new));
    }

    // Header

    private Element header() {
        long running = queue.count(TaskStatus.RUNNING) + queue.count(TaskStatus.CANCELLING);
        long queued = queue.count(TaskStatus.QUEUED);
        long failed = queue.count(TaskStatus.FAILED);
        return column(
                        row(
                                        titleSegment(LOGO.get(0), LIGHT_BLUE, true),
                                        titleSegment("Jenkins Plugin Modernizer", Color.WHITE, true),
                                        text("").bg(NAVY).fill(),
                                        titleSegment("▶ " + running + " running  ", Color.YELLOW, false),
                                        titleSegment("◷ " + queued + " queued  ", Color.WHITE, false),
                                        titleSegment(
                                                "✗ " + failed + " failed ",
                                                failed > 0 ? Color.LIGHT_RED : Color.WHITE,
                                                false))
                                .length(1),
                        row(
                                        titleSegment(LOGO.get(1), LIGHT_BLUE, true),
                                        titleSegment(
                                                backend.version() + " · Java " + System.getProperty("java.version"),
                                                SKY,
                                                false),
                                        text("").bg(NAVY).fill())
                                .length(1))
                .length(2);
    }

    private static Element titleSegment(String label, Color color, boolean bold) {
        TextElement segment = text(label).fg(color).bg(NAVY).length(label.length());
        return bold ? segment.bold() : segment;
    }

    /**
     * A key drawn as a chip followed by what it does
     */
    private static Element keyHint(String key, String description) {
        String chip = " " + key + " ";
        String label = " " + description + "  ";
        return row(
                        text(chip).fg(Color.BLACK).bg(SKY).bold().length(chip.length()),
                        text(label).fg(Color.GRAY).length(label.length()))
                .length(chip.length() + label.length());
    }

    private List<String[]> hints() {
        List<String[]> hints = new ArrayList<>();
        String focused = focusedId();
        switch (focused == null ? "" : focused) {
            case ACTIONS -> {
                hints.add(new String[] {"enter", "open"});
                hints.add(new String[] {"↑↓", "select"});
            }
            case PLUGIN -> {
                hints.add(new String[] {"enter", "queue task"});
                hints.add(new String[] {"esc", "back"});
            }
            case RECIPES -> {
                hints.add(new String[] {"enter/d", "dry-run"});
                hints.add(new String[] {"r", "run (opens PR)"});
                hints.add(new String[] {"/", "filter"});
                hints.add(new String[] {"esc", filter.isEmpty() ? "back" : "clear filter"});
                hints.add(new String[] {"g/G", "top/bottom"});
            }
            case TASKS -> {
                hints.add(new String[] {"s", "skip/stop"});
                hints.add(new String[] {"d", "delete"});
                hints.add(new String[] {"c", "clear finished"});
                hints.add(new String[] {"K/J", "run earlier/later"});
            }
            case LOGS -> {
                hints.add(new String[] {"↑↓", "scroll"});
                hints.add(new String[] {"end", "follow"});
            }
            case PROMPT -> {
                hints.add(new String[] {"enter", prompt == Prompt.FILTER ? "apply" : "run"});
                hints.add(new String[] {"esc", "cancel"});
            }
            case CONFIRM -> {
                hints.add(new String[] {"y", "open pull requests"});
                hints.add(new String[] {"n/esc", "cancel"});
            }
            default -> {
                // No contextual keys
            }
        }
        boolean typing = PLUGIN.equals(focused) || PROMPT.equals(focused) || CONFIRM.equals(focused);
        if (!typing) {
            hints.add(new String[] {":", "command"});
            if (!RECIPES.equals(focused)) {
                hints.add(new String[] {"/", "filter recipes"});
            }
        }
        hints.add(new String[] {"tab", "next pane"});
        hints.add(new String[] {typing ? "ctrl-c" : "q", "quit"});
        return hints;
    }

    private Element promptBar() {
        String title =
                switch (prompt) {
                    case COMMAND -> " › command ";
                    case FILTER -> " › filter recipes ";
                    case DRY_RUN -> " › dry-run %s on ".formatted(promptRecipe);
                    case RUN -> " › run %s on (opens pull requests) ".formatted(promptRecipe);
                    case NONE -> "";
                };
        String placeholder =
                switch (prompt) {
                    case COMMAND ->
                        "fetch-metadata <plugin> | dry-run|run <recipe> <plugins> | recipes [filter] | tasks | logs | quit";
                    case FILTER -> "name or description";
                    default -> "plugin names or paths, separated by spaces";
                };
        Color color = prompt == Prompt.RUN ? JENKINS_RED : ORANGE;
        return clickTarget(
                PROMPT,
                textInput(promptInput)
                        .id(PROMPT)
                        .title(title)
                        .placeholder(placeholder)
                        .rounded()
                        .borderColor(color)
                        .focusedBorderColor(color)
                        .onSubmit(this::submitPrompt)
                        .length(3));
    }

    private Element confirmBar() {
        String pullRequest = backend.draft() ? "a draft pull request" : "a pull request";
        return clickTarget(
                CONFIRM,
                panel(
                                " Confirm run ",
                                markupText("Run [bold]%s[/] on [bold]%s[/]?"
                                                .formatted(
                                                        escape(pendingRun.recipe()),
                                                        escape(String.join(", ", pendingRun.plugins()))))
                                        .id(CONFIRM)
                                        .focusable()
                                        .onKeyEvent(this::onConfirmKey)
                                        .length(1),
                                row(
                                                text("For each plugin: fork the repository, push a branch and open %s on GitHub."
                                                                .formatted(pullRequest))
                                                        .fg(Color.GRAY)
                                                        .fill(),
                                                keyHint("y", "confirm"),
                                                keyHint("n", "cancel"))
                                        .length(1))
                        .rounded()
                        .borderColor(JENKINS_RED)
                        .length(4));
    }

    // Panes

    private StyledElement<?> actionsPane() {
        List<Row> rows = actions.stream()
                .map(action -> Row.from(
                        Cell.from(action.label()), Cell.from(action.alias()).style(Style.EMPTY.fg(Color.DARK_GRAY))))
                .toList();
        return clickTarget(
                ACTIONS,
                actionsTable.render(
                        " Actions ", borderColor(ACTIONS), null, rows, Constraint.fill(), Constraint.length(2)));
    }

    private Element fetchMetadataPane() {
        return clickTarget(
                PLUGIN,
                panel(
                                " " + Action.FETCH_METADATA.label() + " ",
                                text(Action.FETCH_METADATA.description())
                                        .fg(Color.GRAY)
                                        .length(1),
                                spacer(1),
                                textInput(pluginInput)
                                        .id(PLUGIN)
                                        .title(" Plugin name or path ")
                                        .placeholder("e.g. login-theme or ./my-plugin")
                                        .rounded()
                                        .borderColor(Color.DARK_GRAY)
                                        .focusedBorderColor(ACCENT)
                                        .onSubmit(() -> submitFetchMetadata(pluginInput.text()))
                                        .length(3),
                                row(keyHint("enter", "adds a task to the queue"), spacer())
                                        .length(1),
                                row(keyHint(":fm login-theme", "queues it from any pane"), spacer())
                                        .length(1))
                        .rounded()
                        .borderColor(borderColor(PLUGIN))
                        .fill());
    }

    private Element recipesPane() {
        List<RecipeInfo> recipes = recipes();
        String query =
                (prompt == Prompt.FILTER ? promptInput.text() : filter).strip().toLowerCase(Locale.ROOT);
        List<RecipeInfo> shown = recipes.stream()
                .filter(recipe -> query.isEmpty()
                        || recipe.name().toLowerCase(Locale.ROOT).contains(query)
                        || recipe.description().toLowerCase(Locale.ROOT).contains(query))
                .toList();
        shownRecipes = shown;
        int nameWidth = Math.min(
                48,
                shown.stream().mapToInt(recipe -> recipe.name().length()).max().orElse(10));
        List<Row> rows = shown.stream()
                .map(recipe -> Row.from(
                        Cell.from(recipe.name()).style(Style.EMPTY.fg(Color.WHITE)),
                        Cell.from(recipe.description()).style(Style.EMPTY.fg(Color.GRAY))))
                .toList();
        String title = " Recipes%s · %d/%d "
                .formatted(query.isEmpty() ? "" : " · filter: " + query, shown.size(), recipes.size());
        Element table = clickTarget(
                RECIPES,
                recipesTable
                        .render(
                                title,
                                borderColor(RECIPES),
                                new String[] {"NAME", "DESCRIPTION"},
                                rows,
                                Constraint.length(nameWidth),
                                Constraint.fill())
                        .fill());
        String description = shown.isEmpty()
                ? "No recipe matches the filter"
                : shown.get(recipesTable.selected()).description();
        return column(
                        table,
                        clickTarget(
                                RECIPES,
                                panel(" Description ", text(description).overflow(Overflow.WRAP_WORD))
                                        .rounded()
                                        .borderColor(Color.DARK_GRAY)
                                        .length(5)))
                .fill();
    }

    private StyledElement<?> tasksPane() {
        List<Task> tasks = queue.tasks();
        List<Row> rows = tasks.stream().map(InteractiveApp::taskRow).toList();
        return clickTarget(
                TASKS,
                tasksTable.render(
                        " Tasks · %d ".formatted(tasks.size()),
                        borderColor(TASKS),
                        new String[] {"ID", "STATUS", "NAME", "TIME"},
                        rows,
                        Constraint.length(4),
                        Constraint.length(11),
                        Constraint.fill(),
                        Constraint.length(6)));
    }

    private Element logsPane() {
        Task task = selectedTask();
        List<String> lines =
                task == null ? queue.globalLogs().snapshot() : task.logs().snapshot();
        logsList.elements(lines.stream().map(InteractiveApp::logLine).toArray(StyledElement[]::new));
        String title = task == null ? " Logs " : " Logs · #%d %s ".formatted(task.id(), task.name());
        return clickTarget(
                LOGS,
                panel(title, logsList).rounded().borderColor(borderColor(LOGS)).fill());
    }

    private Element statusLine(Action action) {
        String focused = focusedId();
        String path = " " + action.label();
        if (focused != null && !focused.equals(ACTIONS) && !focused.equals(PLUGIN) && !focused.equals(RECIPES)) {
            path += " › "
                    + switch (focused) {
                        case PROMPT -> prompt.name().toLowerCase(Locale.ROOT).replace('_', '-');
                        case CONFIRM -> "confirm run";
                        default -> focused;
                    };
        }
        boolean showFlash = flash != null && Instant.now().isBefore(flashUntil);
        return row(
                        text(path).fg(SKY).bold().length(path.length()),
                        text(showFlash ? flash + " " : "")
                                .fg(showFlash ? flashColor : Color.GRAY)
                                .right()
                                .fill())
                .length(1);
    }

    private Element keyBar() {
        List<Element> parts = new ArrayList<>();
        for (String[] hint : hints()) {
            parts.add(keyHint(hint[0], hint[1]));
        }
        parts.add(spacer());
        return row(parts.toArray(Element[]::new)).length(1);
    }

    private static Row taskRow(Task task) {
        Duration time = task.elapsed();
        String elapsed = !task.hasStarted()
                ? "-"
                : time.toMinutes() > 0
                        ? "%dm%02ds".formatted(time.toMinutes(), time.toSecondsPart())
                        : "%ds".formatted(time.toSeconds());
        return Row.from("#" + task.id(), statusLabel(task), task.name(), elapsed)
                .style(Style.EMPTY.fg(statusColor(task.status())));
    }

    private static String statusLabel(Task task) {
        return switch (task.status()) {
            case QUEUED -> "… queued";
            case RUNNING -> "⟳ running";
            case CANCELLING -> "⟳ stopping";
            case SUCCEEDED -> "✓ done";
            case FAILED -> "✗ failed";
            case CANCELLED -> task.hasStarted() ? "■ stopped" : "- skipped";
        };
    }

    private static Color statusColor(TaskStatus status) {
        return switch (status) {
            case QUEUED -> SKY;
            case RUNNING, CANCELLING -> Color.YELLOW;
            case SUCCEEDED -> Color.GREEN;
            case FAILED -> Color.RED;
            case CANCELLED -> Color.DARK_GRAY;
        };
    }

    private static TextElement logLine(String line) {
        if (line.startsWith("ERROR") || line.startsWith("SEVERE") || line.startsWith("[ERROR]")) {
            return text(line).fg(Color.RED);
        }
        if (line.startsWith("WARN") || line.startsWith("[WARNING]")) {
            return text(line).fg(Color.YELLOW);
        }
        return text(line);
    }

    // Events

    private EventResult onGlobalEvent(Event event) {
        if (pendingRun != null) {
            // Modal until answered
            focus(CONFIRM);
            return event instanceof KeyEvent key && key.isCtrlC() ? EventResult.UNHANDLED : EventResult.HANDLED;
        }
        if (event instanceof MouseEvent mouse && mouse.isPress() && mouse.isLeftButton()) {
            return onClick(mouse);
        }
        if (!(event instanceof KeyEvent key)) {
            return EventResult.UNHANDLED;
        }
        if (key.isCancel()) {
            if (PROMPT.equals(focusedId())) {
                closePrompt();
            } else if (RECIPES.equals(focusedId()) && !filter.isEmpty()) {
                filter = "";
            } else {
                focus(ACTIONS);
            }
            return EventResult.HANDLED;
        }
        if (key.isChar(':')) {
            openPrompt(Prompt.COMMAND, "");
            return EventResult.HANDLED;
        }
        if (key.isChar('/')) {
            actionsTable.select(actions.indexOf(Action.RECIPES));
            focusBeforePrompt = RECIPES;
            openPrompt(Prompt.FILTER, filter);
            return EventResult.HANDLED;
        }
        return EventResult.UNHANDLED;
    }

    private EventResult onActionsKey(KeyEvent event) {
        if (event.isRight() || event.isConfirm()) {
            openAction(actions.get(actionsTable.selected()));
            return EventResult.HANDLED;
        }
        return EventResult.UNHANDLED;
    }

    private EventResult onRecipesKey(KeyEvent event) {
        RecipeInfo recipe = selectedRecipe();
        if (recipe == null) {
            return EventResult.UNHANDLED;
        }
        if (event.isConfirm() || event.isChar('d')) {
            openRecipePrompt(Prompt.DRY_RUN, recipe.name());
            return EventResult.HANDLED;
        }
        if (event.isChar('r')) {
            openRecipePrompt(Prompt.RUN, recipe.name());
            return EventResult.HANDLED;
        }
        return EventResult.UNHANDLED;
    }

    private EventResult onConfirmKey(KeyEvent event) {
        if (event.isCtrlC()) {
            return EventResult.UNHANDLED;
        }
        if (event.isCharIgnoreCase('y')) {
            PendingRun run = pendingRun;
            pendingRun = null;
            focus(TASKS);
            queueRecipe(run.recipe(), run.plugins(), false);
        } else if (event.isCharIgnoreCase('n') || event.isCancel()) {
            pendingRun = null;
            focus(RECIPES);
            notify("Run cancelled", Color.GRAY);
        }
        return EventResult.HANDLED;
    }

    private EventResult onTasksKey(KeyEvent event) {
        Task task = selectedTask();
        if (event.isChar('c')) {
            notify("Cleared %d finished tasks".formatted(queue.clearFinished()), Color.GREEN);
            return EventResult.HANDLED;
        }
        if (task == null) {
            return EventResult.UNHANDLED;
        }
        if (event.isChar('s')) {
            if (queue.cancel(task)) {
                notify(
                        task.status() == TaskStatus.CANCELLING
                                ? "Stopping #%d, it ends once the current step is done".formatted(task.id())
                                : "Skipped #%d".formatted(task.id()),
                        Color.YELLOW);
            } else {
                notify("#%d is already finished".formatted(task.id()), Color.GRAY);
            }
            return EventResult.HANDLED;
        }
        if (event.isChar('d') || event.isDeleteForward()) {
            if (queue.remove(task)) {
                notify("Deleted #%d".formatted(task.id()), Color.GREEN);
            } else {
                notify("#%d is running, press <s> to stop it first".formatted(task.id()), Color.RED);
            }
            return EventResult.HANDLED;
        }
        boolean earlier = event.isChar('K') || (event.isUp() && event.hasShift());
        boolean later = event.isChar('J') || (event.isDown() && event.hasShift());
        if (earlier || later) {
            if (queue.move(task, earlier ? -1 : 1)) {
                tasksTable.select(queue.tasks().indexOf(task));
            } else {
                notify("Only queued tasks can be reordered", Color.GRAY);
            }
            return EventResult.HANDLED;
        }
        return EventResult.UNHANDLED;
    }

    private void openAction(Action action) {
        actionsTable.select(actions.indexOf(action));
        focus(action == Action.FETCH_METADATA ? PLUGIN : RECIPES);
    }

    private void openRecipePrompt(Prompt kind, String recipe) {
        promptRecipe = recipe;
        openPrompt(kind, lastPlugins);
    }

    private void openPrompt(Prompt kind, String text) {
        if (prompt == Prompt.NONE && focusBeforePrompt == null) {
            focusBeforePrompt = focusedId();
        }
        prompt = kind;
        promptInput.setText(text);
        promptInput.moveCursorToEnd();
        focus(PROMPT);
    }

    private void closePrompt() {
        prompt = Prompt.NONE;
        focus(focusBeforePrompt == null || focusBeforePrompt.equals(PROMPT) ? ACTIONS : focusBeforePrompt);
        focusBeforePrompt = null;
    }

    private void submitPrompt() {
        String value = promptInput.text().strip();
        Prompt kind = prompt;
        closePrompt();
        switch (kind) {
            case FILTER -> {
                filter = value;
                recipesTable.select(0);
                focus(RECIPES);
            }
            case DRY_RUN, RUN -> requestRecipe(promptRecipe, value, kind == Prompt.DRY_RUN);
            default -> runCommand(value);
        }
    }

    private void runCommand(String line) {
        if (line.isEmpty()) {
            return;
        }
        String[] parts = line.split("\\s+", 2);
        String command = parts[0];
        String argument = parts.length > 1 ? parts[1].strip() : "";
        switch (command) {
            case "q", "quit", "exit" -> quit();
            case "t", "tasks" -> focus(TASKS);
            case "l", "logs" -> focus(LOGS);
            case "a", "actions" -> focus(ACTIONS);
            case "clear" -> notify("Cleared %d finished tasks".formatted(queue.clearFinished()), Color.GREEN);
            case "dry-run", "dr", "run" -> {
                String[] recipeAndPlugins = argument.split("\\s+", 2);
                if (recipeAndPlugins[0].isEmpty()) {
                    notify("Usage: %s <recipe> <plugins>".formatted(command), Color.RED);
                } else if (recipes().stream().noneMatch(recipe -> recipe.name().equals(recipeAndPlugins[0]))) {
                    notify("Unknown recipe: " + recipeAndPlugins[0], Color.RED);
                } else {
                    requestRecipe(
                            recipeAndPlugins[0],
                            recipeAndPlugins.length > 1 ? recipeAndPlugins[1] : "",
                            !command.equals("run"));
                }
            }
            default ->
                Action.fromCommand(command)
                        .ifPresentOrElse(
                                action -> {
                                    openAction(action);
                                    if (action == Action.FETCH_METADATA && !argument.isEmpty()) {
                                        submitFetchMetadata(argument);
                                        focus(TASKS);
                                    } else if (action == Action.RECIPES) {
                                        filter = argument;
                                        recipesTable.select(0);
                                    }
                                },
                                () -> notify("Unknown command: " + command, Color.RED));
        }
    }

    private void submitFetchMetadata(String value) {
        String plugin = value.strip();
        if (plugin.isEmpty()) {
            notify("A plugin name or path is required", Color.RED);
            return;
        }
        pluginInput.clear();
        Task task = queue.submit(Action.FETCH_METADATA.label() + " " + plugin, () -> backend.fetchMetadata(plugin));
        tasksTable.select(queue.tasks().indexOf(task));
        notify("Queued #%d %s".formatted(task.id(), task.name()), SKY);
    }

    /**
     * Queue a dry-run, or ask to confirm a run since it opens pull requests
     */
    private void requestRecipe(String recipe, String value, boolean dryRun) {
        List<String> plugins = Arrays.stream(value.split("[\\s,]+"))
                .filter(plugin -> !plugin.isBlank())
                .distinct()
                .toList();
        if (plugins.isEmpty()) {
            notify("At least one plugin name or path is required", Color.RED);
            return;
        }
        lastPlugins = String.join(" ", plugins);
        if (dryRun) {
            queueRecipe(recipe, plugins, true);
        } else {
            pendingRun = new PendingRun(recipe, plugins);
            focus(CONFIRM);
        }
    }

    private void queueRecipe(String recipe, List<String> plugins, boolean dryRun) {
        String mode = dryRun ? "dry-run" : "run";
        Task last = null;
        for (String plugin : plugins) {
            last = queue.submit(
                    "%s %s %s".formatted(mode, recipe, plugin), () -> backend.applyRecipe(recipe, plugin, dryRun));
        }
        tasksTable.select(queue.tasks().indexOf(last));
        notify(
                "Queued %d %s task%s for %s".formatted(plugins.size(), mode, plugins.size() > 1 ? "s" : "", recipe),
                dryRun ? SKY : ORANGE);
    }

    private List<RecipeInfo> recipes() {
        if (recipes == null) {
            recipes = backend.recipes();
        }
        return recipes;
    }

    private RecipeInfo selectedRecipe() {
        return shownRecipes.isEmpty()
                ? null
                : shownRecipes.get(Math.min(recipesTable.selected(), shownRecipes.size() - 1));
    }

    private void notifyFinishedTasks() {
        List<Task> tasks = queue.tasks();
        lastStatus.keySet().retainAll(tasks);
        for (Task task : tasks) {
            TaskStatus status = task.status();
            TaskStatus previous = lastStatus.put(task, status);
            if (previous != null && previous != status && status.isDone() && previous != TaskStatus.QUEUED) {
                notify("#%d %s: %s".formatted(task.id(), task.name(), statusLabel(task)), statusColor(status));
            }
        }
    }

    private void notify(String message, Color color) {
        flash = message;
        flashColor = color;
        flashUntil = Instant.now().plus(FLASH_DURATION);
    }

    private Task selectedTask() {
        List<Task> tasks = queue.tasks();
        return tasks.isEmpty() ? null : tasks.get(Math.min(tasksTable.selected(), tasks.size() - 1));
    }

    private String focusedId() {
        return runner().focusManager().focusedId();
    }

    /**
     * Focus the pane under a left click: the toolkit click-to-focus misses some panes and clears the focus instead
     */
    private EventResult onClick(MouseEvent event) {
        for (Map.Entry<String, StyledElement<?>> target : clickTargets) {
            Rect area = target.getValue().renderedArea();
            if (area != null && area.contains(event.x(), event.y())) {
                focus(target.getKey());
                for (TableView table : List.of(actionsTable, recipesTable, tasksTable)) {
                    if (table.id().equals(target.getKey())) {
                        table.click(event.y());
                    }
                }
                break;
            }
        }
        return EventResult.HANDLED;
    }

    private <T extends StyledElement<?>> T clickTarget(String id, T element) {
        clickTargets.add(Map.entry(id, element));
        return element;
    }

    private void focus(String id) {
        runner().focusManager().setFocus(id);
    }

    private Color borderColor(String id) {
        return id.equals(focusedId()) ? ACCENT : Color.DARK_GRAY;
    }

    private static String escape(String value) {
        return value == null ? "?" : value.replace("[", "[[").replace("]", "]]");
    }
}
