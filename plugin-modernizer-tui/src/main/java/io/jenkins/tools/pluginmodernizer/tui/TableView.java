package io.jenkins.tools.pluginmodernizer.tui;

import static dev.tamboui.toolkit.Toolkit.table;

import dev.tamboui.layout.Constraint;
import dev.tamboui.layout.Rect;
import dev.tamboui.style.Color;
import dev.tamboui.style.Style;
import dev.tamboui.toolkit.elements.TableElement;
import dev.tamboui.toolkit.event.EventResult;
import dev.tamboui.toolkit.event.KeyEventHandler;
import dev.tamboui.tui.event.KeyEvent;
import dev.tamboui.tui.event.MouseEvent;
import dev.tamboui.tui.event.MouseEventKind;
import dev.tamboui.widgets.table.Row;
import dev.tamboui.widgets.table.TableState;
import java.util.List;

/**
 * Bordered, focusable table that keeps its selection between renders.
 * <p>
 * Rows are selected with arrows, j/k, Page Up/Down, g/G or the mouse wheel. Clicks are routed by the app.
 * The table scrolls to keep the selected row visible.
 */
final class TableView {

    private static final Style HIGHLIGHT =
            Style.EMPTY.fg(Color.BLACK).bg(InteractiveApp.SKY).bold();
    private static final Style HEADER = Style.EMPTY.fg(Color.WHITE).bold();
    private static final int WHEEL_STEP = 3;

    private final String id;
    private final KeyEventHandler actions;
    private final TableState state = new TableState();
    private TableElement element;
    private int rowCount;
    private boolean hasHeader;

    /**
     * @param id element id, used for focus
     * @param actions handler for the keys specific to this table, tried before navigation keys
     */
    TableView(String id, KeyEventHandler actions) {
        this.id = id;
        this.actions = actions;
    }

    String id() {
        return id;
    }

    int selected() {
        Integer selected = state.selected();
        return selected == null ? 0 : selected;
    }

    void select(int index) {
        if (rowCount > 0) {
            state.select(Math.clamp(index, 0, rowCount - 1));
        }
    }

    /**
     * Select a row in new content. The next render bounds the index against the updated rows.
     */
    void selectForRender(int index) {
        state.select(index);
    }

    /**
     * @param header column names, or null for no header
     */
    TableElement render(String title, Color border, String[] header, List<Row> rows, Constraint... widths) {
        rowCount = rows.size();
        hasHeader = header != null;
        if (rowCount == 0) {
            state.clearSelection();
        } else {
            state.select(Math.clamp(selected(), 0, rowCount - 1));
        }
        TableElement table = table().rows(rows)
                .widths(widths)
                .state(state)
                .title(title)
                .rounded()
                .borderColor(border)
                .highlightStyle(HIGHLIGHT)
                .highlightSymbol(" ")
                .columnSpacing(2);
        if (hasHeader) {
            table.header(Row.from(header).style(HEADER));
        }
        table.id(id).focusable().onKeyEvent(this::onKey).onMouseEvent(this::onMouse);
        element = table;
        return table;
    }

    private EventResult onKey(KeyEvent event) {
        if (actions != null && actions.handle(event).isHandled()) {
            return EventResult.HANDLED;
        }
        if (event.isUp() || (event.isChar('k') && !event.hasCtrl())) {
            move(-1);
        } else if (event.isDown() || event.isChar('j')) {
            move(1);
        } else if (event.isPageUp()) {
            move(-page());
        } else if (event.isPageDown()) {
            move(page());
        } else if (event.isHome() || event.isChar('g')) {
            select(0);
        } else if (event.isEnd() || event.isChar('G')) {
            select(rowCount - 1);
        } else {
            return EventResult.UNHANDLED;
        }
        return EventResult.HANDLED;
    }

    private EventResult onMouse(MouseEvent event) {
        if (event.kind() == MouseEventKind.SCROLL_UP) {
            move(-WHEEL_STEP);
            return EventResult.HANDLED;
        }
        if (event.kind() == MouseEventKind.SCROLL_DOWN) {
            move(WHEEL_STEP);
            return EventResult.HANDLED;
        }
        return EventResult.UNHANDLED;
    }

    /**
     * @return the area of the table in the last frame, or null before the first render
     */
    Rect area() {
        return element == null ? null : element.renderedArea();
    }

    /**
     * Select the row under a mouse click
     * @param y row of the click
     */
    void click(int y) {
        Rect area = area();
        if (area == null) {
            return;
        }
        // Skip the top border and the header
        int firstRow = area.top() + 1 + (hasHeader ? 1 : 0);
        int index = state.offset() + y - firstRow;
        if (y >= firstRow && index < rowCount) {
            select(index);
        }
    }

    private void move(int delta) {
        select(selected() + delta);
    }

    private int page() {
        Rect area = element == null ? null : element.renderedArea();
        int chrome = 2 + (hasHeader ? 1 : 0);
        return area == null ? 10 : Math.max(1, area.height() - chrome - 1);
    }
}
