package io.jenkins.tools.pluginmodernizer.tui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

class LogSearchTest {

    @Test
    void findsAllMatchesIgnoringCase() {
        assertEquals(
                List.of(new LogSearch.Range(0, 5), new LogSearch.Range(13, 18)),
                LogSearch.find("ERROR in the error handler", "error"));
    }

    @Test
    void findsNothingForEmptyQuery() {
        assertEquals(List.of(), LogSearch.find("anything", ""));
        assertEquals(List.of(), LogSearch.matchingLines(List.of("anything"), ""));
    }

    @Test
    void listsMatchingLines() {
        assertEquals(List.of(0, 2), LogSearch.matchingLines(List.of("Build OK", "skip", "build failed"), "BUILD"));
    }

    @Test
    void movesBetweenMatchesAndWraps() {
        List<Integer> matches = List.of(2, 5, 9);
        assertEquals(2, LogSearch.next(matches, -1));
        assertEquals(5, LogSearch.next(matches, 2));
        assertEquals(2, LogSearch.next(matches, 9));
        assertEquals(5, LogSearch.previous(matches, 9));
        assertEquals(9, LogSearch.previous(matches, 2));
        assertEquals(-1, LogSearch.next(List.of(), 0));
        assertEquals(-1, LogSearch.previous(List.of(), 0));
    }
}
