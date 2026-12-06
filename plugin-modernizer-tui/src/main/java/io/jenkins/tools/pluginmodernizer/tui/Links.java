package io.jenkins.tools.pluginmodernizer.tui;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Find web links in log lines
 */
final class Links {

    /** A link and its position in the line, end excluded */
    record Link(String url, int start, int end) {
        boolean contains(int column) {
            return column >= start && column < end;
        }
    }

    private static final Pattern URL = Pattern.compile("https?://[^\\s<>\"'`]+");
    /** Punctuation ending a sentence rather than the link */
    private static final String TRAILING = ".,;:!?)]}";

    private Links() {}

    static List<Link> find(String line) {
        List<Link> links = new ArrayList<>();
        Matcher matcher = URL.matcher(line);
        while (matcher.find()) {
            int end = matcher.end();
            while (end > matcher.start() && TRAILING.indexOf(line.charAt(end - 1)) >= 0) {
                end--;
            }
            links.add(new Link(line.substring(matcher.start(), end), matcher.start(), end));
        }
        return links;
    }

    /**
     * @return the last link of the lines, the most recent one in logs, or null
     */
    static String last(List<String> lines) {
        for (int i = lines.size() - 1; i >= 0; i--) {
            List<Link> links = find(lines.get(i));
            if (!links.isEmpty()) {
                return links.getLast().url();
            }
        }
        return null;
    }
}
