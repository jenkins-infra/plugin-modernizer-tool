package io.jenkins.tools.pluginmodernizer.cli.store;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Write a file through a temporary file, so a crash never leaves it half written
 */
@SuppressFBWarnings(value = "PATH_TRAVERSAL_IN", justification = "The user chooses the directory")
final class AtomicFiles {

    private AtomicFiles() {}

    /**
     * @param directory the directory of the file, created if missing
     * @param name the file name
     * @param content the new content
     */
    static void write(Path directory, String name, byte[] content) throws IOException {
        Files.createDirectories(directory);
        Path temp = Files.createTempFile(directory, name, ".tmp");
        try {
            Files.write(temp, content);
            Path file = directory.resolve(name);
            try {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
