package io.jenkins.tools.pluginmodernizer.tui;

import static dev.tamboui.toolkit.Toolkit.column;
import static dev.tamboui.toolkit.Toolkit.dialog;
import static dev.tamboui.toolkit.Toolkit.list;
import static dev.tamboui.toolkit.Toolkit.panel;
import static dev.tamboui.toolkit.Toolkit.row;
import static dev.tamboui.toolkit.Toolkit.spacer;
import static dev.tamboui.toolkit.Toolkit.stack;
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
import dev.tamboui.tui.event.PasteEvent;
import dev.tamboui.widgets.input.TextInputState;
import dev.tamboui.widgets.table.Cell;
import dev.tamboui.widgets.table.Row;
import io.jenkins.tools.pluginmodernizer.tui.task.Task;
import io.jenkins.tools.pluginmodernizer.tui.task.TaskQueue;
import io.jenkins.tools.pluginmodernizer.tui.task.TaskStatus;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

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
    private static final String DOCTOR = "doctor";
    private static final String TASKS = "tasks";
    private static final String LOGS = "logs";
    private static final String PROMPT = "prompt";
    private static final String APPLY_PLUGINS = "apply-plugins";
    private static final String APPLY_DRY_RUN = "apply-dry-run";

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
        FILTER
    }

    private final ModernizerBackend backend;
    private final TaskQueue queue;
    private final List<Action> actions = List.of(Action.values());
    private final TextInputState pluginInput = new TextInputState();
    private final TextInputState promptInput = new TextInputState();
    private final TextInputState applyPlugins = new TextInputState();
    private final PathCompleter completer = PathCompleter.forCurrentDirectory();
    private final InputCompletion pluginCompletion = new InputCompletion(pluginInput, completer);
    private final InputCompletion applyCompletion = new InputCompletion(applyPlugins, completer);
    private final InputCompletion promptCompletion =
            new InputCompletion(promptInput, new CommandCompleter(this::recipes, completer));
    private final TableView actionsTable = new TableView(ACTIONS, this::onActionsKey);
    private final TableView recipesTable = new TableView(RECIPES, this::onRecipesKey);
    private final TableView tasksTable = new TableView(TASKS, this::onTasksKey);
    private final TableView doctorTable = new TableView(DOCTOR, this::onDoctorKey);
    private final ListElement<?> logsList;
    private final Map<Task, TaskStatus> lastStatus = new HashMap<>();
    private final List<Map.Entry<String, StyledElement<?>>> clickTargets = new ArrayList<>();

    private List<RecipeInfo> recipes;
    private List<RecipeInfo> shownRecipes = List.of();
    private volatile List<DoctorCheck> doctorChecks;
    private volatile boolean doctorRunning;
    private volatile Instant doctorCheckedAt;
    /** Check shown on each row of the doctor table, null for section titles */
    private List<DoctorCheck> doctorRows = List.of();

    private String lastPlugins = "";
    private RecipeInfo applyRecipe;
    private boolean applyDryRun = true;
    private String focusBeforeDialog;
    private Prompt prompt = Prompt.NONE;
    private String focusBeforePrompt;
    private String filter = "";
    private String flash;
    private Color flashColor;
    private Instant flashUntil = Instant.MIN;
    /** Mouse capture is off so the terminal can select text */
    private boolean selectingText;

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
        return TuiConfig.builder().mouseCapture(true).bracketedPaste(true).build();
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
        if (prompt != Prompt.NONE) {
            rows.add(promptBar());
        }
        rows.add(row(
                        actionsPane().length(26),
                        switch (action) {
                            case FETCH_METADATA -> fetchMetadataPane();
                            case RECIPES -> recipesPane();
                            case DOCTOR -> doctorPane();
                        })
                .fill());
        rows.add(row(tasksPane().length(62), logsPane()).fill());
        rows.add(statusLine(action));
        rows.add(keyBar());
        Element screen = column(rows.toArray(Element[]::new));
        return applyRecipe == null ? screen : stack(screen, applyDialog());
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
            case PLUGIN -> addInputHints(hints, pluginCompletion, "queue task", "back");
            case APPLY_PLUGINS -> {
                addInputHints(hints, applyCompletion, applyDryRun ? "dry-run" : "run", "cancel");
                hints.add(new String[] {"tab", "dry-run option"});
            }
            case APPLY_DRY_RUN -> {
                hints.add(new String[] {"space", "toggle"});
                hints.add(new String[] {"enter", applyDryRun ? "dry-run" : "run"});
                hints.add(new String[] {"tab", "plugins"});
                hints.add(new String[] {"esc", "cancel"});
            }
            case RECIPES -> {
                hints.add(new String[] {"enter", "apply"});
                hints.add(new String[] {"/", "filter"});
                hints.add(new String[] {"esc", filter.isEmpty() ? "back" : "clear filter"});
                hints.add(new String[] {"g/G", "top/bottom"});
            }
            case DOCTOR -> {
                hints.add(new String[] {"r", "check again"});
                hints.add(new String[] {"↑↓", "select"});
                hints.add(new String[] {"esc", "back"});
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
                if (prompt == Prompt.COMMAND && promptCompletion.active()) {
                    hints.add(new String[] {"tab", "complete"});
                    hints.add(new String[] {"↑↓", "select"});
                }
                hints.add(new String[] {"enter", prompt == Prompt.FILTER ? "apply" : "run"});
                hints.add(new String[] {"esc", "cancel"});
            }
            default -> {
                // No contextual keys
            }
        }
        boolean typing = PLUGIN.equals(focused) || PROMPT.equals(focused) || applyRecipe != null;
        if (!typing) {
            hints.add(new String[] {":", "command"});
            if (!RECIPES.equals(focused)) {
                hints.add(new String[] {"/", "filter recipes"});
            }
            hints.add(new String[] {"v", selectingText ? "end selection" : "select text"});
        }
        if (applyRecipe == null && !PROMPT.equals(focused)) {
            hints.add(new String[] {"tab", "next pane"});
        }
        hints.add(new String[] {typing ? "ctrl-c" : "q", "quit"});
        return hints;
    }

    private static void addInputHints(List<String[]> hints, InputCompletion completion, String submit, String cancel) {
        if (completion.active()) {
            hints.add(new String[] {"↑↓", "select"});
            hints.add(new String[] {"tab", "complete"});
            hints.add(new String[] {"enter", "pick"});
            hints.add(new String[] {"esc", "hide list"});
        } else {
            hints.add(new String[] {"enter", submit});
            hints.add(new String[] {"@", "complete a path"});
            hints.add(new String[] {"esc", cancel});
        }
    }

    private Element promptBar() {
        String title =
                switch (prompt) {
                    case COMMAND -> " › command ";
                    case FILTER -> " › filter recipes ";
                    case NONE -> "";
                };
        String placeholder =
                switch (prompt) {
                    case COMMAND ->
                        "fetch-metadata <plugins> | dry-run|run <recipe> [plugins] | recipes [filter] | doctor | tasks | logs | quit";
                    default -> "name or description";
                };
        Color color = ORANGE;
        boolean command = prompt == Prompt.COMMAND;
        if (command) {
            promptCompletion.refresh();
        }
        Element input = clickTarget(
                PROMPT,
                textInput(promptInput)
                        .id(PROMPT)
                        .title(title)
                        .placeholder(placeholder)
                        .rounded()
                        .borderColor(color)
                        .focusedBorderColor(color)
                        .onSubmit(this::submitPrompt)
                        .onKeyEvent(event -> command ? promptCompletion.onKey(event) : EventResult.UNHANDLED)
                        .length(3));
        if (!command || !promptCompletion.active()) {
            return input;
        }
        return column(input, promptCompletion.render()).length(3 + promptCompletion.height());
    }

    private Element applyDialog() {
        applyCompletion.refresh();
        Color color = applyDryRun ? SKY : JENKINS_RED;
        boolean checkboxFocused = APPLY_DRY_RUN.equals(focusedId());
        TextElement checkbox = text((applyDryRun ? " [x]" : " [ ]") + " Dry-run ")
                .fg(checkboxFocused ? Color.BLACK : color)
                .bold();
        if (checkboxFocused) {
            checkbox = checkbox.bg(color);
        }
        String effect = applyDryRun
                ? "Applies the recipe locally, nothing is pushed."
                : "Forks each repository, pushes a branch and opens %s on GitHub."
                        .formatted(backend.draft() ? "a draft pull request" : "a pull request");
        return dialog(
                        " Apply " + applyRecipe.name() + " ",
                        text(applyRecipe.description())
                                .fg(Color.GRAY)
                                .overflow(Overflow.WRAP_WORD)
                                .length(2),
                        clickTarget(
                                APPLY_PLUGINS,
                                textInput(applyPlugins)
                                        .id(APPLY_PLUGINS)
                                        .title(" Plugins ")
                                        .placeholder("names, @folder or @plugins.txt")
                                        .rounded()
                                        .borderColor(Color.DARK_GRAY)
                                        .focusedBorderColor(color)
                                        .onSubmit(this::submitApply)
                                        .onKeyEvent(this::onApplyPluginsKey)
                                        .length(3)),
                        applyCompletion.render(),
                        row(
                                        clickTarget(
                                                APPLY_DRY_RUN,
                                                checkbox.id(APPLY_DRY_RUN)
                                                        .focusable()
                                                        .onKeyEvent(this::onDryRunKey)
                                                        .length(13)),
                                        text(" " + effect)
                                                .fg(applyDryRun ? Color.GRAY : JENKINS_RED)
                                                .fill())
                                .length(1),
                        spacer(1),
                        row(
                                        keyHint("enter", applyDryRun ? "dry-run" : "run"),
                                        keyHint("tab", "next field"),
                                        keyHint("space", "toggle dry-run"),
                                        keyHint("esc", "cancel"),
                                        spacer())
                                .length(1))
                .rounded()
                .borderColor(color)
                .width(86)
                .length(11 + applyCompletion.height());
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
                        " Actions ", borderColor(ACTIONS), null, rows, Constraint.fill(), Constraint.length(3)));
    }

    private Element fetchMetadataPane() {
        pluginCompletion.refresh();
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
                                        .placeholder("e.g. login-theme, @./my-plugin or @plugins.txt")
                                        .rounded()
                                        .borderColor(Color.DARK_GRAY)
                                        .focusedBorderColor(ACCENT)
                                        .onSubmit(this::submitPluginInput)
                                        .onKeyEvent(pluginCompletion::onKey)
                                        .length(3),
                                pluginCompletion.render(),
                                row(keyHint("enter", "adds a task to the queue"), spacer())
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

    private Element doctorPane() {
        if (doctorChecks == null) {
            refreshDoctor();
        }
        List<DoctorCheck> checks = doctorChecks == null ? List.of() : doctorChecks;
        List<Row> rows = new ArrayList<>();
        List<DoctorCheck> shown = new ArrayList<>();
        String section = null;
        for (DoctorCheck check : checks) {
            if (!check.section().equals(section)) {
                section = check.section();
                rows.add(Row.from(
                        Cell.from(section).style(Style.EMPTY.fg(LIGHT_BLUE).bold()), Cell.from("")));
                shown.add(null);
            }
            rows.add(Row.from(
                    Cell.from(doctorSymbol(check.level()) + " " + check.name())
                            .style(Style.EMPTY.fg(doctorColor(check.level()))),
                    Cell.from(check.value()).style(Style.EMPTY.fg(Color.WHITE))));
            shown.add(check);
        }
        doctorRows = shown;
        Element table = clickTarget(
                DOCTOR,
                doctorTable
                        .render(
                                doctorTitle(checks),
                                borderColor(DOCTOR),
                                null,
                                rows,
                                Constraint.length(24),
                                Constraint.fill())
                        .fill());
        DoctorCheck selected = selectedDoctorCheck();
        String details = doctorChecks == null
                ? "Validating the configuration and looking for installed JDKs…"
                : selected == null ? "Select a check to see its full value" : selected.value();
        return column(
                        table,
                        clickTarget(
                                DOCTOR,
                                panel(" Details ", text(details).overflow(Overflow.WRAP_WORD))
                                        .rounded()
                                        .borderColor(Color.DARK_GRAY)
                                        .length(4)))
                .fill();
    }

    private String doctorTitle(List<DoctorCheck> checks) {
        if (doctorChecks == null || doctorRunning) {
            return " Doctor · checking… ";
        }
        long errors = checks.stream()
                .filter(check -> check.level() == DoctorCheck.Level.ERROR)
                .count();
        long warnings = checks.stream()
                .filter(check -> check.level() == DoctorCheck.Level.WARNING)
                .count();
        String summary = errors == 0 && warnings == 0
                ? "all good"
                : "%d error%s · %d warning%s"
                        .formatted(errors, errors == 1 ? "" : "s", warnings, warnings == 1 ? "" : "s");
        return " Doctor · %s · checked at %tT ".formatted(summary, doctorCheckedAt.toEpochMilli());
    }

    private static String doctorSymbol(DoctorCheck.Level level) {
        return switch (level) {
            case OK -> "✓";
            case INFO -> "·";
            case WARNING -> "!";
            case ERROR -> "✗";
        };
    }

    private static Color doctorColor(DoctorCheck.Level level) {
        return switch (level) {
            case OK -> Color.GREEN;
            case INFO -> Color.GRAY;
            case WARNING -> Color.YELLOW;
            case ERROR -> Color.RED;
        };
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
        if (task != null && !task.hasStarted() && lines.isEmpty()) {
            String waiting = queue.running()
                    .map(running -> "Queued, starts after #%d %s".formatted(running.id(), running.name()))
                    .orElse("Queued");
            logsList.elements(text(waiting).fg(Color.GRAY));
        } else {
            logsList.elements(lines.stream().map(InteractiveApp::logLine).toArray(StyledElement[]::new));
        }
        String title = task == null ? " Logs " : " Logs · #%d %s ".formatted(task.id(), task.name());
        return clickTarget(
                LOGS,
                panel(title, logsList).rounded().borderColor(borderColor(LOGS)).fill());
    }

    private Element statusLine(Action action) {
        String focused = focusedId();
        String path = " " + action.label();
        if (focused != null
                && !focused.equals(ACTIONS)
                && !focused.equals(PLUGIN)
                && !focused.equals(RECIPES)
                && !focused.equals(DOCTOR)) {
            path += " › "
                    + switch (focused) {
                        case PROMPT -> prompt.name().toLowerCase(Locale.ROOT).replace('_', '-');
                        case APPLY_PLUGINS, APPLY_DRY_RUN -> "apply " + applyRecipe.name();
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
        if (event instanceof PasteEvent paste) {
            return onPaste(paste);
        }
        if (applyRecipe != null) {
            return onDialogEvent(event);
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
        if (key.isChar('v')) {
            toggleTextSelection();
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

    /**
     * Insert pasted text in the focused input. Line breaks become spaces, inputs are single line.
     */
    private EventResult onPaste(PasteEvent event) {
        TextInputState input =
                switch (focusedId() == null ? "" : focusedId()) {
                    case PLUGIN -> pluginInput;
                    case PROMPT -> promptInput;
                    case APPLY_PLUGINS -> applyPlugins;
                    default -> null;
                };
        if (input == null) {
            return EventResult.UNHANDLED;
        }
        input.insert(event.text().strip().replaceAll("\\s*\\R\\s*", " "));
        return EventResult.HANDLED;
    }

    /**
     * Release the mouse so the terminal can select and copy text, or capture it again for clicks and scrolling
     */
    private void toggleTextSelection() {
        try {
            if (selectingText) {
                runner().tuiRunner().backend().enableMouseCapture();
                notify("Mouse captured again", SKY);
            } else {
                runner().tuiRunner().backend().disableMouseCapture();
                notify("Select text with the mouse to copy it, press v when done", SKY);
            }
            runner().tuiRunner().backend().flush();
            selectingText = !selectingText;
        } catch (IOException e) {
            notify("Cannot change mouse capture: " + e.getMessage(), Color.RED);
        }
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
        if (event.isConfirm()) {
            openApply(recipe, lastPlugins, true);
            return EventResult.HANDLED;
        }
        return EventResult.UNHANDLED;
    }

    /**
     * The apply dialog is modal: clicks outside it and keys its fields ignore are dropped
     */
    private EventResult onDialogEvent(Event event) {
        if (event instanceof MouseEvent mouse && mouse.isPress() && mouse.isLeftButton()) {
            for (Map.Entry<String, StyledElement<?>> target : clickTargets) {
                Rect area = target.getValue().renderedArea();
                boolean inDialog =
                        target.getKey().equals(APPLY_PLUGINS) || target.getKey().equals(APPLY_DRY_RUN);
                if (inDialog && area != null && area.contains(mouse.x(), mouse.y())) {
                    if (target.getKey().equals(APPLY_DRY_RUN)) {
                        applyDryRun = !applyDryRun;
                    }
                    focus(target.getKey());
                }
            }
            return EventResult.HANDLED;
        }
        if (event instanceof KeyEvent key) {
            if (key.isCtrlC()) {
                return EventResult.UNHANDLED;
            }
            if (key.isCancel()) {
                closeApply();
            }
            return EventResult.HANDLED;
        }
        return EventResult.UNHANDLED;
    }

    private EventResult onApplyPluginsKey(KeyEvent event) {
        if (applyCompletion.onKey(event).isHandled()) {
            return EventResult.HANDLED;
        }
        if (event.isFocusNext() || event.isFocusPrevious()) {
            focus(APPLY_DRY_RUN);
            return EventResult.HANDLED;
        }
        return EventResult.UNHANDLED;
    }

    private EventResult onDryRunKey(KeyEvent event) {
        if (event.isChar(' ') || event.isSelect()) {
            applyDryRun = !applyDryRun;
        } else if (event.isConfirm()) {
            submitApply();
        } else if (event.isFocusNext() || event.isFocusPrevious()) {
            focus(APPLY_PLUGINS);
        } else {
            return EventResult.UNHANDLED;
        }
        return EventResult.HANDLED;
    }

    private EventResult onDoctorKey(KeyEvent event) {
        if (event.isChar('r')) {
            refreshDoctor();
            return EventResult.HANDLED;
        }
        return EventResult.UNHANDLED;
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
        focus(
                switch (action) {
                    case FETCH_METADATA -> PLUGIN;
                    case RECIPES -> RECIPES;
                    case DOCTOR -> DOCTOR;
                });
        if (action == Action.DOCTOR) {
            refreshDoctor();
        }
    }

    /**
     * Run the doctor checks in the background: they call Maven and GitHub
     */
    private void refreshDoctor() {
        if (doctorRunning) {
            return;
        }
        doctorRunning = true;
        Thread.ofPlatform().daemon().name("doctor").start(() -> {
            List<DoctorCheck> checks;
            try {
                checks = List.copyOf(backend.doctor());
            } catch (RuntimeException e) {
                checks = List.of(DoctorCheck.error("Doctor", "Checks failed", String.valueOf(e.getMessage())));
            }
            doctorCheckedAt = Instant.now();
            doctorChecks = checks;
            doctorRunning = false;
        });
    }

    private DoctorCheck selectedDoctorCheck() {
        return doctorRows.isEmpty() ? null : doctorRows.get(Math.min(doctorTable.selected(), doctorRows.size() - 1));
    }

    private void openApply(RecipeInfo recipe, String plugins, boolean dryRun) {
        applyRecipe = recipe;
        applyDryRun = dryRun;
        applyPlugins.setText(plugins);
        applyPlugins.moveCursorToEnd();
        focusBeforeDialog = focusedId();
        focus(APPLY_PLUGINS);
    }

    private void closeApply() {
        applyRecipe = null;
        focus(focusBeforeDialog == null ? RECIPES : focusBeforeDialog);
        focusBeforeDialog = null;
    }

    private void submitApply() {
        if (applyCompletion.acceptOnEnter()) {
            return;
        }
        List<String> plugins = resolvePlugins(applyPlugins.text());
        if (plugins == null) {
            return;
        }
        if (plugins.isEmpty()) {
            notify("At least one plugin name or path is required", Color.RED);
            return;
        }
        lastPlugins = applyPlugins.text().strip();
        RecipeInfo recipe = applyRecipe;
        boolean dryRun = applyDryRun;
        closeApply();
        queueRecipe(recipe.name(), plugins, dryRun);
        focus(TASKS);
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
        // Tab completes commands and recipes, Enter runs the command but still enters directories
        if (prompt == Prompt.COMMAND && promptCompletion.acceptOnEnter(true)) {
            return;
        }
        String value = promptInput.text().strip();
        Prompt kind = prompt;
        closePrompt();
        switch (kind) {
            case FILTER -> {
                filter = value;
                recipesTable.select(0);
                focus(RECIPES);
            }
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
                if (!openRecipeCommand(argument, !command.equals("run"))) {
                    String recipe = argument.split("\\s+", 2)[0];
                    notify(
                            recipe.isEmpty()
                                    ? "Usage: %s <recipe> [plugins]".formatted(command)
                                    : "Unknown recipe: " + recipe,
                            Color.RED);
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
                                    } else if (action == Action.RECIPES && !openRecipeCommand(argument, true)) {
                                        // Not a recipe name: filter the recipes
                                        filter = argument;
                                        recipesTable.select(0);
                                    }
                                },
                                () -> notify("Unknown command: " + command, Color.RED));
        }
    }

    /**
     * Open the apply dialog for {@code <recipe> [plugins]}, with the last plugins when none are given
     * @param argument the command argument
     * @param dryRun initial state of the dry-run option
     * @return false if the first word is not a recipe name
     */
    private boolean openRecipeCommand(String argument, boolean dryRun) {
        String[] recipeAndPlugins = argument.strip().split("\\s+", 2);
        Optional<RecipeInfo> recipe = recipes().stream()
                .filter(candidate -> candidate.name().equalsIgnoreCase(recipeAndPlugins[0]))
                .findFirst();
        recipe.ifPresent(
                found -> openApply(found, recipeAndPlugins.length > 1 ? recipeAndPlugins[1] : lastPlugins, dryRun));
        return recipe.isPresent();
    }

    private void submitPluginInput() {
        if (!pluginCompletion.acceptOnEnter()) {
            submitFetchMetadata(pluginInput.text());
        }
    }

    private void submitFetchMetadata(String value) {
        List<String> plugins = resolvePlugins(value);
        if (plugins == null) {
            return;
        }
        if (plugins.isEmpty()) {
            notify("A plugin name or path is required", Color.RED);
            return;
        }
        pluginInput.clear();
        Task first = null;
        Task last = null;
        for (String plugin : plugins) {
            last = queue.submit(
                    Action.FETCH_METADATA.label() + " " + displayName(plugin), () -> backend.fetchMetadata(plugin));
            first = first == null ? last : first;
        }
        selectBatch(first);
        notify(
                plugins.size() == 1
                        ? "Queued #%d %s".formatted(last.id(), last.name())
                        : "Queued %d fetch-metadata tasks".formatted(plugins.size()),
                SKY);
    }

    /**
     * Split what the user typed into plugins. An {@code @path} is resolved against the working directory, then a file
     * expands to the plugins it lists and a directory is a local plugin.
     * @return the plugins, or null if a value cannot be read
     */
    private List<String> resolvePlugins(String text) {
        List<String> plugins = new ArrayList<>();
        for (String value : text.split("[\\s,]+")) {
            if (value.isBlank()) {
                continue;
            }
            String plugin = value.charAt(0) == PathCompleter.MARKER
                    ? completer.resolve(value.substring(1)).toString()
                    : value;
            try {
                plugins.addAll(backend.expandPlugins(plugin));
            } catch (IllegalArgumentException e) {
                notify(e.getMessage(), Color.RED);
                return null;
            }
        }
        return plugins.stream().distinct().toList();
    }

    private void queueRecipe(String recipe, List<String> plugins, boolean dryRun) {
        String mode = dryRun ? "dry-run" : "run";
        Task first = null;
        for (String plugin : plugins) {
            Task task = queue.submit(
                    "%s %s %s".formatted(mode, recipe, displayName(plugin)),
                    () -> backend.applyRecipe(recipe, plugin, dryRun));
            first = first == null ? task : first;
        }
        selectBatch(first);
        notify(
                "Queued %d %s task%s for %s".formatted(plugins.size(), mode, plugins.size() > 1 ? "s" : "", recipe),
                dryRun ? SKY : ORANGE);
    }

    /**
     * Select the first task of a batch: it runs first, so its logs show up while the others wait
     */
    private void selectBatch(Task first) {
        tasksTable.select(queue.tasks().indexOf(first));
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
                for (TableView table : List.of(actionsTable, recipesTable, tasksTable, doctorTable)) {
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

    /**
     * @return the folder name for a local plugin, the plugin name otherwise
     */
    private static String displayName(String plugin) {
        String trimmed = plugin.replaceAll("/+$", "");
        return trimmed.substring(trimmed.lastIndexOf('/') + 1);
    }

    private static String escape(String value) {
        return value == null ? "?" : value.replace("[", "[[").replace("]", "]]");
    }
}
