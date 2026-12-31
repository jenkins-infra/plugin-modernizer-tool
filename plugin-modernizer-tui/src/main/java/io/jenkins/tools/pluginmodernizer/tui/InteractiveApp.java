package io.jenkins.tools.pluginmodernizer.tui;

import static dev.tamboui.toolkit.Toolkit.column;
import static dev.tamboui.toolkit.Toolkit.dialog;
import static dev.tamboui.toolkit.Toolkit.list;
import static dev.tamboui.toolkit.Toolkit.panel;
import static dev.tamboui.toolkit.Toolkit.richText;
import static dev.tamboui.toolkit.Toolkit.row;
import static dev.tamboui.toolkit.Toolkit.spacer;
import static dev.tamboui.toolkit.Toolkit.stack;
import static dev.tamboui.toolkit.Toolkit.text;
import static dev.tamboui.toolkit.Toolkit.textInput;

import dev.tamboui.layout.Constraint;
import dev.tamboui.layout.Rect;
import dev.tamboui.layout.Size;
import dev.tamboui.style.Color;
import dev.tamboui.style.Overflow;
import dev.tamboui.style.Style;
import dev.tamboui.text.Line;
import dev.tamboui.text.Span;
import dev.tamboui.text.Text;
import dev.tamboui.toolkit.app.ToolkitApp;
import dev.tamboui.toolkit.element.Element;
import dev.tamboui.toolkit.element.StyledElement;
import dev.tamboui.toolkit.elements.ListElement;
import dev.tamboui.toolkit.elements.RichTextElement;
import dev.tamboui.toolkit.elements.TextElement;
import dev.tamboui.toolkit.event.EventResult;
import dev.tamboui.toolkit.event.KeyEventHandler;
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
import io.jenkins.tools.pluginmodernizer.tui.task.TaskSpec;
import io.jenkins.tools.pluginmodernizer.tui.task.TaskStatus;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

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
    private static final String STATUS = "status";
    private static final String MY_PLUGINS = "my-plugins";
    private static final String STATUS_INPUT = "status-input";
    private static final String TASKS = "tasks";
    private static final String LOGS = "logs";
    private static final String COPY_LOGS = "copy-logs";
    private static final String CLEAR_LOGS = "clear-logs";
    private static final String PROMPT = "prompt";
    private static final String APPLY_PLUGINS = "apply-plugins";
    private static final String APPLY_DRY_RUN = "apply-dry-run";
    private static final String CONFIRM_QUIT = "confirm-quit";
    private static final String TASK_DETAILS = "task-details";
    /** Panes where Esc goes back to the pane they were opened from */
    private static final Set<String> BACK_PANES = Set.of(STATUS, STATUS_INPUT, RECIPES, TASKS);

    private static final int DETAILS_WIDTH = 86;

    static final Color NAVY = Color.rgb(51, 80, 97);
    static final Color SKY = Color.rgb(129, 176, 196);
    private static final Color ORANGE = Color.rgb(230, 130, 40);
    /** Border color for the pane that currently has keyboard focus. */
    static final Color FOCUS_BORDER = ORANGE;

    private static final Color LIGHT_BLUE = Color.rgb(160, 210, 235);
    private static final Color JENKINS_RED = Color.rgb(210, 73, 57);
    private static final Color ACCENT = SKY;
    /** Background of the key chips, darker than the selection so white text stands out */
    private static final Style LINK_STYLE = Style.EMPTY.fg(LIGHT_BLUE).underlined();

    private static final Style MATCH_STYLE =
            Style.EMPTY.fg(Color.BLACK).bg(ORANGE).bold();
    private static final String TASKS_STRIP = "tasks-strip";
    static final int MIN_WIDTH = 80;
    static final int ACTIONS_WIDTH = 26;
    static final int MIN_HEIGHT = 20;
    /** Keys and commands listed by the help overlay */
    static final List<String[]> HELP = List.of(
            new String[] {"tab / shift-tab", "next / previous pane"},
            new String[] {"esc", "back, clear a filter or a search"},
            new String[] {"↑↓ j k", "move in a list"},
            new String[] {"g / G", "top / bottom of the recipes"},
            new String[] {":", "command prompt, with completion"},
            new String[] {"/", "filter recipes or plugins, search the logs"},
            new String[] {"n / N", "next / previous match in the logs"},
            new String[] {"x / y", "clear / copy the logs shown"},
            new String[] {"o", "open the last link of the logs"},
            new String[] {"v", "select text with the mouse"},
            new String[] {"K / J", "run a queued task earlier / later"},
            new String[] {":tasks  :logs", "show the tasks or the logs"},
            new String[] {"?", "this help"},
            new String[] {"q / ctrl-c", "quit"});

    private static final Color KEY_BLUE = Color.rgb(45, 105, 160);

    private static final Duration FLASH_DURATION = Duration.ofSeconds(6);
    private static final List<String> LOGO = List.of(
            " █▀█ █▀▄▀█  ", //
            " █▀▀ █ ▀ █  ");

    private enum Prompt {
        NONE,
        COMMAND,
        FILTER,
        PLUGIN_FILTER
    }

    private final ModernizerBackend backend;
    private final TaskQueue queue;
    private final List<Action> actions = List.of(Action.values());
    private final TextInputState pluginInput = new TextInputState();
    private final TextInputState promptInput = new TextInputState();
    private final TextInputState applyPlugins = new TextInputState();
    private final TextInputState statusInput = new TextInputState();
    private final PathCompleter completer = PathCompleter.forCurrentDirectory();
    private final Clipboard clipboard = Clipboard.forCurrentPlatform(
            sequence -> runner().tuiRunner().backend().writeRaw(sequence));
    private final InputCompletion pluginCompletion = new InputCompletion(pluginInput, completer);
    private final InputCompletion applyCompletion = new InputCompletion(applyPlugins, completer);
    private final InputCompletion statusCompletion = new InputCompletion(statusInput, completer);
    private final InputCompletion promptCompletion =
            new InputCompletion(promptInput, new CommandCompleter(this::recipes, completer));
    private final TableView actionsTable = new TableView(ACTIONS, tabbing(this::onActionsKey));
    private final TableView recipesTable = new TableView(RECIPES, tabbing(this::onRecipesKey));
    private final TableView tasksTable = new TableView(TASKS, this::onTasksKey);
    private final TableView doctorTable = new TableView(DOCTOR, tabbing(this::onDoctorKey));
    private final TableView statusTable = new TableView(STATUS, tabbing(this::onStatusKey));
    private final TableView myPluginsTable = new TableView(MY_PLUGINS, tabbing(this::onMyPluginsKey));
    private final ListElement<?> logsList;
    /** Logs pane while searching: it scrolls to its selected line, the current match, instead of the end */
    private final ListElement<?> searchList;

    private final Map<Task, TaskStatus> lastStatus = new HashMap<>();

    private int batches;
    private final List<Map.Entry<String, StyledElement<?>>> clickTargets = new ArrayList<>();
    /** Log lines of the last frame with their element, to find the link under a click */
    private final List<Map.Entry<String, StyledElement<?>>> logLines = new ArrayList<>();

    private final Browser browser = Browser.forCurrentPlatform();

    private List<RecipeInfo> recipes;
    private List<RecipeInfo> shownRecipes = List.of();
    private volatile List<DoctorCheck> doctorChecks;
    private volatile boolean doctorRunning;
    private volatile Instant doctorCheckedAt;

    /** Status shown by the status action, null before the first lookup */
    private volatile PluginStatusInfo statusInfo;
    /** Plugin whose status is being collected, null when idle */
    private volatile String statusLoading;
    /** Plugin name or path of the last lookup, to look it up again */
    private String statusPlugin;
    /** Incremented on each lookup so a slow lookup does not replace a newer one */
    private volatile int statusGeneration;
    /** Link of each row of the status table, null for rows without one */
    private List<String> statusLinks = List.of();
    /** True to list all open pull requests in the status, false for those of the modernizer only */
    private boolean allPullRequests;

    /** Plugins of the maintainer, null until loaded */
    private volatile List<PluginStatusInfo> myPlugins;

    private volatile boolean myPluginsLoading;
    private volatile String myPluginsError;
    /** Labels or names to filter my plugins, empty to show all */
    private String pluginFilter = "";
    /** Plugins in the order shown, to find the selected one */
    private List<PluginStatusInfo> shownMyPlugins = List.of();
    /** Plugins marked to queue a recipe or fetch-metadata on all of them */
    private final Set<String> markedPlugins = new LinkedHashSet<>();

    /**
     * Where Esc goes back to after moving from a pane to another, like from my plugins to a status, then to recipes
     */
    private record Back(Action action, String focus) {}

    private final Deque<Back> backStack = new ArrayDeque<>();

    /** Version of the modernizer, read once */
    private String version;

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
    /** Quit was asked while tasks are running or queued, and waits for a confirmation */
    private boolean confirmQuit;
    /** The help overlay is open, any key closes it */
    private boolean showHelp;
    /** Task shown in the details dialog, null when it is closed */
    private Task detailsTask;
    /** Text searched in the logs, empty without search */
    private String logSearch = "";
    /** Task whose logs the cursor is on, to go back to the first match when another task is selected */
    private Task searchTask;
    /** Move the cursor to the first match on the next frame */
    private boolean searchJump;

    private String focusBeforeQuit;
    private String focusBeforeDetails;

    public InteractiveApp(ModernizerBackend backend, TaskQueue queue) {
        this.backend = backend;
        this.queue = queue;
        // Restored tasks keep their batch, so new batches must not join them
        this.batches = queue.tasks().stream()
                .map(Task::spec)
                .filter(Objects::nonNull)
                .mapToInt(TaskSpec::batch)
                .max()
                .orElse(0);
        this.logsList = list().id(LOGS)
                .focusable()
                .highlightSymbol("")
                .stickyScroll()
                .scrollbar()
                .scrollbarThumbColor(ACCENT);
        this.searchList = list().id(LOGS)
                .focusable()
                .highlightSymbol("")
                .highlightStyle(Style.EMPTY.bg(NAVY))
                .autoScroll()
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
        Size size = terminalSize();
        if (size != null && (size.width() < MIN_WIDTH || size.height() < MIN_HEIGHT)) {
            return tooSmall(size);
        }
        notifyFinishedTasks();
        Action action = actions.get(actionsTable.selected());
        List<Element> rows = new ArrayList<>();
        rows.add(header());
        if (prompt != Prompt.NONE) {
            rows.add(promptBar());
        }
        rows.add(row(
                        actionsPane().length(ACTIONS_WIDTH),
                        switch (action) {
                            case MY_PLUGINS -> myPluginsPane();
                            case STATUS -> statusPane();
                            case FETCH_METADATA -> fetchMetadataPane();
                            case RECIPES -> recipesPane();
                            case DOCTOR -> doctorPane();
                        })
                .fill(2));
        if (showsWorkspace(action)) {
            rows.add(row(tasksPane().length(44), logsPane()).fill(3));
        } else if (!queue.tasks().isEmpty()) {
            rows.add(tasksStrip());
        }
        rows.add(statusLine(action));
        rows.add(keyBar());
        Element screen = column(rows.toArray(Element[]::new));
        if (applyRecipe != null) {
            screen = stack(screen, applyDialog());
        }
        if (detailsTask != null) {
            screen = stack(screen, taskDialog());
        }
        if (showHelp) {
            screen = stack(screen, helpDialog());
        }
        return confirmQuit ? stack(screen, quitDialog()) : screen;
    }

    private Size terminalSize() {
        try {
            return runner().tuiRunner().terminal().size();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static Element tooSmall(Size size) {
        return column(
                spacer(),
                text("Terminal too small").fg(ORANGE).bold().centered().length(1),
                text("%d×%d, needs at least %d×%d".formatted(size.width(), size.height(), MIN_WIDTH, MIN_HEIGHT))
                        .fg(Color.GRAY)
                        .centered()
                        .length(1),
                spacer());
    }

    private Element helpDialog() {
        int keyWidth = HELP.stream().mapToInt(help -> help[0].length()).max().orElse(0) + 2;
        List<Element> lines = new ArrayList<>();
        for (String[] help : HELP) {
            lines.add(row(
                            text(" ").length(1),
                            text(help[0]).fg(SKY).bold().length(keyWidth),
                            text(help[1]).fg(Color.WHITE).fill())
                    .length(1));
        }
        lines.add(spacer(1));
        lines.add(row(text(" ").length(1), keyHint("esc", "close"), spacer()).length(1));
        return dialog(" Keys ", lines.toArray(Element[]::new))
                .rounded()
                .borderColor(ACCENT)
                .width(64)
                .length(lines.size() + 2);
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
                                                version() + " · Java " + System.getProperty("java.version"),
                                                SKY,
                                                false),
                                        text("").bg(NAVY).fill())
                                .length(1))
                .length(2);
    }

    /**
     * The version is shown on every frame and reading it loads a resource
     */
    private String version() {
        if (version == null) {
            version = backend.version();
        }
        return version;
    }

    private static Element titleSegment(String label, Color color, boolean bold) {
        TextElement segment = text(label).fg(color).bg(NAVY).length(label.length());
        return bold ? segment.bold() : segment;
    }

    /**
     * A key drawn as a chip followed by what it does
     */
    private static Element keyHint(String key, String description) {
        return keyHint(key, description, false);
    }

    /**
     * @param band true when drawn on the navy band of the global keys
     */
    private static Element keyHint(String key, String description, boolean band) {
        String chip = " " + key + " ";
        String label = " " + description + "  ";
        TextElement labelText = text(label).fg(band ? SKY : Color.GRAY).length(label.length());
        return row(
                        text(chip).fg(Color.WHITE).bg(KEY_BLUE).bold().length(chip.length()),
                        band ? labelText.bg(NAVY) : labelText)
                .length(chip.length() + label.length());
    }

    /**
     * @return the keys of the focused pane, then the keys available everywhere
     */
    private List<List<String[]>> hints() {
        if (confirmQuit) {
            return List.of(List.of(new String[] {"y", "quit"}, new String[] {"n", "keep working"}), List.of());
        }
        if (detailsTask != null) {
            return List.of(detailsHints(), List.<String[]>of(new String[] {"ctrl-c", "quit"}));
        }
        List<String[]> hints = new ArrayList<>();
        String focused = focusedId();
        switch (focused == null ? "" : focused) {
            case ACTIONS -> {
                hints.add(new String[] {"enter", "open"});
                hints.add(new String[] {"↑↓", "select"});
            }
            case PLUGIN -> addInputHints(hints, pluginCompletion, "queue task", "back");
            case STATUS_INPUT -> addInputHints(hints, statusCompletion, "show status", "back");
            case STATUS -> {
                if (selectedStatusLink() != null) {
                    hints.add(new String[] {"enter", "open link"});
                }
                if (statusInfo != null) {
                    hints.add(new String[] {"p", allPullRequests ? "modernizer PRs only" : "all PRs"});
                    hints.add(new String[] {"a", "apply a recipe"});
                    hints.add(new String[] {"f", "fetch metadata"});
                    hints.add(new String[] {"r", "refresh"});
                }
                hints.add(new String[] {"i", "other plugin"});
                hints.add(new String[] {"esc", backStack.isEmpty() ? "back" : "go back"});
            }
            case MY_PLUGINS -> {
                if (!shownMyPlugins.isEmpty()) {
                    hints.add(new String[] {"enter", "status"});
                    hints.add(new String[] {"space", "mark"});
                    hints.add(new String[] {"a", markedPlugins.isEmpty() ? "apply a recipe" : "apply to marked"});
                    hints.add(new String[] {"f", markedPlugins.isEmpty() ? "fetch metadata" : "fetch marked"});
                    if (!markedPlugins.isEmpty()) {
                        hints.add(new String[] {"u", "unmark all"});
                    }
                }
                hints.add(new String[] {"/", "filter by label"});
                hints.add(new String[] {"r", "reload my plugins"});
                hints.add(new String[] {"esc", pluginFilter.isEmpty() ? "back" : "clear filter"});
            }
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
                hints.add(new String[] {
                    "esc", !filter.isEmpty() ? "clear filter" : backStack.isEmpty() ? "back" : "go back"
                });
                hints.add(new String[] {"g/G", "top/bottom"});
            }
            case DOCTOR -> {
                hints.add(new String[] {"r", "check again"});
                hints.add(new String[] {"↑↓", "select"});
                hints.add(new String[] {"esc", "back"});
            }
            case TASKS -> {
                if (selectedTask() != null) {
                    hints.add(new String[] {"enter", "details"});
                }
                if (succeededDryRun(selectedTask()) != null) {
                    hints.add(new String[] {"r", "run for real"});
                }
                if (selectedTask() != null && selectedTask().status().isDone()) {
                    hints.add(new String[] {"R", "restart"});
                }
                addOpenLinkHint(hints);
                if (selectedTask() != null && plugin(selectedTask()) != null) {
                    hints.add(new String[] {"i", "plugin status"});
                }
                hints.add(new String[] {"s", "skip/stop"});
                hints.add(new String[] {"d", "delete"});
                hints.add(new String[] {"c", "clear finished"});
                hints.add(new String[] {"K/J", "run earlier/later"});
            }
            case LOGS -> {
                addOpenLinkHint(hints);
                if (logSearch.isEmpty()) {
                    hints.add(new String[] {"↑↓", "scroll"});
                    hints.add(new String[] {"end", "follow"});
                } else {
                    hints.add(new String[] {"n/N", "next/previous match"});
                    hints.add(new String[] {"↑↓", "move"});
                    hints.add(new String[] {"esc", "clear search"});
                }
            }
            case PROMPT -> {
                if (prompt == Prompt.COMMAND && promptCompletion.active()) {
                    hints.add(new String[] {"tab", "complete"});
                    hints.add(new String[] {"↑↓", "select"});
                }
                hints.add(new String[] {"enter", prompt == Prompt.COMMAND ? "run" : "apply"});
                hints.add(new String[] {"esc", "cancel"});
            }
            default -> {
                // No contextual keys
            }
        }
        List<String[]> global = new ArrayList<>();
        boolean typing = typing();
        if (!typing) {
            global.add(new String[] {"?", "help"});
            global.add(new String[] {":", "command"});
            if (LOGS.equals(focused)) {
                global.add(new String[] {"/", "search logs"});
            } else if (!RECIPES.equals(focused) && !MY_PLUGINS.equals(focused)) {
                global.add(new String[] {"/", "filter recipes"});
            }
            if (showsWorkspace(actions.get(actionsTable.selected()))) {
                global.add(new String[] {"x", "clear logs"});
                global.add(new String[] {"y", "copy logs"});
            }
            global.add(new String[] {"v", selectingText ? "end selection" : "select text"});
        }
        if (applyRecipe == null && !PROMPT.equals(focused)) {
            global.add(new String[] {"tab", "next pane"});
        }
        global.add(new String[] {typing ? "ctrl-c" : "q", "quit"});
        return List.of(hints, global);
    }

    private void addOpenLinkHint(List<String[]> hints) {
        if (Links.last(shownLogs()) != null) {
            hints.add(new String[] {"o", "open last link"});
        }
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
                    case PLUGIN_FILTER -> " › filter my plugins by label or name ";
                    case NONE -> "";
                };
        String placeholder =
                switch (prompt) {
                    case COMMAND ->
                        "my-plugins [label] | status <plugin> | fetch-metadata <plugins> | dry-run|run <recipe> [plugins] | recipes [filter] | search [text] | doctor | quit";
                    case PLUGIN_FILTER -> "label like api-plugin, or a part of the name";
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

    private Element quitDialog() {
        long running = queue.count(TaskStatus.RUNNING) + queue.count(TaskStatus.CANCELLING);
        long queued = queue.count(TaskStatus.QUEUED);
        List<String> pending = new ArrayList<>();
        if (running > 0) {
            pending.add("%d task%s running".formatted(running, running == 1 ? " is" : "s are"));
        }
        if (queued > 0) {
            pending.add("%d task%s queued".formatted(queued, queued == 1 ? " is" : "s are"));
        }
        String message = pending.isEmpty()
                ? "All tasks are finished."
                : String.join(" and ", pending) + ". Quitting interrupts them, restart them in the next session.";
        return dialog(
                        " Quit? ",
                        clickTarget(
                                CONFIRM_QUIT,
                                text(message)
                                        .fg(Color.WHITE)
                                        .overflow(Overflow.WRAP_WORD)
                                        .id(CONFIRM_QUIT)
                                        .focusable()
                                        .onKeyEvent(this::onConfirmQuitKey)
                                        .length(2)),
                        spacer(1),
                        row(keyHint("y", "quit"), keyHint("n", "keep working"), spacer())
                                .length(1))
                .rounded()
                .borderColor(JENKINS_RED)
                .width(64)
                .length(6);
    }

    /**
     * Quit at once when no task is running or queued, otherwise ask first
     */
    private void requestQuit() {
        boolean busy =
                queue.count(TaskStatus.RUNNING) + queue.count(TaskStatus.CANCELLING) + queue.count(TaskStatus.QUEUED)
                        > 0;
        if (!busy) {
            quit();
            return;
        }
        if (!confirmQuit) {
            confirmQuit = true;
            focusBeforeQuit = focusedId();
            focus(CONFIRM_QUIT);
        }
    }

    /**
     * The quit confirmation is modal: y, Enter or a second Ctrl-C quit, n or Esc keep working, other keys are dropped
     */
    private EventResult onConfirmQuitKey(KeyEvent event) {
        if (event.isChar('y') || event.isChar('Y') || event.isConfirm() || event.isCtrlC()) {
            quit();
        } else if (event.isChar('n') || event.isChar('N') || event.isCancel()) {
            confirmQuit = false;
            focus(focusBeforeQuit == null ? ACTIONS : focusBeforeQuit);
            focusBeforeQuit = null;
        }
        return EventResult.HANDLED;
    }

    private List<String[]> detailsHints() {
        List<String[]> hints = new ArrayList<>();
        if (succeededDryRun(detailsTask) != null) {
            hints.add(new String[] {"r", "run for real"});
        }
        if (detailsTask.status().isDone()) {
            hints.add(new String[] {"R", "restart"});
        }
        if (Links.last(detailsTask.logs().snapshot()) != null) {
            hints.add(new String[] {"o", "open last link"});
        }
        if (plugin(detailsTask) != null) {
            hints.add(new String[] {"p", "copy path"});
        }
        hints.add(new String[] {"y", "copy logs"});
        hints.add(new String[] {"esc", "close"});
        return hints;
    }

    /**
     * What a task does, with the full recipe name and description the tasks table has no room for
     */
    private Element taskDialog() {
        Task task = detailsTask;
        TaskSpec run = recipeRun(task);
        Color color = statusColor(task.status());
        int textWidth = DETAILS_WIDTH - 4;
        List<Element> parts = new ArrayList<>();
        parts.add(clickTarget(
                TASK_DETAILS,
                detailField("Status", statusLabel(task), color)
                        .id(TASK_DETAILS)
                        .focusable()
                        .onKeyEvent(this::onTaskDetailsKey)));
        parts.add(detailField("Time", elapsed(task), Color.WHITE));
        int height = 2;
        if (run == null) {
            parts.add(detailField("Name", task.name(), Color.WHITE));
            height++;
            if (plugin(task) != null) {
                parts.add(sourcesField(task, textWidth));
                height++;
            }
        } else {
            parts.add(detailField(
                    "Mode", run.dryRun() ? "dry-run, nothing is pushed" : "run", run.dryRun() ? SKY : ORANGE));
            parts.add(detailField("Plugin", run.plugin(), Color.WHITE));
            parts.add(sourcesField(task, textWidth));
            height++;
            parts.add(spacer(1));
            parts.add(text("Recipe").fg(Color.GRAY).length(1));
            int nameLines = wrappedLines(run.recipe(), textWidth);
            parts.add(text(run.recipe())
                    .fg(Color.WHITE)
                    .bold()
                    .overflow(Overflow.WRAP_WORD)
                    .length(nameLines));
            height += 4 + nameLines;
            String description = recipeDescription(run.recipe());
            if (!description.isBlank()) {
                int descriptionLines = Math.min(wrappedLines(description, textWidth), 8);
                parts.add(text(description)
                        .fg(Color.GRAY)
                        .overflow(Overflow.WRAP_WORD)
                        .length(descriptionLines));
                height += descriptionLines;
            }
        }
        parts.add(spacer(1));
        // Wrap the key hints so none is cut when they all apply
        List<Element> keys = new ArrayList<>();
        int used = 0;
        for (String[] hint : detailsHints()) {
            int hintWidth = hint[0].length() + hint[1].length() + 5;
            if (used > 0 && used + hintWidth > textWidth) {
                keys.add(spacer());
                parts.add(row(keys.toArray(Element[]::new)).length(1));
                height++;
                keys = new ArrayList<>();
                used = 0;
            }
            keys.add(keyHint(hint[0], hint[1]));
            used += hintWidth;
        }
        keys.add(spacer());
        parts.add(row(keys.toArray(Element[]::new)).length(1));
        return dialog(" Task #%d ".formatted(task.id()), parts.toArray(Element[]::new))
                .rounded()
                .borderColor(color)
                .width(DETAILS_WIDTH)
                .length(height + 4);
    }

    /**
     * Where the sources of the task plugin are, shortened from the left so the end of the path stays visible
     */
    private RichTextElement sourcesField(Task task, int width) {
        Path sources = backend.sources(plugin(task));
        boolean cloned = Files.isDirectory(sources);
        String suffix = cloned ? "" : " (not cloned yet)";
        String path = shortenLeft(sources.toString(), width - 8 - suffix.length());
        return richText(Text.from(Line.from(
                        Span.styled("%-8s".formatted("Sources"), Style.EMPTY.fg(Color.GRAY)),
                        Span.styled(path, Style.EMPTY.fg(cloned ? LIGHT_BLUE : Color.GRAY)),
                        Span.styled(suffix, Style.EMPTY.fg(Color.DARK_GRAY)))))
                .length(1);
    }

    static String shortenLeft(String value, int width) {
        if (value.length() <= width) {
            return value;
        }
        return "…" + value.substring(value.length() - Math.max(width - 1, 0));
    }

    private void copySourcesPath(Task task) {
        String plugin = plugin(task);
        if (plugin == null) {
            notify("This task has no plugin sources", Color.GRAY);
            return;
        }
        String path = backend.sources(plugin).toString();
        try {
            String via = clipboard.copy(path);
            notify("Copied %s to the clipboard (%s)".formatted(path, via), Color.GREEN);
        } catch (IOException e) {
            notify("Cannot copy the path: " + e.getMessage(), Color.RED);
        }
    }

    private static RichTextElement detailField(String label, String value, Color color) {
        return richText(Text.from(Line.from(
                        Span.styled("%-8s".formatted(label), Style.EMPTY.fg(Color.GRAY)),
                        Span.styled(value, Style.EMPTY.fg(color)))))
                .length(1);
    }

    private String recipeDescription(String recipe) {
        return recipes().stream()
                .filter(candidate -> candidate.name().equals(recipe))
                .map(RecipeInfo::description)
                .findFirst()
                .orElse("");
    }

    /**
     * Wraps text on word boundaries for multi-line table cells and dialogs.
     */
    static List<String> wrapTextLines(String text, int width) {
        if (width < 1) {
            return List.of(text == null ? "" : text);
        }
        String stripped = text == null ? "" : text.strip();
        if (stripped.isEmpty()) {
            return List.of("");
        }
        List<String> lines = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        int used = 0;
        for (String word : stripped.split("\\s+")) {
            int length = word.length();
            if (used > 0 && used + 1 + length > width) {
                lines.add(current.toString());
                current.setLength(0);
                used = 0;
            }
            if (used > 0) {
                current.append(' ');
                used++;
            }
            while (length > width) {
                if (!current.isEmpty()) {
                    lines.add(current.toString());
                    current.setLength(0);
                    used = 0;
                }
                lines.add(word.substring(0, width));
                word = word.substring(width);
                length = word.length();
            }
            current.append(word);
            used += length;
        }
        if (!current.isEmpty()) {
            lines.add(current.toString());
        }
        return lines;
    }

    static String wrapText(String text, int width) {
        return String.join("\n", wrapTextLines(text, width));
    }

    /**
     * Lines a text takes once wrapped on words, to size the dialog
     */
    static int wrappedLines(String text, int width) {
        return wrapTextLines(text, width).size();
    }

    private int myPluginsMessageWidth() {
        Size size = terminalSize();
        int width = size == null ? MIN_WIDTH : size.width();
        return myPluginsMessageWidth(width);
    }

    static int myPluginsMessageWidth(int terminalWidth) {
        return Math.max(20, terminalWidth - ACTIONS_WIDTH - 6);
    }

    private void openDetails(Task task) {
        detailsTask = task;
        focusBeforeDetails = focusedId();
        focus(TASK_DETAILS);
    }

    private void closeDetails() {
        detailsTask = null;
        focus(focusBeforeDetails == null ? TASKS : focusBeforeDetails);
        focusBeforeDetails = null;
    }

    /**
     * The details dialog is modal: Esc, Enter or q close it, other keys act on its task or are dropped
     */
    private EventResult onTaskDetailsKey(KeyEvent event) {
        if (event.isCancel() || event.isConfirm() || event.isChar('q')) {
            closeDetails();
        } else if (event.isChar('r')) {
            Task task = detailsTask;
            closeDetails();
            runForReal(task);
        } else if (event.isChar('R')) {
            if (detailsTask.status().isDone()) {
                Task task = detailsTask;
                closeDetails();
                restart(task);
            }
        } else if (event.isChar('o')) {
            openLastLink();
        } else if (event.isChar('y')) {
            copyLogs();
        } else if (event.isChar('p')) {
            copySourcesPath(detailsTask);
        }
        return EventResult.HANDLED;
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
                        " Actions ", borderColor(ACTIONS), null, rows, Constraint.fill(), Constraint.length(4)));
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
                                        .onKeyEvent(tabbing(pluginCompletion::onKey))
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
                        || recipe.description().toLowerCase(Locale.ROOT).contains(query)
                        || recipe.tags().stream()
                                .anyMatch(tag -> tag.toLowerCase(Locale.ROOT).contains(query)))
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
        return clickTarget(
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
    }

    private Element doctorPane() {
        if (doctorChecks == null) {
            refreshDoctor();
        }
        List<DoctorCheck> checks = doctorChecks == null ? List.of() : doctorChecks;
        List<Row> rows = new ArrayList<>();
        if (doctorChecks == null) {
            rows.add(Row.from(
                    Cell.from("Validating the configuration and looking for installed JDKs…")
                            .style(Style.EMPTY.fg(Color.GRAY)),
                    Cell.from("")));
        }
        String section = null;
        for (DoctorCheck check : checks) {
            if (!check.section().equals(section)) {
                section = check.section();
                rows.add(Row.from(
                        Cell.from(section).style(Style.EMPTY.fg(LIGHT_BLUE).bold()), Cell.from("")));
            }
            rows.add(Row.from(
                    Cell.from(doctorSymbol(check.level()) + " " + check.name())
                            .style(Style.EMPTY.fg(doctorColor(check.level()))),
                    Cell.from(check.value()).style(Style.EMPTY.fg(Color.WHITE))));
        }
        return clickTarget(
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

    /**
     * Health score and open pull requests of a plugin: what needs attention, with a link on each row
     */
    private Element statusPane() {
        statusCompletion.refresh();
        PluginStatusInfo info = statusInfo;
        String loading = statusLoading;
        List<Row> rows = new ArrayList<>();
        List<String> links = new ArrayList<>();
        if (info == null) {
            rows.add(Row.from(
                    Cell.from(loading == null ? "Type a plugin name, then enter" : "Looking up " + loading + "…")
                            .style(Style.EMPTY.fg(Color.GRAY)),
                    Cell.from("")));
            links.add(null);
        } else {
            addStatusRows(info, allPullRequests, rows, links);
        }
        statusLinks = links;
        String title = info == null
                ? " Status "
                : " Status · %s%s ".formatted(info.name(), loading == null ? "" : " · refreshing " + loading + "…");
        return column(
                        clickTarget(
                                STATUS_INPUT,
                                textInput(statusInput)
                                        .id(STATUS_INPUT)
                                        .title(" Plugin name or path ")
                                        .placeholder("e.g. login-theme or @./my-plugin")
                                        .rounded()
                                        .borderColor(Color.DARK_GRAY)
                                        .focusedBorderColor(ACCENT)
                                        .onSubmit(this::submitStatusInput)
                                        .onKeyEvent(tabbing(statusCompletion::onKey))
                                        .length(3)),
                        statusCompletion.render(),
                        clickTarget(
                                STATUS,
                                statusTable
                                        .render(
                                                title,
                                                borderColor(STATUS),
                                                null,
                                                rows,
                                                Constraint.length(30),
                                                Constraint.fill())
                                        .fill()))
                .fill();
    }

    private static void addStatusRows(
            PluginStatusInfo info, boolean allPullRequests, List<Row> rows, List<String> links) {
        Style label = Style.EMPTY.fg(Color.GRAY);
        Style section = Style.EMPTY.fg(LIGHT_BLUE).bold();
        List<String> summary = new ArrayList<>();
        if (info.version() != null) {
            summary.add(info.version());
        }
        if (info.installations() != null) {
            summary.add("%,d installs".formatted(info.installations()));
        }
        summary.addAll(info.flags());
        if (info.healthScore() != null) {
            double score = info.healthScore();
            rows.add(Row.from(
                    Cell.from("Health score").style(section),
                    Cell.from("%s/100   %s".formatted(score(score), String.join(" · ", summary)))
                            .style(Style.EMPTY.fg(scoreColor(score)).bold())));
            links.add(info.healthUrl());
            for (PluginStatusInfo.Category category : info.categories()) {
                boolean max = category.value() >= 100;
                rows.add(Row.from(
                        Cell.from((max ? "✓ " : "✗ ") + category.name())
                                .style(Style.EMPTY.fg(max ? Color.GREEN : scoreColor(category.value()))),
                        Cell.from("%5s  %s".formatted(score(category.value()), max ? "" : category.reason()))
                                .style(Style.EMPTY.fg(max ? Color.DARK_GRAY : Color.WHITE))));
                links.add(category.link() == null ? info.healthUrl() : category.link());
            }
        } else if (!summary.isEmpty()) {
            rows.add(Row.from(Cell.from("Plugin").style(section), Cell.from(String.join(" · ", summary))));
            links.add(info.repositoryUrl());
        }
        if (info.repositoryUrl() != null) {
            long fromModernizer = info.pullRequests().stream()
                    .filter(PluginStatusInfo.PullRequest::fromModernizer)
                    .count();
            rows.add(Row.from(
                    Cell.from("Pull requests").style(section),
                    Cell.from("%d open · %d from the modernizer · showing %s"
                                    .formatted(
                                            info.pullRequests().size(),
                                            fromModernizer,
                                            allPullRequests ? "all" : "the modernizer ones"))
                            .style(label)));
            links.add(info.repositoryUrl() + "/pulls");
            for (PluginStatusInfo.PullRequest pr : info.pullRequests()) {
                if (!allPullRequests && !pr.fromModernizer()) {
                    continue;
                }
                Color color = pr.draft() ? Color.GRAY : pr.fromModernizer() ? ORANGE : Color.WHITE;
                rows.add(Row.from(
                        Cell.from("%s #%d · %s".formatted(pr.fromModernizer() ? "★" : " ", pr.number(), pr.age()))
                                .style(Style.EMPTY.fg(color)),
                        Cell.from("%s%s · %s".formatted(pr.draft() ? "[draft] " : "", pr.title(), pr.author()))
                                .style(Style.EMPTY.fg(color))));
                links.add(pr.url());
            }
        }
        for (String error : info.errors()) {
            rows.add(Row.from(
                    Cell.from("! Not available").style(Style.EMPTY.fg(Color.YELLOW)),
                    Cell.from(error).style(Style.EMPTY.fg(Color.YELLOW))));
            links.add(null);
        }
    }

    static String score(double value) {
        return value == Math.rint(value) ? String.valueOf((long) value) : String.format(Locale.ROOT, "%.1f", value);
    }

    private static Color scoreColor(double value) {
        return value >= 80 ? Color.GREEN : value >= 50 ? Color.YELLOW : Color.RED;
    }

    private String selectedStatusLink() {
        List<String> links = statusLinks;
        if (links.isEmpty()) {
            return null;
        }
        return links.get(Math.min(statusTable.selected(), links.size() - 1));
    }

    private StyledElement<?> tasksPane() {
        List<Task> tasks = queue.tasks();
        List<Row> rows = tasks.isEmpty()
                ? List.of(Row.from("", "", "No tasks yet", "").style(Style.EMPTY.fg(Color.DARK_GRAY)))
                : tasks.stream().map(InteractiveApp::taskRow).toList();
        return clickTarget(
                TASKS,
                tasksTable.render(
                        " Tasks · %d ".formatted(tasks.size()),
                        borderColor(TASKS),
                        new String[] {"ID", "", "NAME", "TIME"},
                        rows,
                        Constraint.length(4),
                        Constraint.length(1),
                        Constraint.fill(),
                        Constraint.length(6)));
    }

    /**
     * Tasks and logs take most of the screen, so they are only shown for the actions that queue tasks, or when focused
     */
    private boolean showsWorkspace(Action action) {
        String focused = focusedId();
        return action == Action.RECIPES
                || action == Action.FETCH_METADATA
                || TASKS.equals(focused)
                || LOGS.equals(focused);
    }

    /**
     * One line in place of the tasks and logs panes: the last task, clicked to open the tasks
     */
    private Element tasksStrip() {
        List<Task> tasks = queue.tasks();
        Task last = tasks.getLast();
        String label = " Tasks · %d ".formatted(tasks.size());
        String hint = " :tasks to show ";
        return clickTarget(
                TASKS_STRIP,
                row(
                                text(label).fg(SKY).bold().length(label.length()),
                                text("· #%d %s %s".formatted(last.id(), statusLabel(last), last.name()))
                                        .fg(statusColor(last.status()))
                                        .ellipsis()
                                        .fill(),
                                text(hint).fg(Color.GRAY).length(hint.length()))
                        .length(1));
    }

    /**
     * Tab past the last pane, or shift-tab before the first, goes to the hidden tasks and logs, which shows them
     */
    private KeyEventHandler tabbing(KeyEventHandler handler) {
        return event -> {
            EventResult result = handler.handle(event);
            if (result.isUnhandled() && (event.isFocusNext() || event.isFocusPrevious()) && cycleIntoWorkspace(event)) {
                return EventResult.HANDLED;
            }
            return result;
        };
    }

    private boolean cycleIntoWorkspace(KeyEvent key) {
        if (prompt != Prompt.NONE) {
            return false;
        }
        if (showsWorkspace(actions.get(actionsTable.selected()))) {
            return false;
        }
        List<String> order = runner().focusManager().focusOrder();
        String focused = focusedId();
        if (order.isEmpty() || focused == null) {
            return false;
        }
        if (key.isFocusNext() && focused.equals(order.getLast())) {
            focus(TASKS);
            return true;
        }
        if (key.isFocusPrevious() && focused.equals(order.getFirst())) {
            focus(LOGS);
            return true;
        }
        return false;
    }

    private boolean typing() {
        String focused = focusedId();
        return PLUGIN.equals(focused) || STATUS_INPUT.equals(focused) || PROMPT.equals(focused) || applyRecipe != null;
    }

    private Element logsPane() {
        Task task = selectedTask();
        List<String> lines = shownLogs();
        String query = activeSearch();
        ListElement<?> list = query.isEmpty() ? logsList : searchList;
        logLines.clear();
        if (task != null && !task.hasStarted() && lines.isEmpty()) {
            String waiting = queue.running()
                    .map(running -> "Queued, starts after #%d %s".formatted(running.id(), running.name()))
                    .orElse("Queued");
            list.elements(text(waiting).fg(Color.GRAY));
        } else {
            for (String line : lines) {
                logLines.add(Map.entry(line, logLine(line, query)));
            }
            list.elements(logLines.stream().map(Map.Entry::getValue).toArray(StyledElement[]::new));
        }
        String title = task == null ? " Logs " : " Logs · #%d %s ".formatted(task.id(), task.name());
        if (!query.isEmpty()) {
            title += "· search \"%s\" %s ".formatted(query, searchPosition(task, lines, query));
        }
        String clearButton = " ✕ clear logs (x) ";
        String copyButton = " ⧉ copy logs (y) ";
        Element toolbar = row(
                        spacer(),
                        clickTarget(
                                CLEAR_LOGS,
                                text(clearButton)
                                        .fg(Color.WHITE)
                                        .bg(KEY_BLUE)
                                        .bold()
                                        .length(clearButton.length())),
                        text(" ").length(1),
                        clickTarget(
                                COPY_LOGS,
                                text(copyButton)
                                        .fg(Color.WHITE)
                                        .bg(KEY_BLUE)
                                        .bold()
                                        .length(copyButton.length())))
                .length(1);
        return clickTarget(
                LOGS,
                panel(title, toolbar, list.fill())
                        .rounded()
                        .borderColor(borderColor(LOGS))
                        .fill());
    }

    /**
     * The text searched in the logs, or the one being typed in a {@code :search} command
     */
    private String activeSearch() {
        if (prompt == Prompt.COMMAND) {
            String[] parts = promptInput.text().stripLeading().split("\\s+", 2);
            if (parts.length == 2 && !parts[1].isBlank() && isSearchCommand(parts[0])) {
                return parts[1];
            }
        }
        return logSearch;
    }

    private static boolean isSearchCommand(String word) {
        return CommandCompleter.find(word)
                .filter(command -> command.name().equals("search"))
                .isPresent();
    }

    /**
     * Search a text in the logs and put the cursor on the first match, or clear the search without text
     */
    private void searchLogs(String text) {
        logSearch = text.isBlank() ? "" : text;
        searchJump = true;
        focus(LOGS);
        if (!logSearch.isEmpty()
                && LogSearch.matchingLines(shownLogs(), logSearch).isEmpty()) {
            notify("No match for " + logSearch, Color.GRAY);
        }
    }

    /**
     * Put the cursor on the first match when the search or the task changes
     * @return where the cursor is among the matches
     */
    private String searchPosition(Task task, List<String> lines, String query) {
        List<Integer> matches = LogSearch.matchingLines(lines, query);
        if (task != searchTask) {
            searchTask = task;
            searchJump = true;
        }
        boolean typing = prompt == Prompt.COMMAND && !query.equals(logSearch);
        if ((searchJump || typing) && !matches.isEmpty()) {
            searchList.selected(matches.getFirst());
            searchJump = false;
        }
        if (matches.isEmpty()) {
            return "no match";
        }
        int index = matches.indexOf(searchList.selected());
        return index < 0 ? "%d matches".formatted(matches.size()) : "%d/%d".formatted(index + 1, matches.size());
    }

    /**
     * Move the cursor to the next or previous line matching the search, wrapping at the end of the logs
     */
    private void jumpToMatch(boolean forward) {
        List<Integer> matches = LogSearch.matchingLines(shownLogs(), logSearch);
        int current = searchList.selected();
        int line = forward ? LogSearch.next(matches, current) : LogSearch.previous(matches, current);
        if (line < 0) {
            notify("No match for " + logSearch, Color.GRAY);
            return;
        }
        if (forward ? line <= current : line >= current) {
            notify(forward ? "Search wrapped to the top" : "Search wrapped to the bottom", Color.GRAY);
        }
        searchList.selected(line);
    }

    /**
     * The lines shown in the logs pane: the selected task, or the global logs without tasks
     */
    private List<String> shownLogs() {
        Task task = selectedTask();
        return task == null ? queue.globalLogs().snapshot() : task.logs().snapshot();
    }

    private void copyLogs() {
        List<String> lines = shownLogs();
        if (lines.isEmpty()) {
            notify("No logs to copy", Color.GRAY);
            return;
        }
        try {
            String via = clipboard.copy(String.join(System.lineSeparator(), lines) + System.lineSeparator());
            notify("Copied %d log lines to the clipboard (%s)".formatted(lines.size(), via), Color.GREEN);
        } catch (IOException e) {
            notify("Cannot copy the logs: " + e.getMessage(), Color.RED);
        }
    }

    /**
     * Empty the logs shown: the selected task, or the global logs. New lines are shown as they come.
     */
    private void clearLogs() {
        List<String> lines = shownLogs();
        if (lines.isEmpty()) {
            notify("No logs to clear", Color.GRAY);
            return;
        }
        Task task = selectedTask();
        (task == null ? queue.globalLogs() : task.logs()).clear();
        notify("Cleared %d log lines".formatted(lines.size()), Color.GREEN);
    }

    private Element statusLine(Action action) {
        String focused = focusedId();
        String path = " " + action.label();
        if (focused != null) {
            String pane = focusedPaneLabel(focused);
            if (pane == null) {
                pane = switch (focused) {
                    case PROMPT -> prompt.name().toLowerCase(Locale.ROOT).replace('_', '-');
                    case APPLY_PLUGINS, APPLY_DRY_RUN -> "Apply " + applyRecipe.name();
                    default -> null;
                };
            }
            if (pane != null) {
                path += " › " + pane;
            }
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

    /**
     * Two lines of keys: those of the focused pane, then the global ones on a navy band that sets them apart
     */
    private Element keyBar() {
        List<Element> lines = new ArrayList<>();
        for (List<String[]> group : hints()) {
            boolean band = !lines.isEmpty();
            List<Element> parts = new ArrayList<>();
            if (band) {
                parts.add(text(" ").bg(NAVY).length(1));
            }
            for (String[] hint : group) {
                parts.add(keyHint(hint[0], hint[1], band));
            }
            parts.add(band ? text("").bg(NAVY).fill() : spacer());
            lines.add(row(parts.toArray(Element[]::new)).length(1));
        }
        return column(lines.toArray(Element[]::new)).length(lines.size());
    }

    private static Row taskRow(Task task) {
        return Row.from("#" + task.id(), statusIcon(task), task.name(), elapsed(task))
                .style(Style.EMPTY.fg(statusColor(task.status())));
    }

    private static String elapsed(Task task) {
        Duration time = task.elapsed();
        return !task.hasStarted()
                ? "-"
                : time.toMinutes() > 0
                        ? "%dm%02ds".formatted(time.toMinutes(), time.toSecondsPart())
                        : "%ds".formatted(time.toSeconds());
    }

    private static String statusLabel(Task task) {
        return statusIcon(task) + " "
                + switch (task.status()) {
                    case QUEUED -> "queued";
                    case RUNNING -> "running";
                    case CANCELLING -> "stopping";
                    case SUCCEEDED -> "done";
                    case FAILED -> "failed";
                    case CANCELLED -> task.hasStarted() ? "stopped" : "skipped";
                    case INTERRUPTED -> "interrupted";
                };
    }

    private static String statusIcon(Task task) {
        return switch (task.status()) {
            case QUEUED -> "…";
            case RUNNING, CANCELLING -> "⟳";
            case SUCCEEDED -> "✓";
            case FAILED -> "✗";
            case CANCELLED -> task.hasStarted() ? "■" : "-";
            case INTERRUPTED -> "↯";
        };
    }

    private static Color statusColor(TaskStatus status) {
        return switch (status) {
            case QUEUED -> SKY;
            case RUNNING, CANCELLING -> Color.YELLOW;
            case SUCCEEDED -> Color.GREEN;
            case FAILED -> Color.RED;
            case CANCELLED -> Color.DARK_GRAY;
            case INTERRUPTED -> ORANGE;
        };
    }

    /**
     * A log line colored by level, with its links underlined and the matches of the search highlighted
     */
    private static StyledElement<?> logLine(String line, String query) {
        Style base = Style.EMPTY;
        if (line.startsWith("ERROR") || line.startsWith("SEVERE") || line.startsWith("[ERROR]")) {
            base = base.fg(Color.RED);
        } else if (line.startsWith("WARN") || line.startsWith("[WARNING]")) {
            base = base.fg(Color.YELLOW);
        }
        List<Links.Link> links = Links.find(line);
        List<LogSearch.Range> matches = LogSearch.find(line, query);
        if (links.isEmpty() && matches.isEmpty()) {
            return text(line).style(base);
        }
        Style[] styles = new Style[line.length()];
        Arrays.fill(styles, base);
        for (Links.Link link : links) {
            Arrays.fill(styles, link.start(), link.end(), LINK_STYLE);
        }
        for (LogSearch.Range match : matches) {
            Arrays.fill(styles, match.start(), match.end(), MATCH_STYLE);
        }
        List<Span> spans = new ArrayList<>();
        int start = 0;
        for (int i = 1; i <= line.length(); i++) {
            if (i == line.length() || !styles[i].equals(styles[start])) {
                spans.add(Span.styled(line.substring(start, i), styles[start]));
                start = i;
            }
        }
        return richText(Text.from(Line.from(spans)));
    }

    /**
     * Open the link under a click in the logs
     */
    private void openLinkAt(int x, int y) {
        for (Map.Entry<String, StyledElement<?>> line : logLines) {
            Rect area = line.getValue().renderedArea();
            if (area != null && area.contains(x, y)) {
                int column = x - area.left();
                Links.find(line.getKey()).stream()
                        .filter(link -> link.contains(column))
                        .findFirst()
                        .ifPresent(link -> openLink(link.url()));
                return;
            }
        }
    }

    private void openLink(String url) {
        try {
            notify("Opening %s with %s".formatted(url, browser.open(url)), SKY);
        } catch (IOException e) {
            notify("Cannot open the link: " + e.getMessage(), Color.RED);
        }
    }

    /**
     * Open the last link of the logs shown, like the pull request a run opened
     */
    private void openLastLink() {
        String url = Links.last(shownLogs());
        if (url == null) {
            notify("No link in these logs", Color.GRAY);
        } else {
            openLink(url);
        }
    }

    // Events

    private EventResult onGlobalEvent(Event event) {
        if (event instanceof PasteEvent paste) {
            return onPaste(paste);
        }
        if (confirmQuit) {
            // Keys go to the dialog, which has the focus. Drop the rest, clicks included.
            return EventResult.HANDLED;
        }
        if (showHelp) {
            if (event instanceof KeyEvent key) {
                if (key.isCtrlC()) {
                    requestQuit();
                }
                showHelp = false;
            }
            return EventResult.HANDLED;
        }
        if (detailsTask != null) {
            if (event instanceof KeyEvent key && key.isCtrlC()) {
                requestQuit();
            }
            // Keys go to the dialog, which has the focus. Drop the rest, clicks included.
            return EventResult.HANDLED;
        }
        // q is a letter in the apply dialog, only Ctrl-C quits from there
        if (event instanceof KeyEvent key && (key.isCtrlC() || (key.isQuit() && applyRecipe == null))) {
            requestQuit();
            return EventResult.HANDLED;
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
            } else if (MY_PLUGINS.equals(focusedId()) && !pluginFilter.isEmpty()) {
                pluginFilter = "";
            } else if (LOGS.equals(focusedId()) && !logSearch.isEmpty()) {
                logSearch = "";
            } else if (!backStack.isEmpty() && BACK_PANES.contains(String.valueOf(focusedId()))) {
                goBack();
            } else {
                focus(ACTIONS);
            }
            return EventResult.HANDLED;
        }
        if (key.isChar('?') && !typing()) {
            showHelp = true;
            return EventResult.HANDLED;
        }
        if (key.isChar('v')) {
            toggleTextSelection();
            return EventResult.HANDLED;
        }
        boolean logsShown = showsWorkspace(actions.get(actionsTable.selected()));
        if (key.isChar('y') && logsShown) {
            copyLogs();
            return EventResult.HANDLED;
        }
        if (key.isChar('x') && logsShown) {
            clearLogs();
            return EventResult.HANDLED;
        }
        if (key.isChar('o') && (LOGS.equals(focusedId()) || TASKS.equals(focusedId()))) {
            openLastLink();
            return EventResult.HANDLED;
        }
        if (key.isChar(':')) {
            openPrompt(Prompt.COMMAND, "");
            return EventResult.HANDLED;
        }
        if (LOGS.equals(focusedId()) && !logSearch.isEmpty() && (key.isChar('n') || key.isChar('N'))) {
            jumpToMatch(key.isChar('n'));
            return EventResult.HANDLED;
        }
        if (key.isChar('/') && LOGS.equals(focusedId())) {
            // Same as typing :search, the logs are searched while typing
            openPrompt(Prompt.COMMAND, "search " + logSearch);
            return EventResult.HANDLED;
        }
        if (key.isChar('/') && MY_PLUGINS.equals(focusedId())) {
            openPrompt(Prompt.PLUGIN_FILTER, pluginFilter);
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
                    case STATUS_INPUT -> statusInput;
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
        if (event.isConfirm()) {
            openDetails(task);
            return EventResult.HANDLED;
        }
        if (event.isChar('r')) {
            runForReal(task);
            return EventResult.HANDLED;
        }
        if (event.isChar('R')) {
            restart(task);
            return EventResult.HANDLED;
        }
        if (event.isChar('i')) {
            String plugin = plugin(task);
            if (plugin == null) {
                notify("#%d has no plugin".formatted(task.id()), Color.GRAY);
            } else {
                showStatus(plugin);
            }
            return EventResult.HANDLED;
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

    /**
     * Open an action from the actions pane or a command: a new path, so Esc no longer goes back
     */
    private void openAction(Action action) {
        backStack.clear();
        showAction(action);
    }

    /**
     * Open an action from another pane, Esc then goes back to that pane
     */
    private void navigate(Action action) {
        Action current = actions.get(actionsTable.selected());
        String focused = focusedId();
        if (focused != null && current != action) {
            backStack.push(new Back(current, focused));
        }
        showAction(action);
    }

    private void goBack() {
        Back back = backStack.pop();
        actionsTable.select(actions.indexOf(back.action()));
        focus(back.focus());
    }

    private void showAction(Action action) {
        actionsTable.select(actions.indexOf(action));
        focus(
                switch (action) {
                    case MY_PLUGINS -> MY_PLUGINS;
                    case STATUS -> statusInfo == null && statusLoading == null ? STATUS_INPUT : STATUS;
                    case FETCH_METADATA -> PLUGIN;
                    case RECIPES -> RECIPES;
                    case DOCTOR -> DOCTOR;
                });
        if (action == Action.DOCTOR) {
            refreshDoctor();
        }
        if (action == Action.MY_PLUGINS && myPlugins == null) {
            loadMyPlugins();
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
        Thread.ofPlatform().daemon().name("doctor").start(TaskQueue.silent(() -> {
            List<DoctorCheck> checks;
            try {
                checks = List.copyOf(backend.doctor());
            } catch (RuntimeException e) {
                checks = List.of(DoctorCheck.error("Doctor", "Checks failed", String.valueOf(e.getMessage())));
            }
            doctorCheckedAt = Instant.now();
            doctorChecks = checks;
            doctorRunning = false;
        }));
    }

    private EventResult onStatusKey(KeyEvent event) {
        PluginStatusInfo info = statusInfo;
        if (event.isConfirm() || event.isChar('o')) {
            String link = selectedStatusLink();
            if (link == null) {
                notify("No link on this row", Color.GRAY);
            } else {
                openLink(link);
            }
            return EventResult.HANDLED;
        }
        if (event.isChar('i')) {
            focus(STATUS_INPUT);
            return EventResult.HANDLED;
        }
        if (info == null || statusPlugin == null) {
            return EventResult.UNHANDLED;
        }
        if (event.isChar('r')) {
            loadStatus(statusPlugin);
            return EventResult.HANDLED;
        }
        if (event.isChar('p')) {
            allPullRequests = !allPullRequests;
            statusTable.selectForRender(0);
            return EventResult.HANDLED;
        }
        if (event.isChar('a')) {
            pickRecipeFor(List.of(statusPlugin));
            return EventResult.HANDLED;
        }
        if (event.isChar('f')) {
            submitFetchMetadata(statusPlugin);
            return EventResult.HANDLED;
        }
        return EventResult.UNHANDLED;
    }

    private void submitStatusInput() {
        if (!statusCompletion.acceptOnEnter()) {
            submitStatus(statusInput.text());
        }
    }

    /**
     * Look up the status of the first plugin typed
     */
    private void submitStatus(String value) {
        List<String> plugins = resolvePlugins(value);
        if (plugins == null) {
            return;
        }
        if (plugins.isEmpty()) {
            notify("A plugin name or path is required", Color.RED);
            return;
        }
        if (plugins.size() > 1) {
            notify(
                    "Showing the status of %s, the first of %d plugins".formatted(plugins.getFirst(), plugins.size()),
                    Color.YELLOW);
        }
        statusInput.clear();
        showStatus(plugins.getFirst());
    }

    /**
     * Open the status action on a plugin and look it up
     */
    private void showStatus(String plugin) {
        loadStatus(plugin);
        if (actions.get(actionsTable.selected()) == Action.STATUS) {
            focus(STATUS);
        } else {
            navigate(Action.STATUS);
            focus(STATUS);
        }
    }

    /**
     * Go to the recipes, the apply dialog then opens with these plugins. Esc goes back.
     */
    private void pickRecipeFor(List<String> plugins) {
        lastPlugins = String.join(" ", plugins);
        filter = "";
        navigate(Action.RECIPES);
        notify(
                plugins.size() == 1
                        ? "Pick a recipe to apply to " + displayName(plugins.getFirst())
                        : "Pick a recipe to apply to %d plugins".formatted(plugins.size()),
                SKY);
    }

    private void loadMyPlugins() {
        if (myPluginsLoading) {
            return;
        }
        myPluginsLoading = true;
        Thread.ofPlatform().daemon().name("my-plugins").start(TaskQueue.silent(() -> {
            try {
                myPlugins = List.copyOf(backend.maintainedPlugins());
                myPluginsError = null;
            } catch (RuntimeException e) {
                myPluginsError = String.valueOf(e.getMessage());
            } finally {
                myPluginsLoading = false;
            }
        }));
    }

    /**
     * Plugins of the maintainer, worst health score first, to pick the ones to work on
     */
    private Element myPluginsPane() {
        if (myPlugins == null && !myPluginsLoading && myPluginsError == null) {
            loadMyPlugins();
        }
        String query = prompt == Prompt.PLUGIN_FILTER ? promptInput.text() : pluginFilter;
        List<PluginStatusInfo> all = myPlugins == null ? List.of() : sortedByScore(myPlugins);
        List<PluginStatusInfo> plugins = all.stream()
                .filter(plugin -> matchesPluginFilter(plugin, query))
                .toList();
        shownMyPlugins = plugins;
        // Keep the marks of the plugins hidden by the filter, drop those of plugins no longer listed
        markedPlugins.retainAll(all.stream().map(PluginStatusInfo::name).collect(Collectors.toSet()));
        List<Row> rows = new ArrayList<>();
        if (plugins.isEmpty()) {
            String message = myPluginsLoading
                    ? "Loading your plugins and their health scores…"
                    : myPluginsError != null
                            ? wrapText(myPluginsError, myPluginsMessageWidth())
                            : all.isEmpty() ? "No plugin found" : "No plugin matches " + query.strip();
            rows.add(Row.from(
                    Cell.from(message).style(Style.EMPTY.fg(myPluginsError != null ? Color.YELLOW : Color.GRAY)),
                    Cell.from(""),
                    Cell.from(""),
                    Cell.from(""),
                    Cell.from(""),
                    Cell.from("")));
        }
        for (PluginStatusInfo plugin : plugins) {
            boolean marked = markedPlugins.contains(plugin.name());
            Double score = plugin.healthScore();
            rows.add(Row.from(
                    Cell.from((marked ? "● " : "  ") + plugin.name())
                            .style(Style.EMPTY.fg(marked ? ORANGE : Color.WHITE)),
                    Cell.from(score == null ? "?" : score(score))
                            .style(Style.EMPTY.fg(score == null ? Color.GRAY : scoreColor(score))),
                    Cell.from(plugin.installations() == null ? "?" : "%,d".formatted(plugin.installations()))
                            .style(Style.EMPTY.fg(Color.GRAY)),
                    Cell.from(String.join(" · ", plugin.flags())).style(Style.EMPTY.fg(Color.YELLOW)),
                    Cell.from(String.join(", ", plugin.labels())).style(Style.EMPTY.fg(SKY)),
                    Cell.from(toImprove(plugin)).style(Style.EMPTY.fg(Color.GRAY))));
        }
        String title = " My plugins · %s%s%s "
                .formatted(
                        query.isBlank()
                                ? String.valueOf(plugins.size())
                                : "%d/%d · filter: %s".formatted(plugins.size(), all.size(), query.strip()),
                        markedPlugins.isEmpty() ? "" : " · %d marked".formatted(markedPlugins.size()),
                        myPluginsLoading ? (myPlugins != null ? " · reloading…" : " · loading…") : "");
        if (plugins.isEmpty()) {
            // A message, not plugins: one full width column without headers
            return clickTarget(
                    MY_PLUGINS,
                    myPluginsTable
                            .render(
                                    title,
                                    borderColor(MY_PLUGINS),
                                    null,
                                    List.of(Row.from(rows.getFirst().cells().getFirst())),
                                    Constraint.fill())
                            .fill());
        }
        int nameWidth = Math.min(
                40,
                2
                        + plugins.stream()
                                .mapToInt(plugin -> plugin.name().length())
                                .max()
                                .orElse(10));
        return clickTarget(
                MY_PLUGINS,
                myPluginsTable
                        .render(
                                title,
                                borderColor(MY_PLUGINS),
                                new String[] {"  PLUGIN", "SCORE", "INSTALLS", "", "LABELS", "TO IMPROVE"},
                                rows,
                                Constraint.length(nameWidth),
                                Constraint.length(5),
                                Constraint.length(9),
                                Constraint.length(10),
                                Constraint.length(22),
                                Constraint.fill())
                        .fill());
    }

    /**
     * Every word of the filter matches the start of a label, like api for api-plugin, or a part of the name
     */
    static boolean matchesPluginFilter(PluginStatusInfo plugin, String query) {
        for (String word : query.strip().toLowerCase(Locale.ROOT).split("\\s+")) {
            if (word.isEmpty()) {
                continue;
            }
            boolean label = plugin.labels().stream()
                    .anyMatch(candidate -> candidate.toLowerCase(Locale.ROOT).startsWith(word));
            if (!label && !plugin.name().toLowerCase(Locale.ROOT).contains(word)) {
                return false;
            }
        }
        return true;
    }

    static List<PluginStatusInfo> sortedByScore(List<PluginStatusInfo> plugins) {
        return plugins.stream()
                .sorted(Comparator.comparingDouble(
                                (PluginStatusInfo plugin) -> plugin.healthScore() == null ? -1 : plugin.healthScore())
                        .thenComparing(PluginStatusInfo::name))
                .toList();
    }

    /**
     * @return the categories missing points, or why the plugin has no score
     */
    static String toImprove(PluginStatusInfo plugin) {
        if (!plugin.errors().isEmpty()) {
            return "! " + String.join("; ", plugin.errors());
        }
        return plugin.categories().stream()
                .filter(category -> category.value() < 100)
                .map(PluginStatusInfo.Category::name)
                .collect(Collectors.joining(", "));
    }

    private PluginStatusInfo selectedMyPlugin() {
        List<PluginStatusInfo> plugins = shownMyPlugins;
        return plugins.isEmpty() ? null : plugins.get(Math.min(myPluginsTable.selected(), plugins.size() - 1));
    }

    /**
     * @return the marked plugins, or the selected one when none is marked
     */
    private List<String> targetPlugins() {
        if (!markedPlugins.isEmpty()) {
            return List.copyOf(markedPlugins);
        }
        PluginStatusInfo selected = selectedMyPlugin();
        return selected == null ? List.of() : List.of(selected.name());
    }

    private EventResult onMyPluginsKey(KeyEvent event) {
        if (event.isChar('r')) {
            loadMyPlugins();
            return EventResult.HANDLED;
        }
        PluginStatusInfo selected = selectedMyPlugin();
        if (selected == null) {
            return EventResult.UNHANDLED;
        }
        if (event.isConfirm()) {
            showStatus(selected.name());
            return EventResult.HANDLED;
        }
        if (event.isChar(' ')) {
            if (!markedPlugins.remove(selected.name())) {
                markedPlugins.add(selected.name());
            }
            myPluginsTable.select(myPluginsTable.selected() + 1);
            return EventResult.HANDLED;
        }
        if (event.isChar('u')) {
            markedPlugins.clear();
            return EventResult.HANDLED;
        }
        if (event.isChar('a')) {
            pickRecipeFor(targetPlugins());
            return EventResult.HANDLED;
        }
        if (event.isChar('f')) {
            submitFetchMetadata(String.join(" ", targetPlugins()));
            return EventResult.HANDLED;
        }
        return EventResult.UNHANDLED;
    }

    /**
     * Collect the status in the background: it calls the update center, the health score and GitHub
     */
    private void loadStatus(String plugin) {
        int generation = ++statusGeneration;
        statusPlugin = plugin;
        statusLoading = displayName(plugin);
        if (statusInfo != null && !statusInfo.name().equals(displayName(plugin))) {
            statusInfo = null;
        }
        statusTable.selectForRender(0);
        Thread.ofPlatform().daemon().name("status").start(TaskQueue.silent(() -> {
            PluginStatusInfo info;
            try {
                info = backend.status(plugin);
            } catch (RuntimeException e) {
                info = new PluginStatusInfo(
                        displayName(plugin),
                        null,
                        null,
                        null,
                        null,
                        null,
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(String.valueOf(e.getMessage())),
                        List.of());
            }
            if (generation == statusGeneration) {
                statusInfo = info;
                statusLoading = null;
            }
        }));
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

    /**
     * @return the recipe run of a dry-run task that succeeded, null otherwise
     */
    private TaskSpec succeededDryRun(Task task) {
        TaskSpec run = recipeRun(task);
        return run != null && run.dryRun() && task.status() == TaskStatus.SUCCEEDED ? run : null;
    }

    /**
     * Open the apply dialog to run the recipe of a successful dry-run without dry-run. The plugins are those of the
     * successful dry-runs of the same batch, so a dry-run on a list of plugins becomes a run on the plugins that passed.
     */
    private void runForReal(Task task) {
        TaskSpec dryRun = succeededDryRun(task);
        if (dryRun == null) {
            notify("Only a successful dry-run can be run for real", Color.GRAY);
            return;
        }
        RecipeInfo recipe = recipes().stream()
                .filter(candidate -> candidate.name().equals(dryRun.recipe()))
                .findFirst()
                .orElse(new RecipeInfo(dryRun.recipe(), ""));
        String plugins = queue.tasks().stream()
                .filter(other -> {
                    TaskSpec run = succeededDryRun(other);
                    return run != null && run.batch() == dryRun.batch();
                })
                .map(other -> other.spec().plugin())
                .distinct()
                .collect(Collectors.joining(" "));
        openApply(recipe, plugins, false);
    }

    /**
     * Queue a finished task again with the same settings. A recipe run keeps its batch, so a dry-run that passes on
     * restart joins the plugins of its batch when run for real.
     */
    private void restart(Task task) {
        queue.restart(task)
                .ifPresentOrElse(
                        again -> {
                            selectBatch(again);
                            focus(TASKS);
                            notify("Queued #%d %s".formatted(again.id(), again.name()), SKY);
                        },
                        () -> notify(
                                "#%d is not finished, only finished tasks can be restarted".formatted(task.id()),
                                Color.GRAY));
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
            case PLUGIN_FILTER -> {
                pluginFilter = value;
                myPluginsTable.select(0);
                focus(MY_PLUGINS);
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
            case "q", "quit", "exit" -> requestQuit();
            case "t", "tasks" -> focus(TASKS);
            case "l", "logs" -> focus(LOGS);
            case "s", "search" -> searchLogs(argument);
            case "a", "actions" -> focus(ACTIONS);
            case "clear" -> {
                if (argument.equals("logs")) {
                    clearLogs();
                } else {
                    notify("Cleared %d finished tasks".formatted(queue.clearFinished()), Color.GREEN);
                }
            }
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
                                    if (action == Action.MY_PLUGINS) {
                                        pluginFilter = argument;
                                        myPluginsTable.select(0);
                                    } else if (action == Action.STATUS && !argument.isEmpty()) {
                                        submitStatus(argument);
                                    } else if (action == Action.FETCH_METADATA && !argument.isEmpty()) {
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
            TaskSpec spec = TaskSpec.fetchMetadata(plugin);
            last = queue.submit(Action.FETCH_METADATA.label() + " " + displayName(plugin), spec, backend.work(spec));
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
        int batch = ++batches;
        Task first = null;
        for (String plugin : plugins) {
            TaskSpec spec = TaskSpec.recipe(recipe, plugin, dryRun, batch);
            Task task = queue.submit("%s %s %s".formatted(mode, recipe, displayName(plugin)), spec, backend.work(spec));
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
        tasksTable.selectForRender(queue.tasks().indexOf(first));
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

    /**
     * @return plugin name or local path processed by a task, null if it processes none
     */
    private static String plugin(Task task) {
        return task == null || task.spec() == null ? null : task.spec().plugin();
    }

    /**
     * @return what a task that applies a recipe does, null for other tasks
     */
    private static TaskSpec recipeRun(Task task) {
        return task == null || task.spec() == null || !task.spec().isRecipe() ? null : task.spec();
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
                if (target.getKey().equals(COPY_LOGS)) {
                    copyLogs();
                    break;
                }
                if (target.getKey().equals(CLEAR_LOGS)) {
                    clearLogs();
                    break;
                }
                if (target.getKey().equals(TASKS_STRIP)) {
                    focus(TASKS);
                    break;
                }
                focus(target.getKey());
                if (target.getKey().equals(LOGS)) {
                    openLinkAt(event.x(), event.y());
                }
                for (TableView table :
                        List.of(actionsTable, recipesTable, tasksTable, doctorTable, statusTable, myPluginsTable)) {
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
        return id.equals(focusedId()) ? FOCUS_BORDER : Color.DARK_GRAY;
    }

    static String focusedPaneLabel(String focusedId) {
        if (focusedId == null) {
            return null;
        }
        return switch (focusedId) {
            case ACTIONS -> "Actions";
            case MY_PLUGINS -> "My plugins";
            case RECIPES -> "Recipes";
            case DOCTOR -> "Doctor";
            case PLUGIN -> "Fetch metadata";
            case STATUS, STATUS_INPUT -> "Plugin status";
            case TASKS -> "Tasks";
            case LOGS -> "Logs";
            case TASK_DETAILS -> "Task details";
            default -> null;
        };
    }

    /**
     * @return the folder name for a local plugin, the plugin name otherwise
     */
    static String displayName(String plugin) {
        String trimmed = plugin.replaceAll("[/\\\\]+$", "");
        return trimmed.substring(Math.max(trimmed.lastIndexOf('/'), trimmed.lastIndexOf('\\')) + 1);
    }

    private static String escape(String value) {
        return value == null ? "?" : value.replace("[", "[[").replace("]", "]]");
    }
}
