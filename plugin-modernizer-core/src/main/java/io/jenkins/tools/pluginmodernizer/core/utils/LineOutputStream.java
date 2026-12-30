package io.jenkins.tools.pluginmodernizer.core.utils;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

/**
 * Output stream passing each line of UTF-8 text to a consumer, without its line terminator.
 * An unterminated last line is passed on close.
 */
public class LineOutputStream extends OutputStream {

    private final Consumer<String> consumer;

    private final ByteArrayOutputStream line = new ByteArrayOutputStream();

    private boolean previousCarriageReturn;

    public LineOutputStream(Consumer<String> consumer) {
        this.consumer = consumer;
    }

    @Override
    public synchronized void write(int b) {
        byte value = (byte) b;
        if (value == '\r' || (value == '\n' && !previousCarriageReturn)) {
            emitLine();
        } else if (value != '\n') {
            line.write(value);
        }
        previousCarriageReturn = value == '\r';
    }

    @Override
    public synchronized void close() {
        if (line.size() > 0) {
            emitLine();
        }
    }

    private void emitLine() {
        String content = line.toString(StandardCharsets.UTF_8);
        line.reset();
        consumer.accept(content);
    }
}
