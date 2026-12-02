package io.jenkins.tools.pluginmodernizer.tui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ClipboardTest {

    @Test
    void osc52EncodesTextInBase64() {
        assertEquals("\u001b]52;c;aMOpbGxv\u0007", Clipboard.osc52("héllo"));
    }

    @Test
    void fallsBackToTheTerminalWithoutCommand() throws Exception {
        List<String> written = new ArrayList<>();
        Clipboard clipboard = new Clipboard(
                List.of(new Clipboard.Command(
                        List.of("no-such-clipboard-command"), java.nio.charset.StandardCharsets.UTF_8)),
                written::add);
        assertEquals("terminal", clipboard.copy("logs"));
        assertEquals(List.of(Clipboard.osc52("logs")), written);
    }

    @Test
    void usesPbcopyOnMac() {
        assertEquals(
                List.of("pbcopy"),
                Clipboard.platformCommands(Map.of(), "Mac OS X").getFirst().args());
    }

    @Test
    void usesClipExeOnWsl() {
        assertEquals(
                List.of("clip.exe"),
                Clipboard.platformCommands(Map.of("WSL_DISTRO_NAME", "Ubuntu"), "Linux")
                        .getFirst()
                        .args());
    }

    @Test
    void usesWaylandThenX11() {
        List<Clipboard.Command> commands =
                Clipboard.platformCommands(Map.of("WAYLAND_DISPLAY", "wayland-0", "DISPLAY", ":0"), "Linux");
        List<String> names =
                commands.stream().map(command -> command.args().getFirst()).toList();
        assertTrue(names.indexOf("wl-copy") < names.indexOf("xclip"), names.toString());
        assertTrue(names.contains("xsel"), names.toString());
    }
}
