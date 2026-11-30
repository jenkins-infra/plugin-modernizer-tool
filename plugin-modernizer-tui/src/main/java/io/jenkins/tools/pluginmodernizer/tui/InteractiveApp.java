package io.jenkins.tools.pluginmodernizer.tui;

import static dev.tamboui.toolkit.Toolkit.column;
import static dev.tamboui.toolkit.Toolkit.list;
import static dev.tamboui.toolkit.Toolkit.panel;
import static dev.tamboui.toolkit.Toolkit.row;
import static dev.tamboui.toolkit.Toolkit.text;
import static dev.tamboui.toolkit.Toolkit.textInput;

import dev.tamboui.toolkit.app.ToolkitApp;
import dev.tamboui.toolkit.element.Element;
import dev.tamboui.widgets.input.TextInputState;
import java.util.Arrays;
import java.util.Optional;

/**
 * Terminal UI collecting the action to run and its target plugin.
 * The action itself runs once the UI is closed, so its output stays on the regular console.
 */
public class InteractiveApp extends ToolkitApp {

    private final TextInputState pluginInput = new TextInputState();
    private final Action action = Action.FETCH_METADATA;
    private Selection selection;
    private String error;

    /**
     * Run the UI until the user submits or quits
     * @return the selection, empty if the user quit
     * @throws Exception if the terminal cannot be driven
     */
    public Optional<Selection> prompt() throws Exception {
        run();
        return Optional.ofNullable(selection);
    }

    @Override
    protected Element render() {
        return column(
                text("Jenkins Plugin Modernizer").bold().cyan().length(1),
                row(
                                list(Arrays.stream(Action.values())
                                                .map(Action::label)
                                                .toList())
                                        .title("Actions")
                                        .rounded()
                                        .selected(action.ordinal())
                                        .displayOnly()
                                        .length(24),
                                panel(
                                                action.label(),
                                                text(action.description()).dim(),
                                                textInput(pluginInput)
                                                        .id("plugin")
                                                        .title("Plugin name or path")
                                                        .placeholder("e.g. login-theme or ./my-plugin")
                                                        .rounded()
                                                        .onSubmit(this::submit),
                                                text(error == null ? "" : error).red())
                                        .rounded()
                                        .fill())
                        .fill(),
                text("[Enter] run  [Ctrl+C] quit").dim().length(1));
    }

    private void submit() {
        String plugin = pluginInput.text().strip();
        if (plugin.isEmpty()) {
            error = "A plugin name or path is required";
            return;
        }
        selection = new Selection(action, plugin);
        quit();
    }
}
