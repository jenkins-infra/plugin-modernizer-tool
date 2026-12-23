package io.jenkins.tools.pluginmodernizer.cli;

import io.jenkins.tools.pluginmodernizer.core.config.Config;
import java.util.function.Consumer;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.SimpleFormatter;
import org.jboss.logmanager.ExtLogRecord;

/**
 * Forward log records to the terminal UI, including the plugin specific ones kept out of the console
 */
public class TuiLogHandler extends Handler {

    private final Consumer<String> sink;
    private final SimpleFormatter formatter = new SimpleFormatter();

    public TuiLogHandler(Consumer<String> sink) {
        this.sink = sink;
    }

    @Override
    public void publish(LogRecord record) {
        Level threshold = Config.isDebug() ? org.jboss.logmanager.Level.DEBUG : Level.INFO;
        if (record.getLevel().intValue() < threshold.intValue()) {
            return;
        }
        String message =
                record instanceof ExtLogRecord ext ? ext.getFormattedMessage() : formatter.formatMessage(record);
        if (record.getThrown() != null) {
            message += " (" + record.getThrown() + ")";
        }
        String prefix = record.getLevel().intValue() >= Level.WARNING.intValue() ? record.getLevel() + " " : "";
        message.lines().forEach(line -> sink.accept(prefix + line));
    }

    @Override
    public void flush() {}

    @Override
    public void close() {}
}
