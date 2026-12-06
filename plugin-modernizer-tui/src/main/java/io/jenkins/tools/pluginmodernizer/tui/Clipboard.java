package io.jenkins.tools.pluginmodernizer.tui;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Copy text to the system clipboard from a terminal application.
 * <p>
 * Tries the clipboard command of the platform first ({@code clip.exe} on WSL, {@code pbcopy}, {@code wl-copy},
 * {@code xclip}, {@code xsel}), then falls back to the OSC 52 escape sequence that most terminals understand.
 */
final class Clipboard {

    /** A command reading the text on its standard input */
    record Command(List<String> args, Charset charset) {}

    /** Writes an escape sequence to the terminal */
    interface Terminal {
        void write(String sequence) throws IOException;
    }

    private static final String WSL_CLIP = "/mnt/c/Windows/System32/clip.exe";

    private final List<Command> commands;
    private final Terminal terminal;

    Clipboard(List<Command> commands, Terminal terminal) {
        this.commands = commands;
        this.terminal = terminal;
    }

    static Clipboard forCurrentPlatform(Terminal terminal) {
        return new Clipboard(platformCommands(System.getenv(), System.getProperty("os.name", "")), terminal);
    }

    /**
     * @return the name of what copied the text
     * @throws IOException if no command worked and the terminal cannot be written
     */
    String copy(String text) throws IOException {
        for (Command command : commands) {
            if (run(command, text)) {
                return command.args().getFirst();
            }
        }
        terminal.write(osc52(text));
        return "terminal";
    }

    static String osc52(String text) {
        return "\u001b]52;c;" + Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_8)) + "\u0007";
    }

    static List<Command> platformCommands(Map<String, String> env, String osName) {
        List<Command> commands = new ArrayList<>();
        String os = osName.toLowerCase(Locale.ROOT);
        if (os.contains("mac")) {
            commands.add(new Command(List.of("pbcopy"), StandardCharsets.UTF_8));
        } else if (os.contains("win")) {
            commands.add(new Command(List.of("clip"), StandardCharsets.UTF_16LE));
        } else {
            if (isWsl(env)) {
                // clip.exe reads UTF-16LE, other encodings lose non-ASCII characters
                commands.add(new Command(List.of("clip.exe"), StandardCharsets.UTF_16LE));
                // The Windows folders are not always on the WSL path
                commands.add(new Command(List.of(WSL_CLIP), StandardCharsets.UTF_16LE));
            }
            if (env.containsKey("WAYLAND_DISPLAY")) {
                commands.add(new Command(List.of("wl-copy"), StandardCharsets.UTF_8));
            }
            if (env.containsKey("DISPLAY")) {
                commands.add(new Command(List.of("xclip", "-selection", "clipboard"), StandardCharsets.UTF_8));
                commands.add(new Command(List.of("xsel", "--clipboard", "--input"), StandardCharsets.UTF_8));
            }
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
     * @return true if the command exists and accepted the text
     */
    @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "Fixed clipboard commands, the text goes to stdin")
    private static boolean run(Command command, String text) {
        try {
            Process process = new ProcessBuilder(command.args())
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start();
            try (OutputStream input = process.getOutputStream()) {
                input.write(text.getBytes(command.charset()));
            }
            if (!process.waitFor(5, TimeUnit.SECONDS)) {
                process.destroy();
                return false;
            }
            return process.exitValue() == 0;
        } catch (IOException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
