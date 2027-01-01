package io.jenkins.tools.pluginmodernizer.tui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.tamboui.layout.Constraint;
import dev.tamboui.style.Color;
import dev.tamboui.widgets.table.Row;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class TableViewTest {

    private final TableView table = new TableView("tasks", null);

    @Test
    void selectsFirstTaskOfNextBatch() {
        render("badge");
        table.selectForRender(1);
        render("badge", "junit", "git");
        assertEquals(1, table.selected());
    }

    @Test
    void clampsSelectionWhenTasksAreRemoved() {
        render("badge", "junit");
        table.select(1);
        render("badge");
        assertEquals(0, table.selected());
    }

    @Test
    void navigationStaysWithinRenderedRows() {
        render("badge");
        table.select(1);
        assertEquals(0, table.selected());
    }

    private void render(String... plugins) {
        List<Row> rows = Arrays.stream(plugins).map(plugin -> Row.from(plugin)).toList();
        table.render("Tasks", Color.WHITE, null, rows, Constraint.fill());
    }
}
