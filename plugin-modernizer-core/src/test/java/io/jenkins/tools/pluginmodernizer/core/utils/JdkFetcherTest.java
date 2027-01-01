package io.jenkins.tools.pluginmodernizer.core.utils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URI;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Arrays;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.apache.commons.compress.archivers.tar.TarConstants;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;

@Execution(ExecutionMode.CONCURRENT)
public class JdkFetcherTest {

    private static final int MODE_FILE_644 = 0100644;
    private static final int MODE_FILE_755 = 0100755;
    private static final int LARGE_MODULES_SIZE = 512 * 1024;

    @TempDir
    private Path tempDir;

    @Test
    public void extractTarGzPreservesExecutableModeOnJspawnhelper() throws Exception {
        assumePosix();

        Path tarGz = tempDir.resolve("jdk.tar.gz");
        writeJdkTarGz(tarGz, MODE_FILE_755, MODE_FILE_644);
        assertArchiveEntryHasExecuteBit(tarGz, "jspawnhelper");

        Path extractionDir = tempDir.resolve("extracted");
        Files.createDirectories(extractionDir);

        invokeExtractTarGz(tarGz, extractionDir);

        Path jspawnhelper = extractionDir.resolve("lib").resolve("jspawnhelper");
        Path modules = extractionDir.resolve("lib").resolve("modules");

        assertTrue(Files.isRegularFile(jspawnhelper), "jspawnhelper should be extracted");
        assertTrue(Files.isRegularFile(modules), "modules should be extracted");

        Set<PosixFilePermission> helperPerms = Files.getPosixFilePermissions(jspawnhelper);
        assertTrue(
                helperPerms.contains(PosixFilePermission.OWNER_EXECUTE),
                "extractTarGz must preserve the tar entry +x bit on lib/jspawnhelper; after the old extract path this file was 644");
        assertTrue(helperPerms.contains(PosixFilePermission.OWNER_READ));
        assertTrue(helperPerms.contains(PosixFilePermission.GROUP_EXECUTE));
        assertTrue(helperPerms.contains(PosixFilePermission.OTHERS_EXECUTE));

        Set<PosixFilePermission> modulesPerms = Files.getPosixFilePermissions(modules);
        assertTrue(modulesPerms.contains(PosixFilePermission.OWNER_READ));
        assertFalse(
                modulesPerms.contains(PosixFilePermission.OWNER_EXECUTE),
                "non-executable archive entries must stay non-executable after extract");
    }

    @Test
    void githubReleasesFetchFailureMessageMentionsToken() {
        String message = JdkFetcher.githubReleasesFetchFailureMessage(403);
        assertTrue(message.contains("403"));
        assertTrue(message.contains("GH_TOKEN"));
    }

    @Test
    void applyGithubAuthorizationSkipsNonGithubApiHost() {
        HttpRequest.Builder builder = HttpRequest.newBuilder().uri(URI.create("https://git.example.com/api/releases"));
        JdkFetcher.applyGithubAuthorization(builder, URI.create("https://git.example.com/api/releases"));
        assertFalse(builder.build().headers().firstValue("Authorization").isPresent());
    }

    @Test
    void downloadAndSetupJdkFailsWhenDownloadReturnsNull() throws Exception {
        JdkFetcher fetcher = new JdkFetcher(tempDir) {
            @Override
            Path downloadJdk(int jdkVersion) {
                return null;
            }
        };
        Path extractionDir = tempDir.resolve("plugin-modernizer-jdk-17");
        IOException error =
                assertThrows(IOException.class, () -> invokeDownloadAndSetupJdk(fetcher, 17, extractionDir));
        assertTrue(error.getMessage().contains("No downloadable JDK release found"), error.getMessage());
        assertFalse(Files.isDirectory(extractionDir), "extraction dir should not be created");
    }

    @Test
    void interruptedExtractionIsNotReusedAsJdk() throws Exception {
        assumePosix();
        byte[] archive = jdkTarGzWithLargeModules();
        // Keep bin/java and only part of lib/modules, as when the download is cut off
        byte[] truncated = Arrays.copyOf(archive, archive.length / 2);
        Path archives = Files.createDirectories(tempDir.resolve("archives"));
        AtomicInteger downloads = new AtomicInteger();
        JdkFetcher fetcher = new JdkFetcher(tempDir) {
            @Override
            Path downloadJdk(int jdkVersion) throws IOException {
                int attempt = downloads.incrementAndGet();
                Path file = archives.resolve("jdk" + attempt + ".tar.gz");
                Files.write(file, attempt == 1 ? truncated : archive);
                return file;
            }
        };

        assertThrows(IOException.class, () -> fetcher.getJdkPath(21));
        assertTrue(fetcher.findCachedJdk(21).isEmpty(), "an incomplete JDK must not be cached");
        assertFalse(Files.exists(tempDir.resolve(".jdks").resolve("plugin-modernizer-jdk-21.partial")));

        Path jdkHome = fetcher.getJdkPath(21);
        assertEquals(2, downloads.get());
        assertEquals(LARGE_MODULES_SIZE, Files.size(jdkHome.resolve("lib").resolve("modules")));
    }

    @Test
    void appleSiliconUsesX64BuildOnlyForJdk8() {
        JdkFetcher fetcher = fetcherOn("Mac OS X", "aarch64", true);

        assertEquals("OpenJDK8U-jdk_x64_mac_hotspot_8", fetcher.buildJDKFileName(8));
        assertEquals("OpenJDK17U-jdk_aarch64_mac_hotspot_17", fetcher.buildJDKFileName(17));
    }

    @Test
    void linuxAarch64KeepsAarch64BuildForJdk8() {
        JdkFetcher fetcher = fetcherOn("Linux", "aarch64", false);

        assertEquals("OpenJDK8U-jdk_aarch64_linux_hotspot_8", fetcher.buildJDKFileName(8));
    }

    @Test
    void jdk8OnAppleSiliconWithoutRosettaFailsBeforeDownloading() {
        JdkFetcher fetcher = fetcherOn("Mac OS X", "aarch64", false);

        IOException error = assertThrows(IOException.class, () -> fetcher.getJdkPath(8));

        assertTrue(error.getMessage().contains("softwareupdate --install-rosetta"), error.getMessage());
    }

    private JdkFetcher fetcherOn(String os, String architecture, boolean rosetta) {
        return new JdkFetcher(tempDir) {
            @Override
            String getOSName() {
                return os.toLowerCase();
            }

            @Override
            String getArchitecture() {
                return architecture;
            }

            @Override
            boolean isRosettaInstalled() {
                return rosetta;
            }

            @Override
            Path downloadJdk(int jdkVersion) {
                throw new AssertionError("no download expected");
            }
        };
    }

    @Test
    void resolveJdkHomeReturnsNullForEmptyDirectory() throws IOException {
        JdkFetcher fetcher = new JdkFetcher(tempDir);
        Path jdkDir = tempDir.resolve("plugin-modernizer-jdk-8");
        Files.createDirectories(jdkDir);
        assertNull(fetcher.resolveJdkHome(jdkDir));
    }

    @Test
    void findCachedJdkDoesNotDownload() throws IOException {
        JdkFetcher fetcher = new JdkFetcher(tempDir);
        assertEquals(Optional.empty(), fetcher.findCachedJdk(21));
        Path jdkDir = tempDir.resolve(".jdks").resolve("plugin-modernizer-jdk-21");
        Files.createDirectories(jdkDir.resolve("bin"));
        assertEquals(Optional.of(jdkDir), fetcher.findCachedJdk(21));
    }

    @Test
    void resolveJdkHomeReturnsLayoutWithBinDirectory() throws IOException {
        JdkFetcher fetcher = new JdkFetcher(tempDir);
        Path jdkDir = tempDir.resolve("jdk");
        Files.createDirectories(jdkDir.resolve("bin"));
        assertEquals(jdkDir, fetcher.resolveJdkHome(jdkDir));
    }

    @Test
    void resolveJdkHomeReturnsMacOsHomeLayout() throws IOException {
        JdkFetcher fetcher = new JdkFetcher(tempDir);
        Path jdkDir = tempDir.resolve("jdk.app");
        Path home = jdkDir.resolve("Contents").resolve("Home");
        Files.createDirectories(home.resolve("bin"));
        assertEquals(home, fetcher.resolveJdkHome(jdkDir));
    }

    @Test
    public void setJavaBinariesPermissionsMakesJspawnhelperExecutable() throws Exception {
        assumePosix();

        Path jdkPath = tempDir.resolve("jdk");
        Path javaBin = jdkPath.resolve("bin").resolve("java");
        Path jspawnhelper = jdkPath.resolve("lib").resolve("jspawnhelper");
        Files.createDirectories(javaBin.getParent());
        Files.createDirectories(jspawnhelper.getParent());
        Files.writeString(javaBin, "java");
        Files.writeString(jspawnhelper, "helper");

        Set<PosixFilePermission> readOnly =
                Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.GROUP_READ, PosixFilePermission.OTHERS_READ);
        Files.setPosixFilePermissions(javaBin, readOnly);
        Files.setPosixFilePermissions(jspawnhelper, readOnly);
        assertFalse(Files.getPosixFilePermissions(jspawnhelper).contains(PosixFilePermission.OWNER_EXECUTE));

        invokeSetJavaBinariesPermissions(jdkPath);

        assertTrue(
                Files.getPosixFilePermissions(javaBin).contains(PosixFilePermission.OWNER_EXECUTE),
                "bin/java should be executable");
        assertTrue(
                Files.getPosixFilePermissions(jspawnhelper).contains(PosixFilePermission.OWNER_EXECUTE),
                "lib/jspawnhelper must be chmod'd even when extract dropped the tar mode");
        assertEquals("rwxr-xr-x", toRwx(Files.getPosixFilePermissions(jspawnhelper)));
    }

    private static void assumePosix() {
        assumeTrue(
                FileSystems.getDefault().supportedFileAttributeViews().contains("posix"),
                "POSIX file permissions are required");
    }

    private static void assertArchiveEntryHasExecuteBit(Path tarGz, String entrySuffix) throws IOException {
        try (InputStream in = Files.newInputStream(tarGz);
                GZIPInputStream gzip = new GZIPInputStream(in);
                TarArchiveInputStream tar = new TarArchiveInputStream(gzip)) {
            TarArchiveEntry entry;
            while ((entry = tar.getNextEntry()) != null) {
                if (entry.getName().endsWith(entrySuffix)) {
                    assertTrue(
                            (entry.getMode() & 0100) != 0,
                            "Adoptium tar stores " + entrySuffix + " with +x; getMode() was " + entry.getMode());
                    return;
                }
            }
        }
        throw new AssertionError("Archive did not contain " + entrySuffix);
    }

    private static void writeJdkTarGz(Path tarGz, int jspawnhelperMode, int modulesMode) throws IOException {
        try (OutputStream fos = Files.newOutputStream(tarGz);
                GZIPOutputStream gzip = new GZIPOutputStream(fos);
                TarArchiveOutputStream tar = new TarArchiveOutputStream(gzip)) {
            putFile(tar, "jdk-17/lib/jspawnhelper", "spawn-helper", jspawnhelperMode);
            putFile(tar, "jdk-17/lib/modules", "modules-data", modulesMode);
        }
    }

    private static byte[] jdkTarGzWithLargeModules() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(bytes);
                TarArchiveOutputStream tar = new TarArchiveOutputStream(gzip)) {
            putFile(tar, "jdk-21/bin/java", "#!/bin/sh", MODE_FILE_755);
            // Random data does not compress, so lib/modules is most of the archive
            byte[] modules = new byte[LARGE_MODULES_SIZE];
            new Random(1).nextBytes(modules);
            TarArchiveEntry entry = new TarArchiveEntry("jdk-21/lib/modules");
            entry.setSize(modules.length);
            entry.setMode(MODE_FILE_644);
            tar.putArchiveEntry(entry);
            tar.write(modules);
            tar.closeArchiveEntry();
        }
        return bytes.toByteArray();
    }

    private static void putFile(TarArchiveOutputStream tar, String name, String content, int mode) throws IOException {
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        TarArchiveEntry entry = new TarArchiveEntry(name);
        entry.setSize(bytes.length);
        entry.setMode(mode);
        tar.putArchiveEntry(entry);
        tar.write(bytes);
        tar.closeArchiveEntry();
    }

    private void invokeDownloadAndSetupJdk(JdkFetcher fetcher, int jdkVersion, Path extractionDir) throws Exception {
        Method method = JdkFetcher.class.getDeclaredMethod("downloadAndSetupJdk", int.class, Path.class);
        method.setAccessible(true);
        try {
            method.invoke(fetcher, jdkVersion, extractionDir);
        } catch (InvocationTargetException e) {
            if (e.getCause() instanceof Exception ex) {
                throw ex;
            }
            throw e;
        }
    }

    private void invokeExtractTarGz(Path tarGz, Path extractionDir) throws Exception {
        invokePrivate("extractTarGz", tarGz, extractionDir);
    }

    private void invokeExtractZip(Path zipFile, Path extractionDir) throws Exception {
        invokePrivate("extractZip", zipFile, extractionDir);
    }

    @Test
    void extractTarGzRejectsPathTraversalEntry() throws Exception {
        Path tarGz = tempDir.resolve("traversal.tar.gz");
        try (OutputStream fos = Files.newOutputStream(tarGz);
                GZIPOutputStream gzip = new GZIPOutputStream(fos);
                TarArchiveOutputStream tar = new TarArchiveOutputStream(gzip)) {
            putFile(tar, "jdk-17/../../escaped.txt", "bad", MODE_FILE_644);
        }

        Path extractionDir = tempDir.resolve("extracted-tar");
        Files.createDirectories(extractionDir);

        IOException error = assertThrows(IOException.class, () -> invokeExtractTarGz(tarGz, extractionDir));
        assertTrue(error.getMessage().contains("escapes target directory"), error.getMessage());
        assertFalse(Files.exists(tempDir.resolve("escaped.txt")));
    }

    @Test
    void extractZipRejectsPathTraversalEntry() throws Exception {
        Path zipFile = tempDir.resolve("traversal.zip");
        try (OutputStream fos = Files.newOutputStream(zipFile);
                ZipOutputStream zip = new ZipOutputStream(fos)) {
            zip.putNextEntry(new ZipEntry("jdk-17/../../escaped.txt"));
            zip.write("bad".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }

        Path extractionDir = tempDir.resolve("extracted-zip");
        Files.createDirectories(extractionDir);

        IOException error = assertThrows(IOException.class, () -> invokeExtractZip(zipFile, extractionDir));
        assertTrue(error.getMessage().contains("escapes target directory"), error.getMessage());
        assertFalse(Files.exists(tempDir.resolve("escaped.txt")));
    }

    @Test
    void extractTarGzRejectsSingleSegmentEntry() throws Exception {
        Path tarGz = tempDir.resolve("single-segment.tar.gz");
        try (OutputStream fos = Files.newOutputStream(tarGz);
                GZIPOutputStream gzip = new GZIPOutputStream(fos);
                TarArchiveOutputStream tar = new TarArchiveOutputStream(gzip)) {
            putFile(tar, "README.txt", "top-level", MODE_FILE_644);
        }

        Path extractionDir = tempDir.resolve("extracted-single");
        Files.createDirectories(extractionDir);

        IOException error = assertThrows(IOException.class, () -> invokeExtractTarGz(tarGz, extractionDir));
        assertTrue(error.getMessage().contains("Invalid JDK archive entry path"), error.getMessage());
    }

    @Test
    void extractTarGzSkipsNonRegularEntries() throws Exception {
        Path tarGz = tempDir.resolve("non-regular.tar.gz");
        try (OutputStream fos = Files.newOutputStream(tarGz);
                GZIPOutputStream gzip = new GZIPOutputStream(fos);
                TarArchiveOutputStream tar = new TarArchiveOutputStream(gzip)) {
            putFile(tar, "jdk-17/legal/java.base/LICENSE", "license text", MODE_FILE_644);

            TarArchiveEntry symlink = new TarArchiveEntry("jdk-17/legal/java.xml/LICENSE", TarConstants.LF_SYMLINK);
            symlink.setLinkName("../java.base/LICENSE");
            tar.putArchiveEntry(symlink);
            tar.closeArchiveEntry();

            TarArchiveEntry hardlink = new TarArchiveEntry("jdk-17/legal/java.sql/LICENSE", TarConstants.LF_LINK);
            hardlink.setLinkName("jdk-17/legal/java.base/LICENSE");
            tar.putArchiveEntry(hardlink);
            tar.closeArchiveEntry();

            TarArchiveEntry fifo = new TarArchiveEntry("jdk-17/tmp/pipe", TarConstants.LF_FIFO);
            tar.putArchiveEntry(fifo);
            tar.closeArchiveEntry();
        }

        Path extractionDir = tempDir.resolve("extracted-non-regular");
        Files.createDirectories(extractionDir);

        invokeExtractTarGz(tarGz, extractionDir);

        Path realFile = extractionDir.resolve("legal/java.base/LICENSE");
        assertTrue(Files.exists(realFile));
        assertEquals("license text", Files.readString(realFile, StandardCharsets.UTF_8));
        assertFalse(Files.exists(extractionDir.resolve("legal/java.xml/LICENSE")));
        assertFalse(Files.exists(extractionDir.resolve("legal/java.sql/LICENSE")));
        assertFalse(Files.exists(extractionDir.resolve("tmp/pipe")));
    }

    private void invokeSetJavaBinariesPermissions(Path jdkPath) throws Exception {
        invokePrivate("setJavaBinariesPermissions", jdkPath);
    }

    private void invokePrivate(String methodName, Object... args) throws Exception {
        Class<?>[] types = new Class<?>[args.length];
        for (int i = 0; i < args.length; i++) {
            types[i] = Path.class;
        }
        Method method = JdkFetcher.class.getDeclaredMethod(methodName, types);
        method.setAccessible(true);
        JdkFetcher fetcher = new JdkFetcher(tempDir);
        try {
            method.invoke(fetcher, args);
        } catch (InvocationTargetException e) {
            if (e.getCause() instanceof Exception ex) {
                throw ex;
            }
            throw e;
        }
    }

    private static String toRwx(Set<PosixFilePermission> permissions) {
        return PosixFilePermissions.toString(permissions);
    }
}
