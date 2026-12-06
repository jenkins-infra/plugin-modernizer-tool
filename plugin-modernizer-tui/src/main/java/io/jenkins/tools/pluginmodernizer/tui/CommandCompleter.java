package io.jenkins.tools.pluginmodernizer.tui;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Completes the {@code :} command line: the command name, then a recipe name for the commands taking one, then
 * {@code @path} plugins.
 */
final class CommandCompleter implements InputCompletion.Source {

    /**
     * @param name full name, used when completing
     * @param alias short name, or null
     * @param description shown in the list
     * @param takesRecipe true if the second word is a recipe name
     * @param takesPlugins true if the following words are plugins
     */
    record Command(String name, String alias, String description, boolean takesRecipe, boolean takesPlugins) {

        boolean matches(String word) {
            return name.equals(word) || word.equals(alias);
        }

        String label() {
            return "%-15s %-3s %s".formatted(name, alias == null ? "" : alias, description);
        }
    }

    static final List<Command> COMMANDS = List.of(
            new Command(
                    "my-plugins", "mp", "plugins you maintain, or those with a label like api-plugin", false, false),
            new Command("status", "st", "health score and open pull requests of a plugin", false, true),
            new Command("fetch-metadata", "fm", "queue fetch-metadata for plugins", false, true),
            new Command("recipes", "r", "filter recipes, or open one for plugins", true, true),
            new Command("dry-run", "dr", "apply a recipe locally", true, true),
            new Command("run", null, "apply a recipe and open pull requests", true, true),
            new Command("doctor", "doc", "check the environment and installed JDKs", false, false),
            new Command("tasks", "t", "go to the tasks", false, false),
            new Command("logs", "l", "go to the logs", false, false),
            new Command("search", "s", "search the logs, without text to clear it", false, false),
            new Command("actions", "a", "go to the actions", false, false),
            new Command("clear", null, "remove finished tasks, or 'clear logs' to empty the logs", false, false),
            new Command("quit", "q", "quit", false, false));

    private enum Kind {
        COMMAND,
        RECIPE,
        PATH
    }

    private final Supplier<List<RecipeInfo>> recipes;
    private final PathCompleter paths;
    private Kind kind;

    CommandCompleter(Supplier<List<RecipeInfo>> recipes, PathCompleter paths) {
        this.recipes = recipes;
        this.paths = paths;
    }

    /**
     * @param word a command name or alias
     * @return the command
     */
    static Optional<Command> find(String word) {
        return COMMANDS.stream().filter(command -> command.matches(word)).findFirst();
    }

    @Override
    public Optional<InputCompletion.Span> spanAt(String text, int cursor) {
        int position = Math.clamp(cursor, 0, text.length());
        int start = position;
        while (start > 0 && !Character.isWhitespace(text.charAt(start - 1))) {
            start--;
        }
        int end = position;
        while (end < text.length() && !Character.isWhitespace(text.charAt(end))) {
            end++;
        }
        String before = text.substring(0, start).strip();
        if (before.isEmpty()) {
            kind = Kind.COMMAND;
            return Optional.of(new InputCompletion.Span(start, end, text.substring(start, end)));
        }
        String[] words = before.split("\\s+");
        Optional<Command> command = find(words[0]);
        if (command.isEmpty()) {
            return Optional.empty();
        }
        if (words.length == 1 && command.get().takesRecipe()) {
            kind = Kind.RECIPE;
            return Optional.of(new InputCompletion.Span(start, end, text.substring(start, end)));
        }
        if (command.get().takesPlugins()) {
            kind = Kind.PATH;
            return paths.spanAt(text, cursor);
        }
        return Optional.empty();
    }

    @Override
    public List<InputCompletion.Choice> choices(InputCompletion.Span span) {
        String typed = span.text().toLowerCase(Locale.ROOT);
        return switch (kind) {
            case COMMAND ->
                COMMANDS.stream()
                        .filter(command -> command.name().startsWith(typed)
                                || (command.alias() != null && command.alias().startsWith(typed)))
                        .map(command -> new InputCompletion.Choice(command.name(), command.label(), false))
                        .toList();
            case RECIPE ->
                recipes.get().stream()
                        .filter(recipe -> recipe.name().toLowerCase(Locale.ROOT).contains(typed))
                        // Names starting with the typed text first
                        .sorted(Comparator.comparing(recipe ->
                                !recipe.name().toLowerCase(Locale.ROOT).startsWith(typed)))
                        .map(recipe -> new InputCompletion.Choice(recipe.name(), recipe.name(), false))
                        .toList();
            case PATH -> paths.choices(span);
        };
    }

    @Override
    public String title(InputCompletion.Span span) {
        return switch (kind) {
            case COMMAND -> "commands";
            case RECIPE -> "recipes";
            case PATH -> paths.title(span);
        };
    }
}
