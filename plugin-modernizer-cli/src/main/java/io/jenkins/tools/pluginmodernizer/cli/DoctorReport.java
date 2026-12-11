package io.jenkins.tools.pluginmodernizer.cli;

import io.jenkins.tools.pluginmodernizer.core.config.Settings;
import io.jenkins.tools.pluginmodernizer.core.impl.PluginModernizer;
import io.jenkins.tools.pluginmodernizer.core.model.JDK;
import io.jenkins.tools.pluginmodernizer.tui.DoctorCheck;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.apache.maven.artifact.versioning.ComparableVersion;

/**
 * Checks shown by the doctor screen of the terminal UI: the {@code validate} command plus the installed JDKs
 */
public final class DoctorReport {

    private static final String VALIDATION = "Validation";
    private static final String JAVA = "Java";
    private static final String MAVEN = "Maven";
    private static final String GITHUB = "GitHub";
    private static final String CACHE = "Cache";
    private static final String USER_FILES = "User files";
    private static final String JDKS = "JDKs";

    private DoctorReport() {}

    /**
     * Validate the configuration and describe the environment. Calls Maven and GitHub.
     * @param modernizer the modernizer
     * @return the checks in display order
     */
    public static List<DoctorCheck> collect(PluginModernizer modernizer) {
        List<DoctorCheck> checks = new ArrayList<>();
        try {
            modernizer.validate();
            checks.add(DoctorCheck.ok(VALIDATION, "Configuration", "valid"));
        } catch (RuntimeException e) {
            checks.add(DoctorCheck.error(VALIDATION, "Configuration", String.valueOf(e.getMessage())));
        }

        checks.add(DoctorCheck.info(
                JAVA,
                "Runtime",
                "%s (%s)".formatted(System.getProperty("java.version"), System.getProperty("java.vendor"))));
        checks.add(DoctorCheck.info(
                JAVA, "Home", Objects.requireNonNullElse(System.getProperty("java.home"), "none (native image)")));

        checks.add(directory(MAVEN, "Home", modernizer::getMavenHome));
        checks.add(mavenVersion(modernizer));
        checks.add(directory(MAVEN, "Local repository", modernizer::getMavenLocalRepo));

        String owner = value(modernizer::getGithubOwner);
        checks.add(
                owner == null
                        ? DoctorCheck.error(GITHUB, "Owner", "not set, use GH_OWNER or --github-owner")
                        : DoctorCheck.ok(GITHUB, "Owner", owner));
        String sshKey = value(modernizer::getSshPrivateKeyPath);
        checks.add(
                sshKey != null && Files.isRegularFile(Path.of(sshKey))
                        ? DoctorCheck.ok(GITHUB, "SSH key", sshKey)
                        : DoctorCheck.info(GITHUB, "SSH key", "not set, Git operations use the GitHub token"));

        String cache = value(modernizer::getCachePath);
        checks.add(
                cache != null && Files.isDirectory(Path.of(cache))
                        ? DoctorCheck.ok(CACHE, "Path", cache)
                        : DoctorCheck.info(CACHE, "Path", cache + " (created on first use)"));
        checks.add(userDirectory("Settings", Settings.DEFAULT_CONFIG_PATH));
        checks.add(userDirectory("Tasks", Settings.DEFAULT_STATE_PATH));

        checks.addAll(jdkChecks(JDK.all(), JDK::getSdkManHome, jdk -> {
            try {
                return modernizer.getCachedJdkHome(jdk);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }));
        return checks;
    }

    private static DoctorCheck userDirectory(String name, Path path) {
        return Files.isDirectory(path)
                ? DoctorCheck.ok(USER_FILES, name, path.toString())
                : DoctorCheck.info(USER_FILES, name, path + " (created on first use)");
    }

    /**
     * Describe where each JDK comes from. The SDKMAN JDK is used when installed, the cached one otherwise, and a
     * missing JDK is downloaded to the cache on first use.
     * @param jdks the JDKs to describe
     * @param sdkManHome the expected SDKMAN home of a JDK
     * @param cachedHome the JDK home in the cache, if downloaded
     * @return two checks per JDK: SDKMAN and cache
     */
    static List<DoctorCheck> jdkChecks(
            List<JDK> jdks, Function<JDK, Path> sdkManHome, Function<JDK, Optional<Path>> cachedHome) {
        List<DoctorCheck> checks = new ArrayList<>();
        for (JDK jdk :
                jdks.stream().sorted(Comparator.comparingInt(JDK::getMajor)).toList()) {
            String name = "JDK " + jdk.getMajor();
            Path sdkMan = sdkManHome.apply(jdk);
            boolean fromSdkMan = Files.isDirectory(sdkMan);
            if (fromSdkMan) {
                checks.add(DoctorCheck.ok(JDKS, name + " · SDKMAN", describe(sdkMan) + " · used"));
            } else {
                List<String> others = otherSdkManVersions(sdkMan, jdk.getMajor());
                checks.add(DoctorCheck.info(
                        JDKS,
                        name + " · SDKMAN",
                        "%s not installed%s"
                                .formatted(
                                        sdkMan.getFileName(),
                                        others.isEmpty() ? "" : ", found " + String.join(", ", others))));
            }
            Optional<Path> cached;
            try {
                cached = cachedHome.apply(jdk);
            } catch (UncheckedIOException e) {
                checks.add(DoctorCheck.error(JDKS, name + " · cache", "cannot read: " + e.getCause()));
                continue;
            }
            if (cached.isPresent()) {
                checks.add(
                        fromSdkMan
                                ? DoctorCheck.info(JDKS, name + " · cache", describe(cached.get()))
                                : DoctorCheck.ok(JDKS, name + " · cache", describe(cached.get()) + " · used"));
            } else if (fromSdkMan) {
                checks.add(DoctorCheck.info(JDKS, name + " · cache", "not downloaded"));
            } else {
                checks.add(DoctorCheck.warning(JDKS, name + " · cache", "not downloaded, fetched on first use"));
            }
        }
        return checks;
    }

    private static DoctorCheck mavenVersion(PluginModernizer modernizer) {
        String version = value(modernizer::getMavenVersion);
        String minimum = Settings.MAVEN_MINIMAL_VERSION.toString();
        if (version == null || version.equals("unknown")) {
            return DoctorCheck.error(MAVEN, "Version", "unknown (minimum " + minimum + ")");
        }
        return new ComparableVersion(version).compareTo(Settings.MAVEN_MINIMAL_VERSION) < 0
                ? DoctorCheck.error(MAVEN, "Version", version + " is older than " + minimum)
                : DoctorCheck.ok(MAVEN, "Version", version + " (minimum " + minimum + ")");
    }

    private static DoctorCheck directory(String section, String name, Supplier<String> path) {
        String value = value(path);
        if (value == null) {
            return DoctorCheck.error(section, name, "not set");
        }
        return Files.isDirectory(Path.of(value))
                ? DoctorCheck.ok(section, name, value)
                : DoctorCheck.error(section, name, value + " (missing)");
    }

    /**
     * @return the value, or null if it is not set or cannot be computed
     */
    private static String value(Supplier<String> supplier) {
        try {
            return supplier.get();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * @return the Java version from the {@code release} file of a JDK, then its path
     */
    private static String describe(Path home) {
        Path release = home.resolve("release");
        try (Stream<String> lines = Files.lines(release)) {
            return lines.filter(line -> line.startsWith("JAVA_VERSION="))
                    .map(line -> line.substring("JAVA_VERSION=".length()).replace("\"", ""))
                    .findFirst()
                    .map(version -> version + " · " + home)
                    .orElse(home.toString());
        } catch (IOException | UncheckedIOException e) {
            return home.toString();
        }
    }

    /**
     * @return the SDKMAN candidates of the same major version, which the modernizer does not use
     */
    private static List<String> otherSdkManVersions(Path sdkManHome, int major) {
        Path candidates = sdkManHome.getParent();
        if (candidates == null || !Files.isDirectory(candidates)) {
            return List.of();
        }
        try (Stream<Path> entries = Files.list(candidates)) {
            return entries.map(entry -> entry.getFileName().toString())
                    .filter(entry -> entry.startsWith(major + ".") || entry.startsWith(major + "-"))
                    .sorted()
                    .toList();
        } catch (IOException e) {
            return List.of();
        }
    }
}
