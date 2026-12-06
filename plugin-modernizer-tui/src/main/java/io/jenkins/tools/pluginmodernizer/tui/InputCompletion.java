package io.jenkins.tools.pluginmodernizer.tui;

import static dev.tamboui.toolkit.Toolkit.column;
import static dev.tamboui.toolkit.Toolkit.panel;
import static dev.tamboui.toolkit.Toolkit.text;

import dev.tamboui.style.Color;
import dev.tamboui.toolkit.element.Element;
import dev.tamboui.toolkit.elements.TextElement;
import dev.tamboui.toolkit.event.EventResult;
import dev.tamboui.tui.event.KeyEvent;
import dev.tamboui.widgets.input.TextInputState;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Completion for a text input: a list of choices for the word under the cursor, shown under the input.
 * <p>
 * ↑↓ select a choice, Tab completes the shared prefix or the selected choice, Enter takes the selected choice and Esc
 * hides the list until the word changes. A choice that {@link Choice#continues() continues}, like a directory, keeps
 * the list open on what follows.
 */
final class InputCompletion {

    private static final int VISIBLE_ROWS = 6;

    /**
     * Provides the choices for an input
     */
    interface Source {

        /**
         * @return the part of the text completed at this cursor position, if any
         */
        Optional<Span> spanAt(String text, int cursor);

        /**
         * @return the choices for this part of the text
         */
        List<Choice> choices(Span span);

        /**
         * @return the title of the list
         */
        String title(Span span);
    }

    /**
     * The part of a text replaced by a choice
     * @param start index of the first character
     * @param end index after the last character
     * @param text the current content
     */
    record Span(int start, int end, String text) {}

    /**
     * @param value the text replacing the span
     * @param label what the list shows
     * @param continues true if more can be completed after this choice, like a directory
     */
    record Choice(String value, String label, boolean continues) {}

    private final TextInputState input;
    private final Source source;
    private Span span;
    private List<Choice> choices = List.of();
    private int selected;
    private String dismissed;

    InputCompletion(TextInputState input, Source source) {
        this.input = input;
        this.source = source;
    }

    /**
     * Update the choices for the text under the cursor. Called on each render.
     */
    void refresh() {
        Optional<Span> current = source.spanAt(input.text(), input.cursorPosition());
        String previous = span == null ? null : span.text();
        span = current.orElse(null);
        if (span == null) {
            choices = List.of();
            dismissed = null;
            return;
        }
        if (!span.text().equals(previous)) {
            choices = source.choices(span);
            selected = 0;
        }
    }

    /**
     * @return true while the list is shown: hidden with Esc, or once the text is a final choice
     */
    boolean active() {
        return span != null && !span.text().equals(dismissed) && !complete();
    }

    private boolean complete() {
        return choices.size() == 1
                && !choices.getFirst().continues()
                && choices.getFirst().value().equals(span.text());
    }

    /**
     * @param event a key typed in the input
     * @return HANDLED for the keys driving the list
     */
    EventResult onKey(KeyEvent event) {
        if (!active()) {
            return EventResult.UNHANDLED;
        }
        if (event.isUp()) {
            select(selected - 1);
        } else if (event.isDown()) {
            select(selected + 1);
        } else if (event.isFocusNext()) {
            String completed = commonPrefix();
            if (completed.length() <= span.text().length() && !choices.isEmpty()) {
                completed = choices.get(selected).value();
            }
            if (completed.equals(span.text())) {
                // Nothing to complete, let Tab move the focus
                return EventResult.UNHANDLED;
            }
            replace(completed);
        } else if (event.isCancel()) {
            dismissed = span.text();
        } else {
            return EventResult.UNHANDLED;
        }
        return EventResult.HANDLED;
    }

    /**
     * Take the selected choice when Enter is pressed in the input
     * @return true if a choice was taken, so Enter must not submit the input
     */
    boolean acceptOnEnter() {
        return acceptOnEnter(false);
    }

    /**
     * @param onlyContinuing true to take only choices that continue, like directories, and let Enter submit otherwise
     * @return true if a choice was taken, so Enter must not submit the input
     */
    boolean acceptOnEnter(boolean onlyContinuing) {
        if (!active()
                || choices.isEmpty()
                || (onlyContinuing && !choices.get(selected).continues())) {
            return false;
        }
        String completed = choices.get(selected).value();
        if (completed.equals(span.text())) {
            return false;
        }
        replace(completed);
        return true;
    }

    /**
     * @return the list of choices, or an empty element when inactive
     */
    Element render() {
        if (!active()) {
            return text("").length(0);
        }
        List<Element> rows = new ArrayList<>();
        if (choices.isEmpty()) {
            rows.add(text("No match").fg(Color.GRAY).length(1));
        }
        int first = Math.clamp(selected - VISIBLE_ROWS + 1, 0, Math.max(0, choices.size() - VISIBLE_ROWS));
        for (int i = first; i < Math.min(choices.size(), first + VISIBLE_ROWS); i++) {
            Choice choice = choices.get(i);
            TextElement row = text(" " + choice.label())
                    .fg(choice.continues() ? InteractiveApp.SKY : Color.WHITE)
                    .length(1);
            rows.add(i == selected ? row.fg(Color.BLACK).bg(InteractiveApp.SKY).bold() : row);
        }
        String title = " %s · %d ".formatted(source.title(span), choices.size());
        return panel(title, column(rows.toArray(Element[]::new)))
                .rounded()
                .borderColor(Color.DARK_GRAY)
                .length(height());
    }

    /**
     * @return the number of rows taken by {@link #render()}
     */
    int height() {
        return active() ? Math.max(1, Math.min(choices.size(), VISIBLE_ROWS)) + 2 : 0;
    }

    /**
     * @return the longest prefix shared by all the choices, compared without case, or the span text
     */
    private String commonPrefix() {
        if (choices.isEmpty()) {
            return span.text();
        }
        String shared = choices.getFirst().value();
        for (Choice choice : choices) {
            int length = 0;
            while (length < shared.length()
                    && length < choice.value().length()
                    && Character.toLowerCase(shared.charAt(length))
                            == Character.toLowerCase(choice.value().charAt(length))) {
                length++;
            }
            shared = shared.substring(0, length);
        }
        boolean extendsTyped =
                shared.toLowerCase(java.util.Locale.ROOT).startsWith(span.text().toLowerCase(java.util.Locale.ROOT));
        return extendsTyped && shared.length() > span.text().length() ? shared : span.text();
    }

    private void select(int index) {
        if (!choices.isEmpty()) {
            selected = Math.floorMod(index, choices.size());
        }
    }

    private void replace(String value) {
        String text = input.text();
        input.setText(text.substring(0, span.start()) + value + text.substring(span.end()));
        input.moveCursorToStart();
        for (int i = 0; i < span.start() + value.length(); i++) {
            input.moveCursorRight();
        }
        refresh();
    }
}
