package io.jenkins.tools.pluginmodernizer.core.utils;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class LineOutputStreamTest {

    @Test
    void splitsLinesAcrossWritesAndFlushesTheLastLineOnClose() throws Exception {
        List<String> lines = new ArrayList<>();
        try (LineOutputStream stream = new LineOutputStream(lines::add)) {
            // One byte at a time, so that terminators and multi-byte characters are split
            for (byte b : "unix\nwindows\r\n\nmac\r保留\nlast".getBytes(StandardCharsets.UTF_8)) {
                stream.write(new byte[] {b});
            }
            assertThat(lines).containsExactly("unix", "windows", "", "mac", "保留");
        }
        assertThat(lines).containsExactly("unix", "windows", "", "mac", "保留", "last");
    }
}
