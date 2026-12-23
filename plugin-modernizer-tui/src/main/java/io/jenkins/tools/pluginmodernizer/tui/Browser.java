package io.jenkins.tools.pluginmodernizer.tui;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Open a web link in the default browser of the user, also from WSL where the browser runs on Windows
 */
final class Browser {

    /** Opens links with the Windows default browser, and keeps {@code &} in links unlike {@code cmd /c start} */
    private static final List<String> WINDOWS_OPEN = List.of("rundll32.exe", "url.dll,FileProtocolHandler");

    private static final String WSL_RUNDLL = "/mnt/c/Windows/System32/rundll32.exe";

    private final List<List<String>> commands;

    Browser(List<List<String>> commands) {
        this.commands = commands;
    }

    static Browser forCurrentPlatform() {
        return new Browser(platformCommands(System.getenv(), System.getProperty("os.name", "")));
    }

    /**
     * @return the command that opened the link
     * @throws IOException if no command could start, or the link is not a web link
     */
    String open(String url) throws IOException {
        if (!url.startsWith("https://") && !url.startsWith("http://")) {
            throw new IOException("Not a web link: " + url);
        }
        for (List<String> command : commands) {
            if (start(command, url)) {
                return command.getFirst();
            }
        }
        throw new IOException("No command to open a browser, tried "
                + commands.stream().map(List::getFirst).toList());
    }

    static List<List<String>> platformCommands(Map<String, String> env, String osName) {
        List<List<String>> commands = new ArrayList<>();
        String os = osName.toLowerCase(Locale.ROOT);
        if (os.contains("mac")) {
            commands.add(List.of("open"));
        } else if (os.contains("win")) {
            commands.add(WINDOWS_OPEN);
        } else {
            if (isWsl(env)) {
                commands.add(List.of("wslview"));
                commands.add(WINDOWS_OPEN);
                // The Windows folders are not always on the WSL path
                commands.add(List.of(WSL_RUNDLL, WINDOWS_OPEN.getLast()));
            }
            commands.add(List.of("xdg-open"));
        }
        return commands;
    }

    private static boolean isWsl(Map<String, String> env) {
        if (env.containsKey("WSL_DISTRO_NAME") || env.containsKey("WSL_INTEROP")) {
            return true;
        }
        try {
            return Files.readString(Path.of("/proc/version"))
                    .toLowerCase(Locale.ROOT)
                    .contains("microsoft");
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    /**
     * Start the command without waiting: some keep running while the browser opens
     * @return true if the command exists
     */
    @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "Fixed commands, the link is a single argument")
    private static boolean start(List<String> command, String url) {
        List<String> args = new ArrayList<>(command);
        args.add(url);
        try {
            // Input stays a pipe, closed at once: the command must not read the keys of the terminal
            new ProcessBuilder(args)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start()
                    .getOutputStream()
                    .close();
            return true;
        } catch (IOException e) {
            return false;
        }
    }
}
