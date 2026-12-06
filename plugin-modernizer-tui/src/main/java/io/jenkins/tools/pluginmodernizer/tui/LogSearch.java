package io.jenkins.tools.pluginmodernizer.tui;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Case-insensitive search of a text in log lines
 */
final class LogSearch {

    /**
     * Start and end of a match in a line, end excluded
     */
    record Range(int start, int end) {}

    private LogSearch() {}

    /**
     * @return the matches of the query in the line, without overlap
     */
    static List<Range> find(String line, String query) {
        List<Range> ranges = new ArrayList<>();
        if (query.isEmpty()) {
            return ranges;
        }
        String haystack = line.toLowerCase(Locale.ROOT);
        String needle = query.toLowerCase(Locale.ROOT);
        // Lower-casing can change the length of some characters, then highlight nothing rather than the wrong text
        if (haystack.length() != line.length() || needle.length() != query.length()) {
            return ranges;
        }
        int from = haystack.indexOf(needle);
        while (from >= 0) {
            ranges.add(new Range(from, from + needle.length()));
            from = haystack.indexOf(needle, from + needle.length());
        }
        return ranges;
    }

    /**
     * @return the indexes of the lines containing the query
     */
    static List<Integer> matchingLines(List<String> lines, String query) {
        List<Integer> matches = new ArrayList<>();
        if (query.isEmpty()) {
            return matches;
        }
        String needle = query.toLowerCase(Locale.ROOT);
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).toLowerCase(Locale.ROOT).contains(needle)) {
                matches.add(i);
            }
        }
        return matches;
    }

    /**
     * @param matches the matching lines, in order
     * @param current the line of the cursor
     * @return the first matching line after the current line, wrapping to the first match, or -1 without match
     */
    static int next(List<Integer> matches, int current) {
        if (matches.isEmpty()) {
            return -1;
        }
        return matches.stream().filter(line -> line > current).findFirst().orElse(matches.getFirst());
    }

    /**
     * @param matches the matching lines, in order
     * @param current the line of the cursor
     * @return the last matching line before the current line, wrapping to the last match, or -1 without match
     */
    static int previous(List<Integer> matches, int current) {
        if (matches.isEmpty()) {
            return -1;
        }
        return matches.reversed().stream()
                .filter(line -> line < current)
                .findFirst()
                .orElse(matches.getLast());
    }
}
