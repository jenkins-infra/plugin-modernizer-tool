package io.jenkins.tools.pluginmodernizer.core.utils;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import io.jenkins.tools.pluginmodernizer.core.config.Settings;
import io.jenkins.tools.pluginmodernizer.core.model.ModernizerException;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.archivers.tar.TarConstants;
import org.apache.commons.io.FileUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A utility class for fetching the latest JDK releases from the Adoptium GitHub repository.
 */
@SuppressFBWarnings(value = "PATH_TRAVERSAL_IN", justification = "false, positive")
public class JdkFetcher {
    private static final Logger LOG = LoggerFactory.getLogger(JdkFetcher.class);

    private final Path cacheDir;

    /** Last HTTP status from the Adoptium releases API, used for error messages. */
    private int lastReleasesHttpStatus;

    public JdkFetcher(Path cacheDir) {
        this.cacheDir = cacheDir;
    }

    /**
     * Gets the path to the JDK directory for the specified JDK version. If the JDK is not already downloaded,
     * it triggers the download and setup process.
     *
     * @param jdkVersion The version of the JDK (e.g., 8).
     * @return The path to the JDK directory.
     * @throws IOException          If an I/O error occurs.
     * @throws InterruptedException If the operation is interrupted.
     */
    public Path getJdkPath(int jdkVersion) throws IOException, InterruptedException {
        Path cachePath = getJdkDirectoryPath(jdkVersion);
        Path jdkHome = resolveJdkHome(cachePath);
        if (jdkHome == null) {
            if (Files.exists(cachePath)) {
                LOG.warn("Removing unusable JDK cache at {}", cachePath);
                FileUtils.deleteDirectory(cachePath.toFile());
            }
            downloadAndSetupJdk(jdkVersion, cachePath);
            jdkHome = resolveJdkHome(cachePath);
        }
        if (jdkHome == null) {
            throw new IOException("JDK " + jdkVersion + " is not usable after download and extraction at " + cachePath);
        }

        LOG.info("Resolved JDK Path for version {}: {}", jdkVersion, jdkHome);

        return jdkHome;
    }

    /**
     * Find a JDK already downloaded to the cache, without downloading it.
     *
     * @param jdkVersion The version of the JDK (e.g., 8).
     * @return The JDK home, or empty if the JDK is not in the cache
     * @throws IOException If an I/O error occurs.
     */
    public Optional<Path> findCachedJdk(int jdkVersion) throws IOException {
        return Optional.ofNullable(resolveJdkHome(getJdkDirectoryPath(jdkVersion)));
    }

    /**
     * Resolves the JDK home directory within an extraction or cache directory.
     *
     * @param jdkDirectory The JDK cache or extraction directory
     * @return The JDK home, or null if no {@code bin} directory was found
     */
    Path resolveJdkHome(Path jdkDirectory) throws IOException {
        if (!Files.isDirectory(jdkDirectory)) {
            return null;
        }
        if (Files.isDirectory(jdkDirectory.resolve("bin"))) {
            return jdkDirectory;
        }
        Path macOsHome = jdkDirectory.resolve("Contents").resolve("Home");
        if (Files.isDirectory(macOsHome.resolve("bin"))) {
            return macOsHome;
        }
        return null;
    }

    /**
     * Downloads and extracts the JDK for the specified version. The method determines the appropriate extraction
     * method based on the operating system.
     *
     * @param jdkVersion The version of the JDK (e.g., "8").
     * @param extractionDir The directory where the JDK will be extracted.
     * @throws IOException          If an I/O error occurs.
     * @throws InterruptedException If the operation is interrupted.
     */
    private void downloadAndSetupJdk(int jdkVersion, Path extractionDir) throws IOException, InterruptedException {
        if (needsRosetta(jdkVersion)) {
            if (!isRosettaInstalled()) {
                throw new IOException(
                        "There is no JDK " + jdkVersion
                                + " for Apple silicon and the x64 build needs Rosetta. Install it with: softwareupdate --install-rosetta");
            }
            LOG.info("There is no JDK {} for Apple silicon, using the x64 build with Rosetta", jdkVersion);
        }
        LOG.info("Downloading the JDK...");
        lastReleasesHttpStatus = 0;
        Path downloadedFile = downloadJdk(jdkVersion);
        if (downloadedFile == null) {
            if (lastReleasesHttpStatus == 401 || lastReleasesHttpStatus == 403 || lastReleasesHttpStatus == 429) {
                throw new IOException(githubReleasesFetchFailureMessage(lastReleasesHttpStatus));
            }
            throw new IOException("No downloadable JDK release found for version " + jdkVersion);
        }
        LOG.info("Download successful");

        LOG.info("Extracting...");
        // Extract next to the JDK directory and move it into place only once the JDK is complete. A download or
        // extraction that stops half way must not leave a directory with bin that later runs reuse as a JDK.
        Path partialDir = extractionDir.resolveSibling(extractionDir.getFileName() + ".partial");
        FileUtils.deleteDirectory(partialDir.toFile());
        Files.createDirectories(partialDir);
        try {
            String os = getOSName();
            if (os.contains("windows")) {
                extractZip(downloadedFile, partialDir);
            } else if (os.contains("linux") || os.contains("mac")) {
                extractTarGz(downloadedFile, partialDir);
                LOG.info("Setting executable permissions for files in bin directory");
                setJavaBinariesPermissions(partialDir);
            }
            if (resolveJdkHome(partialDir) == null) {
                throw new IOException("JDK archive extraction did not produce a bin directory under " + extractionDir);
            }
            Files.move(partialDir, extractionDir);
        } finally {
            FileUtils.deleteDirectory(partialDir.toFile());
        }
        LOG.info("Extraction successful");
    }

    /**
     * Gets the directory path for the specified JDK version in the cache directory.
     *
     * @param jdkVersion The version of the JDK (e.g., "8").
     * @return The path to the JDK directory.
     */
    private Path getJdkDirectoryPath(int jdkVersion) {
        return cacheDir.resolve(".jdks").resolve("plugin-modernizer-jdk-" + jdkVersion);
    }

    /**
     * Downloads the JDK for the specified version from the appropriate URL and saves it to the local directory.
     *
     * @param jdkVersion The version of the JDK (e.g., "8").
     * @return The path to the downloaded JDK file.
     * @throws IOException          If an I/O error occurs.
     * @throws InterruptedException If the operation is interrupted.
     */
    @SuppressFBWarnings(value = "URLCONNECTION_SSRF_FD", justification = "false positive")
    Path downloadJdk(int jdkVersion) throws IOException, InterruptedException {
        String downloadUrl = fetchLatestReleaseUrl(jdkVersion);
        if (downloadUrl != null) {
            Path downloadPath = cacheDir.resolve(".jdks").resolve("jdk" + jdkVersion + getExtension(downloadUrl));
            Path parentPath = downloadPath.getParent();
            if (parentPath != null) {
                Files.createDirectories(parentPath);
            }

            try (InputStream in = URI.create(downloadUrl).toURL().openStream()) {
                Files.copy(in, downloadPath, StandardCopyOption.REPLACE_EXISTING);
            }
            return downloadPath;
        }
        return null;
    }

    /**
     * Determines the file extension based on the URL.
     *
     * @param url The URL of the JDK download.
     * @return The file extension (e.g., ".zip" or ".tar.gz").
     */
    private String getExtension(String url) {
        return url.toLowerCase().endsWith(".zip") ? ".zip" : ".tar.gz";
    }

    /**
     * Fetches the latest release download URL for a specified JDK version and OS.
     *
     * @param jdkVersion The version of the JDK (e.g., "8").
     * @return The download URL of the latest release, or null if not found.
     * @throws IOException          If an I/O error occurs.
     * @throws InterruptedException If the operation is interrupted.
     */
    private String fetchLatestReleaseUrl(int jdkVersion) throws IOException, InterruptedException {
        String latestUrl =
                String.format("%s/temurin%s-binaries/releases", Settings.ADOPTIUM_GITHUB_API_URL, jdkVersion);
        URI releasesUri = URI.create(latestUrl);
        HttpClient client = HttpClient.newHttpClient();
        HttpRequest.Builder requestBuilder = HttpRequest.newBuilder().uri(releasesUri);
        applyGithubAuthorization(requestBuilder, releasesUri);
        HttpRequest request = requestBuilder.build();

        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        int statusCode = response.statusCode();
        if (statusCode == 401 && Settings.GITHUB_TOKEN != null && !Settings.GITHUB_TOKEN.isBlank()) {
            LOG.warn(
                    "GitHub API returned 401 for Adoptium releases with the configured token; retrying without Authorization");
            HttpRequest anonymousRequest =
                    HttpRequest.newBuilder().uri(releasesUri).build();
            response = client.send(anonymousRequest, HttpResponse.BodyHandlers.ofString());
            statusCode = response.statusCode();
        }
        if (statusCode == 200) {
            JsonArray releases = JsonParser.parseString(response.body()).getAsJsonArray();
            for (JsonElement releaseElement : releases) {
                JsonObject release = releaseElement.getAsJsonObject();
                JsonArray assets = release.getAsJsonArray("assets");
                String url = getDownloadUrl(assets, jdkVersion);
                if (url != null) {
                    return url;
                }
            }
            return null;
        }
        if (statusCode == 401 || statusCode == 403 || statusCode == 429) {
            lastReleasesHttpStatus = statusCode;
            LOG.error("Failed to fetch releases. HTTP Status Code: {}", statusCode);
            return null;
        }
        LOG.error("Failed to fetch releases. HTTP Status Code: {}", statusCode);
        return null;
    }

    /**
     * Attach GitHub API authentication when the configured API host is the public GitHub API.
     */
    static void applyGithubAuthorization(HttpRequest.Builder requestBuilder, URI requestUri) {
        if (Settings.GITHUB_TOKEN == null || Settings.GITHUB_TOKEN.isBlank()) {
            return;
        }
        if (!"api.github.com".equalsIgnoreCase(Settings.GITHUB_API_URL.getHost())) {
            return;
        }
        if (!"api.github.com".equalsIgnoreCase(requestUri.getHost())) {
            return;
        }
        requestBuilder
                .header("Authorization", "Bearer " + Settings.GITHUB_TOKEN)
                .header("Accept", "application/vnd.github+json");
    }

    static String githubReleasesFetchFailureMessage(int statusCode) {
        return "Failed to fetch JDK releases from GitHub (HTTP "
                + statusCode
                + "). GitHub API rate limit may be exceeded without authentication; set GH_TOKEN, GITHUB_TOKEN, or PLUGIN_MODERNIZER_GH_TOKEN.";
    }

    /**
     * Finds the download URL for the JDK based on the JDK version and operating system.
     *
     * @param assets     A JSON array of assets from a GitHub release.
     * @param jdkVersion The version of the JDK (e.g., "8").
     * @return The download URL if a matching asset is found, otherwise null.
     */
    private String getDownloadUrl(JsonArray assets, int jdkVersion) {
        String jdkFileName = buildJDKFileName(jdkVersion);
        for (JsonElement element : assets) {
            JsonObject asset = element.getAsJsonObject();
            String name = asset.get("name").getAsString();
            if (name.toLowerCase().contains(jdkFileName.toLowerCase())
                    && (name.toLowerCase().endsWith(".zip")
                            || name.toLowerCase().endsWith(".tar.gz"))) {
                return asset.get("browser_download_url").getAsString();
            }
        }
        return null;
    }

    /**
     * Constructs the JDK file name based on the version and operating system.
     *
     * @param jdkVersion The version of the JDK (e.g., "17").
     * @return The constructed JDK file name.
     * @throws IllegalArgumentException If the JDK version or OS is null or empty.
     */
    public String buildJDKFileName(int jdkVersion) {
        String os = getOSName();
        String normalizedOS = normalizeOS(os);
        String architecture = needsRosetta(jdkVersion) ? "x64" : getArchitecture();
        return String.format("OpenJDK%sU-jdk_%s_%s_hotspot_%s", jdkVersion, architecture, normalizedOS, jdkVersion);
    }

    /**
     * Temurin publishes no JDK 8 for macOS on aarch64, so Apple silicon has to run the x64 build with Rosetta.
     *
     * @param jdkVersion The version of the JDK.
     * @return True if only the x64 build can be used on this machine.
     */
    private boolean needsRosetta(int jdkVersion) {
        return jdkVersion == 8 && "mac".equals(normalizeOS(getOSName())) && "aarch64".equals(getArchitecture());
    }

    /**
     * Checks whether Rosetta is installed.
     *
     * @return True if x64 binaries can run on Apple silicon.
     */
    @SuppressFBWarnings(value = "DMI_HARDCODED_ABSOLUTE_FILENAME", justification = "fixed location on macOS")
    boolean isRosettaInstalled() {
        return Files.exists(Path.of("/Library/Apple/usr/libexec/oah/libRosettaRuntime"));
    }

    /**
     * Normalizes the operating system string to match expected formats.
     *
     * @param os The operating system input (e.g., "Windows 11", "Mac OS X", "Linux").
     * @return The normalized OS string (e.g., "windows", "mac", "linux").
     * @throws IllegalArgumentException If the OS is not supported.
     */
    private String normalizeOS(String os) {
        String normalizedOS = os.toLowerCase().trim();
        if (normalizedOS.contains("windows")) {
            return "windows";
        } else if (normalizedOS.contains("mac") || normalizedOS.contains("os x") || normalizedOS.contains("macos")) {
            return "mac";
        } else if (normalizedOS.contains("linux")) {
            return "linux";
        } else {
            throw new ModernizerException("Unsupported OS: " + os);
        }
    }

    /**
     * Gets the operating system name from system properties.
     *
     * @return The operating system name (e.g., "Windows", "Linux", "Mac OS X").
     */
    String getOSName() {
        return System.getProperty("os.name").toLowerCase();
    }

    /**
     * Determines the architecture of the underlying system.
     *
     * @return The architecture (e.g., "x64", "aarch64").
     */
    String getArchitecture() {
        String arch = System.getProperty("os.arch").toLowerCase();
        if (arch.contains("amd64") || arch.contains("x86_64")) {
            return "x64";
        } else if (arch.contains("aarch64") || arch.contains("arm64")) {
            return "aarch64";
        } else {
            throw new ModernizerException("Unsupported architecture: " + arch);
        }
    }

    /**
     * Extracts a ZIP file to the specified directory without nested directories.
     *
     * @param zipFile     The path to the ZIP file.
     * @param extractionDir The directory to extract the files into.
     * @throws IOException If an I/O error occurs.
     */
    private void extractZip(Path zipFile, Path extractionDir) throws IOException {
        try (ZipInputStream zipIn = new ZipInputStream(Files.newInputStream(zipFile))) {
            ZipEntry entry;
            while ((entry = zipIn.getNextEntry()) != null) {
                if (!entry.isDirectory()) {
                    extractFile(entry.getName(), zipIn, extractionDir);
                }
                zipIn.closeEntry();
            }
        }
        Files.delete(zipFile);
    }

    /**
     * Extracts a TAR.GZ file to the specified directory without nested directories.
     *
     * @param tarGzFile   The path to the TAR.GZ file.
     * @param extractionDir The directory to extract the files into.
     * @throws IOException If an I/O error occurs.
     */
    private void extractTarGz(Path tarGzFile, Path extractionDir) throws IOException {
        try (InputStream fileStream = Files.newInputStream(tarGzFile);
                InputStream gzipStream = new GZIPInputStream(fileStream);
                TarArchiveInputStream tarStream = new TarArchiveInputStream(gzipStream)) {

            TarArchiveEntry entry;
            while ((entry = tarStream.getNextEntry()) != null) {
                if (entry.isDirectory()) {
                    continue;
                }
                if (!isRegularFile(entry)) {
                    LOG.debug("Skipping non-regular entry in JDK archive: {}", entry.getName());
                    continue;
                }
                extractFile(entry.getName(), tarStream, extractionDir, entry.getMode());
            }
        }
        Files.delete(tarGzFile);
    }

    /**
     * Checks whether a tar entry is a regular file.
     * Unlike {@link TarArchiveEntry#isFile()}, which in Commons Compress also returns {@code true}
     * for non-directory entries such as symlinks, hard links, and FIFOs, this checks the tar link flag directly.
     */
    private static boolean isRegularFile(TarArchiveEntry entry) {
        byte linkFlag = entry.getLinkFlag();
        return linkFlag == TarConstants.LF_NORMAL || linkFlag == TarConstants.LF_OLDNORM;
    }

    /**
     * Extracts a file from an input stream to the specified directory without nested directories.
     *
     * @param entryName     The name of the entry in the archive.
     * @param inputStream   The input stream from which the file data will be read.
     * @param extractionDir The directory to extract the file into.
     * @throws IOException If an I/O error occurs.
     */
    private void extractFile(String entryName, InputStream inputStream, Path extractionDir) throws IOException {
        extractFile(entryName, inputStream, extractionDir, null);
    }

    /**
     * Extracts a file from an input stream to the specified directory without nested directories.
     *
     * @param entryName     The name of the entry in the archive.
     * @param inputStream   The input stream from which the file data will be read.
     * @param extractionDir The directory to extract the file into.
     * @param unixMode      Optional POSIX mode from the archive entry (for example {@link TarArchiveEntry#getMode()}).
     *                      When present, those permissions are applied after copy so executables such as
     *                      {@code lib/jspawnhelper} keep the {@code +x} bit stored in the tarball.
     * @throws IOException If an I/O error occurs.
     */
    private void extractFile(String entryName, InputStream inputStream, Path extractionDir, Integer unixMode)
            throws IOException {
        Path entryPath = Paths.get(entryName);
        if (entryPath.getNameCount() < 2) {
            throw new IOException("Invalid JDK archive entry path: " + entryName);
        }
        Path strippedPath = entryPath.subpath(1, entryPath.getNameCount());

        Path normalizedExtractionDir = extractionDir.toAbsolutePath().normalize();
        Path filePath = normalizedExtractionDir.resolve(strippedPath).normalize();
        if (!filePath.startsWith(normalizedExtractionDir) || filePath.equals(normalizedExtractionDir)) {
            throw new IOException("JDK archive entry escapes target directory: " + entryName);
        }
        Path parentPath = filePath.getParent();
        if (parentPath != null) {
            Files.createDirectories(parentPath);
        }
        Files.copy(inputStream, filePath, StandardCopyOption.REPLACE_EXISTING);
        if (unixMode != null) {
            applyPosixPermissions(filePath, unixMode);
        }
    }

    /**
     * Applies POSIX permission bits from a Unix file mode (as stored in a tar header).
     *
     * @param filePath The extracted file.
     * @param unixMode The mode from {@link TarArchiveEntry#getMode()}, which may include file-type bits.
     * @throws IOException If permissions cannot be set on a POSIX file system.
     */
    private void applyPosixPermissions(Path filePath, int unixMode) throws IOException {
        if (!filePath.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            return;
        }
        Files.setPosixFilePermissions(filePath, posixPermissionsFromUnixMode(unixMode));
    }

    /**
     * Converts a Unix mode (octal permission bits, optionally with file-type bits) to NIO POSIX permissions.
     *
     * @param unixMode The mode from a tar entry.
     * @return The corresponding permission set.
     */
    private static Set<PosixFilePermission> posixPermissionsFromUnixMode(int unixMode) {
        int mode = unixMode & 0777;
        Set<PosixFilePermission> permissions = EnumSet.noneOf(PosixFilePermission.class);
        if ((mode & 0400) != 0) {
            permissions.add(PosixFilePermission.OWNER_READ);
        }
        if ((mode & 0200) != 0) {
            permissions.add(PosixFilePermission.OWNER_WRITE);
        }
        if ((mode & 0100) != 0) {
            permissions.add(PosixFilePermission.OWNER_EXECUTE);
        }
        if ((mode & 0040) != 0) {
            permissions.add(PosixFilePermission.GROUP_READ);
        }
        if ((mode & 0020) != 0) {
            permissions.add(PosixFilePermission.GROUP_WRITE);
        }
        if ((mode & 0010) != 0) {
            permissions.add(PosixFilePermission.GROUP_EXECUTE);
        }
        if ((mode & 0004) != 0) {
            permissions.add(PosixFilePermission.OTHERS_READ);
        }
        if ((mode & 0002) != 0) {
            permissions.add(PosixFilePermission.OTHERS_WRITE);
        }
        if ((mode & 0001) != 0) {
            permissions.add(PosixFilePermission.OTHERS_EXECUTE);
        }
        return permissions;
    }

    /**
     * Sets executable permissions on all binaries located in the /bin folder of the JDK,
     * and on {@code lib/jspawnhelper} which the JVM uses to posix_spawn child processes.
     *
     * @param jdkPath The path to the JDK directory.
     */
    @SuppressFBWarnings(value = "OVERLY_PERMISSIVE_FILE_PERMISSION", justification = "bin requires to be executable")
    private void setJavaBinariesPermissions(Path jdkPath) {
        Path binDir = jdkPath.resolve("bin");

        if (!Files.isDirectory(binDir)) {
            Path macOsBinDir = jdkPath.resolve("Contents").resolve("Home").resolve("bin");
            if (Files.isDirectory(macOsBinDir)) {
                binDir = macOsBinDir;
            } else {
                LOG.error("The bin directory does not exist: {}", binDir);
                return;
            }
        }

        if (!binDir.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            LOG.error("POSIX file attribute views are not supported on this file system.");
            return;
        }

        Set<PosixFilePermission> executablePermissions = PosixFilePermissions.fromString("rwxr-xr-x");

        try (Stream<Path> files = Files.list(binDir)) {
            files.filter(Files::isRegularFile).forEach(file -> setExecutablePermissions(file, executablePermissions));
        } catch (IOException e) {
            LOG.error("Failed to list files in directory {}: {}", binDir, e.getMessage());
        }

        Path jdkHome = binDir.getParent();
        if (jdkHome != null) {
            Path jspawnhelper = jdkHome.resolve("lib").resolve("jspawnhelper");
            if (Files.isRegularFile(jspawnhelper)) {
                setExecutablePermissions(jspawnhelper, executablePermissions);
            }
        }
    }

    /**
     * Sets POSIX permissions on a file, logging and continuing if the operation fails.
     *
     * @param file        The file to update.
     * @param permissions The permissions to apply.
     */
    private void setExecutablePermissions(Path file, Set<PosixFilePermission> permissions) {
        try {
            Files.setPosixFilePermissions(file, permissions);
        } catch (IOException e) {
            LOG.error("Failed to set executable permissions for {}: {}", file, e.getMessage());
        }
    }
}
