package io.jenkins.tools.pluginmodernizer.tui;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Completes {@code @path} tokens against the file system, like {@code @} mentions in a shell prompt.
 * <p>
 * Paths are relative to a base directory, or absolute, or start with {@code ~} for the home directory.
 */
final class PathCompleter implements InputCompletion.Source {

    static final char MARKER = '@';
    private static final int MAX_CANDIDATES = 200;

    /**
     * A {@code @path} token of a text
     * @param start index of the {@code @}
     * @param end index after the token
     * @param path the token without the {@code @}
     */
    record Token(int start, int end, String path) {}

    /**
     * A file or directory matching a token
     */
    record Candidate(String name, boolean directory) {
        String display() {
            return directory ? name + "/" : name;
        }
    }

    private final Path base;
    private final Path home;

    PathCompleter(Path base, Path home) {
        this.base = base;
        this.home = home;
    }

    @Override
    public Optional<InputCompletion.Span> spanAt(String text, int cursor) {
        // The marker stays, only the path is replaced
        return tokenAt(text, cursor)
                .map(token -> new InputCompletion.Span(token.start() + 1, token.end(), token.path()));
    }

    @Override
    public List<InputCompletion.Choice> choices(InputCompletion.Span span) {
        return candidates(span.text()).stream()
                .map(candidate -> new InputCompletion.Choice(
                        complete(span.text(), candidate), candidate.display(), candidate.directory()))
                .toList();
    }

    @Override
    public String title(InputCompletion.Span span) {
        return directory(span.text()).toString();
    }

    static PathCompleter forCurrentDirectory() {
        return new PathCompleter(Path.of("").toAbsolutePath(), Path.of(System.getProperty("user.home")));
    }

    /**
     * @param text the whole text
     * @param cursor position of the cursor
     * @return the {@code @path} token the cursor is in, if any
     */
    static Optional<Token> tokenAt(String text, int cursor) {
        int position = Math.clamp(cursor, 0, text.length());
        int start = position;
        while (start > 0 && !isSeparator(text.charAt(start - 1))) {
            start--;
        }
        int end = position;
        while (end < text.length() && !isSeparator(text.charAt(end))) {
            end++;
        }
        if (start == end || text.charAt(start) != MARKER) {
            return Optional.empty();
        }
        return Optional.of(new Token(start, end, text.substring(start + 1, end)));
    }

    /**
     * @return true for the characters separating plugins in an input
     */
    static boolean isSeparator(char c) {
        return Character.isWhitespace(c) || c == ',';
    }

    /**
     * @param path a path, possibly relative or starting with {@code ~}
     * @return the absolute path
     */
    Path resolve(String path) {
        if (path.equals("~")) {
            return home;
        }
        if (path.startsWith("~/")) {
            return home.resolve(path.substring(2));
        }
        return base.resolve(path).normalize();
    }

    /**
     * @param path the token path
     * @return the directory listed for this path: everything up to the last {@code /}
     */
    Path directory(String path) {
        int slash = path.lastIndexOf('/');
        return slash < 0 ? base : resolve(path.substring(0, slash + 1));
    }

    /**
     * Directories first, then files, whose name starts with the last segment of the path. Hidden entries are listed
     * only once the segment starts with a dot.
     * @param path the token path
     * @return the matching entries
     */
    List<Candidate> candidates(String path) {
        String prefix = path.substring(path.lastIndexOf('/') + 1);
        String lowerPrefix = prefix.toLowerCase(Locale.ROOT);
        Path directory = directory(path);
        if (!Files.isDirectory(directory)) {
            return List.of();
        }
        try (Stream<Path> entries = Files.list(directory)) {
            return entries.map(entry -> new Candidate(entry.getFileName().toString(), Files.isDirectory(entry)))
                    .filter(candidate ->
                            prefix.startsWith(".") || !candidate.name().startsWith("."))
                    .filter(candidate ->
                            candidate.name().toLowerCase(Locale.ROOT).startsWith(lowerPrefix))
                    .sorted(Comparator.comparing((Candidate candidate) -> !candidate.directory())
                            .thenComparing(candidate -> candidate.name().toLowerCase(Locale.ROOT)))
                    .limit(MAX_CANDIDATES)
                    .toList();
        } catch (IOException | SecurityException e) {
            return List.of();
        }
    }

    /**
     * @param path the token path
     * @param candidate the chosen entry
     * @return the path completed with the entry, ending with {@code /} for a directory
     */
    static String complete(String path, Candidate candidate) {
        return path.substring(0, path.lastIndexOf('/') + 1) + candidate.display();
    }
}
