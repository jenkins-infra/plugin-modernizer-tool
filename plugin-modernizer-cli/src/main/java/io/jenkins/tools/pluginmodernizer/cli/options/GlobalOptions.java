package io.jenkins.tools.pluginmodernizer.cli.options;

import io.jenkins.tools.pluginmodernizer.cli.VersionProvider;
import io.jenkins.tools.pluginmodernizer.core.config.Config;
import io.jenkins.tools.pluginmodernizer.core.config.Settings;
import io.jenkins.tools.pluginmodernizer.core.model.ModernizerException;
import java.nio.file.Path;
import picocli.CommandLine;

/**
 * Global options for all commands
 * TODO: Need cleanup and move some option to specific subcommand
 */
@CommandLine.Command(
        synopsisHeading = "%nUsage:%n",
        descriptionHeading = "%nDescription:%n",
        parameterListHeading = "%nParameters:%n",
        optionListHeading = "%nOptions:%n",
        commandListHeading = "%nCommands:%n")
public class GlobalOptions implements IOption {

    private static GlobalOptions instance;

    private GlobalOptions() {}

    // Static method to get the singleton instance
    public static synchronized GlobalOptions getInstance() {
        if (instance == null) {
            instance = new GlobalOptions();
        }
        return instance;
    }
    // reset to default
    public static void reset() {
        instance = null;
    }

    @CommandLine.Option(
            names = {"--debug"},
            description = "Enable debug logging.")
    private boolean debug;

    @CommandLine.Option(
            names = {"--allow-deprecated-plugins"},
            description = "Allow modernization of deprecated plugins (use with caution).")
    private boolean allowDeprecatedPlugins = false;

    @CommandLine.Option(
            names = {"--cache-path"},
            description = "Path to the cache directory.")
    private Path cachePath = Settings.DEFAULT_CACHE_PATH;

    @CommandLine.Option(
            names = {"--maven-home"},
            description = "Path to the Maven Home directory.")
    private Path mavenHome = Settings.DEFAULT_MAVEN_HOME;

    @CommandLine.Option(
            names = {"--maven-local-repo"},
            description = "Path to the Maven local repository.")
    private Path mavenLocalRepo = Settings.DEFAULT_MAVEN_LOCAL_REPO;

    private int mavenTimeoutMinutes = Settings.DEFAULT_MAVEN_TIMEOUT_MINUTES;

    /**
     * Set and validate how long a single Maven build may run
     * @param mavenTimeoutMinutes Timeout in minutes (must be non-negative, 0 never stops a build)
     */
    @CommandLine.Option(
            names = {"--maven-timeout"},
            description =
                    "Maximum time in minutes a single Maven build may run before it is stopped and the plugin is marked as failed. Use 0 to never stop a build. Defaults to 60.")
    public void setMavenTimeoutMinutes(int mavenTimeoutMinutes) {
        if (mavenTimeoutMinutes < 0) {
            throw new CommandLine.ParameterException(new CommandLine(this), "--maven-timeout must be non-negative");
        }
        this.mavenTimeoutMinutes = mavenTimeoutMinutes;
    }

    /**
     * Create a new config build for the global options
     */
    @Override
    public void config(Config.Builder builder) {
        Config.setDebug(debug);
        builder.withVersion(getVersion())
                .withCachePath(
                        !cachePath.endsWith(Settings.CACHE_SUBDIR)
                                ? cachePath.resolve(Settings.CACHE_SUBDIR)
                                : cachePath)
                .withMavenHome(mavenHome)
                .withMavenLocalRepo(mavenLocalRepo)
                .withMavenTimeoutMinutes(mavenTimeoutMinutes)
                .withAllowDeprecatedPlugins(allowDeprecatedPlugins);
    }

    /**
     * Get the version from the pom.properties
     * @return Version string
     */
    private String getVersion() {
        try {
            return new VersionProvider().getMavenVersion();
        } catch (Exception e) {
            throw new ModernizerException("Failed to get version from pom.properties", e);
        }
    }
}
