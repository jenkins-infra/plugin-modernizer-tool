package io.jenkins.tools.pluginmodernizer.core.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import com.fasterxml.jackson.dataformat.yaml.YAMLParser;
import edu.umd.cs.findbugs.annotations.NonNull;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import io.jenkins.tools.pluginmodernizer.core.model.ModernizerException;
import io.jenkins.tools.pluginmodernizer.core.model.Plugin;
import io.jenkins.tools.pluginmodernizer.core.model.Recipe;
import java.io.IOException;
import java.io.InputStream;
import java.net.MalformedURLException;
import java.net.URL;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import org.apache.maven.artifact.versioning.ComparableVersion;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class Settings {

    private static final Logger LOG = LoggerFactory.getLogger(Settings.class);

    public static final URL DEFAULT_UPDATE_CENTER_URL;

    public static final URL DEFAULT_PLUGIN_VERSIONS;

    public static final URL DEFAULT_PLUGINS_STATS_INSTALLATIONS_URL;

    public static final URL DEFAULT_HEALTH_SCORE_URL;

    /**
     * Permissions of GitHub users on the jenkinsci repositories
     */
    public static final URL DEFAULT_GITHUB_PERMISSIONS_REPORT_URL;

    public static final URL OPT_OUT_PLUGINS_URL;

    public static final URL GITHUB_API_URL;

    public static final Path DEFAULT_CACHE_PATH;
    public static final String CACHE_SUBDIR = "jenkins-plugin-modernizer-cli";

    /**
     * User settings, such as the theme of the terminal UI. Unlike the cache, never removed by the cleanup command.
     */
    public static final Path DEFAULT_CONFIG_PATH;

    /**
     * State kept between two sessions, such as the tasks of the terminal UI and their logs. Unlike the cache, never
     * removed by the cleanup command.
     */
    public static final Path DEFAULT_STATE_PATH;

    public static final Path DEFAULT_MAVEN_HOME;

    public static final Path DEFAULT_MAVEN_LOCAL_REPO;

    public static final String MAVEN_REWRITE_PLUGIN_VERSION;

    public static final String GITHUB_TOKEN;

    public static final Path SSH_PRIVATE_KEY;

    public static final String GITHUB_OWNER;

    /**
     * Jenkins account ID of the maintainer, from PLUGIN_MODERNIZER_MAINTAINER
     */
    public static final String PLUGIN_MAINTAINER;

    public static final Path GITHUB_APP_PRIVATE_KEY_FILE;

    public static final String GITHUB_METADATA_REPOSITORY = "metadata-plugin-modernizer";

    public static final String ORGANIZATION = getTargetOrganisation();

    public static final String METADATA_ORGANISATION = getMetadataTargetOrganisation();

    public static final String RECIPE_DATA_YAML_PATH = "META-INF/rewrite/recipes.yml";

    public static final String RECIPE_FQDN_PREFIX = "io.jenkins.tools.pluginmodernizer";

    public static final Double PLUGIN_LOW_SCORE_THRESHOLD = 80.0;

    public static final Predicate<String> JENKINS_VERSION_LTS_PATTERN =
            Pattern.compile("^\\d\\.(\\d+)\\.\\d$").asPredicate();

    public static final String ADOPTIUM_GITHUB_API_URL = "https://api.github.com/repos/adoptium";

    public static final ComparableVersion MAVEN_MINIMAL_VERSION = new ComparableVersion("3.9.14");

    public static final String REMEDIATION_PLUGIN_PARENT_VERSION;

    /**
     * Default jenkins.version of the remediation plugin parent, the oldest core the remediated pom builds against
     */
    public static final String REMEDIATION_JENKINS_VERSION;

    public static final List<Recipe> AVAILABLE_RECIPES;

    public static final Recipe FETCH_METADATA_RECIPE;

    private Settings() {}

    static {
        String userBaseDir = System.getProperty("user.home");
        if (userBaseDir == null) {
            userBaseDir = System.getProperty("user.dir");
        }

        String cacheDirFromEnv = System.getenv("CACHE_DIR");
        if (cacheDirFromEnv == null) {
            DEFAULT_CACHE_PATH = Paths.get(userBaseDir, ".cache", CACHE_SUBDIR);
        } else {
            DEFAULT_CACHE_PATH = Paths.get(cacheDirFromEnv, CACHE_SUBDIR);
        }
        DEFAULT_CONFIG_PATH = userDirectory("CONFIG_DIR", "XDG_CONFIG_HOME", Paths.get(userBaseDir, ".config"));
        DEFAULT_STATE_PATH = userDirectory("STATE_DIR", "XDG_STATE_HOME", Paths.get(userBaseDir, ".local", "state"));
        DEFAULT_MAVEN_HOME = getDefaultMavenHome();
        DEFAULT_MAVEN_LOCAL_REPO = getDefaultMavenLocalRepo();
        MAVEN_REWRITE_PLUGIN_VERSION = getRewritePluginVersion();
        String sshPrivateKey = System.getenv("SSH_PRIVATE_KEY");
        if (sshPrivateKey != null) {
            SSH_PRIVATE_KEY = Paths.get(sshPrivateKey);
        } else {
            SSH_PRIVATE_KEY = Paths.get(userBaseDir, ".ssh", "id_rsa");
        }

        GITHUB_TOKEN = getGithubToken();
        GITHUB_OWNER = getGithubOwner();
        PLUGIN_MAINTAINER = System.getenv("PLUGIN_MODERNIZER_MAINTAINER");
        GITHUB_APP_PRIVATE_KEY_FILE = getGithubAppPrivateKeyFile();
        try {
            DEFAULT_UPDATE_CENTER_URL = getUpdateCenterUrl();
        } catch (MalformedURLException e) {
            throw new ModernizerException("Invalid URL format", e);
        }
        try {
            DEFAULT_PLUGIN_VERSIONS = getPluginVersions();
        } catch (MalformedURLException e) {
            throw new ModernizerException("Invalid URL format", e);
        }
        try {
            DEFAULT_HEALTH_SCORE_URL = getHealthScoreUrl();
            DEFAULT_GITHUB_PERMISSIONS_REPORT_URL = getGithubPermissionsReportUrl();
        } catch (MalformedURLException e) {
            throw new ModernizerException("Invalid URL format", e);
        }
        try {
            DEFAULT_PLUGINS_STATS_INSTALLATIONS_URL = getPluginsStatsInstallationsUrl();
        } catch (MalformedURLException e) {
            throw new ModernizerException("Invalid URL format", e);
        }
        try {
            OPT_OUT_PLUGINS_URL = getOptOutPluginsUrl();
        } catch (MalformedURLException e) {
            throw new ModernizerException("Invalid URL format", e);
        }
        try {
            GITHUB_API_URL = getGithubApiUrl();
        } catch (MalformedURLException e) {
            throw new ModernizerException("Invalid URL format", e);
        }

        REMEDIATION_PLUGIN_PARENT_VERSION = getRemediationPluginParentVersion();
        REMEDIATION_JENKINS_VERSION = readProperty("remediation.jenkins.version", "versions.properties");

        // Get recipes module
        try (InputStream inputStream = Settings.class.getResourceAsStream("/" + Settings.RECIPE_DATA_YAML_PATH)) {
            ObjectMapper mapper = new ObjectMapper(new YAMLFactory());
            YAMLFactory yamlFactory = new YAMLFactory();
            YAMLParser yamlParser = yamlFactory.createParser(inputStream);
            List<Recipe> recipes = new ArrayList<>();
            while (yamlParser.nextToken() != null) {
                Recipe recipe = mapper.readValue(yamlParser, Recipe.class);
                if (recipe.getTags().contains("condition")
                        || recipe.getName().contains(".conditions.")
                        || recipe.getTags().contains("wip")) {
                    continue;
                }
                recipes.add(recipe);
            }
            AVAILABLE_RECIPES = recipes;

        } catch (IOException e) {
            LOG.error("Error reading recipes", e);
            throw new ModernizerException("Error reading recipes", e);
        }

        FETCH_METADATA_RECIPE = AVAILABLE_RECIPES.stream()
                .filter(recipe -> recipe.getName().equals("io.jenkins.tools.pluginmodernizer.FetchMetadata"))
                .findFirst()
                .orElseThrow(() ->
                        new ModernizerException("io.jenkins.tools.pluginmodernizer.FetchMetadata recipe not found"));
    }

    /**
     * Directory of the modernizer in a base directory chosen from the environment
     * @param variable variable of the modernizer, like {@code CACHE_DIR}
     * @param xdgVariable XDG base directory variable, used when the modernizer variable is not set
     * @param fallback base directory when no variable is set
     * @return the {@link #CACHE_SUBDIR} directory in the base directory
     */
    @SuppressFBWarnings(value = "PATH_TRAVERSAL_IN", justification = "The user chooses the directory")
    static Path userDirectory(String variable, String xdgVariable, Path fallback) {
        for (String name : List.of(variable, xdgVariable)) {
            String value = System.getenv(name);
            if (value != null && !value.isBlank()) {
                return Paths.get(value, CACHE_SUBDIR);
            }
        }
        return fallback.resolve(CACHE_SUBDIR);
    }

    private static Path getDefaultMavenHome() {
        String mavenHome = System.getenv("MAVEN_HOME");
        if (mavenHome == null) {
            mavenHome = System.getenv("M2_HOME");
        }
        if (mavenHome == null) {
            return null;
        }
        return Path.of(mavenHome);
    }

    private static Path getDefaultMavenLocalRepo() {
        String mavenLocalRepo = System.getenv("MAVEN_LOCAL_REPO");
        if (mavenLocalRepo == null) {
            String userBaseDir = System.getProperty("user.home");
            if (userBaseDir == null) {
                userBaseDir = System.getProperty("user.dir");
            }
            return Path.of(userBaseDir, ".m2", "repository").toAbsolutePath();
        }
        return Path.of(mavenLocalRepo);
    }

    private static String getRewritePluginVersion() {
        return readProperty("openrewrite.maven.plugin.version", "versions.properties");
    }

    public static String getJenkinsParentVersion() {
        return readProperty("jenkins.parent.version", "versions.properties");
    }

    public static String getBomVersion() {
        return readProperty("bom.version", "versions.properties");
    }

    public static String getRecommendedBomVersion() {
        return readProperty("bom.recommended.version", "versions.properties");
    }

    public static String getMavenVersion() {
        return readProperty("maven.modernizer.version", "versions.properties");
    }

    /**
     * Return a plugin version from versions.properties
     * @param plugin The plugin name (for example commons-compress-api)
     * @return The version of the plugin
     */
    public static String getPluginVersion(String plugin) {
        return readProperty("%s.version".formatted(plugin), "versions.properties");
    }

    /**
     * Return the minimum Jenkins version
     * @return The minimum Jenkins version
     */
    public static String getJenkinsMinimumVersion() {
        return readProperty("jenkins.core.minimum.version", "versions.properties");
    }

    /**
     * Return the Jenkins Test Harness version
     * @return The Jenkins Test Harness version
     */
    public static String getJenkinsTestHarnessVersion() {
        return readProperty("jenkins-test-harness.version", "versions.properties");
    }

    /**
     * Return the Wiremock version
     * @return The Wiremock version
     */
    public static String getWiremockVersion() {
        return readProperty("wiremock.version", "versions.properties");
    }

    /**
     * Return the Incrementals git-changelist-maven-extension version
     * @return The Incrementals extension version
     */
    public static String getIncrementalExtensionVersion() {
        return readProperty("git-changelist-maven-extension.version", "versions.properties");
    }

    public static String getJenkinsMinimumBaseline() {
        String jenkinsVersion = getJenkinsMinimumVersion();
        if (JENKINS_VERSION_LTS_PATTERN.test(jenkinsVersion)) {
            int lastIndex = jenkinsVersion.lastIndexOf(".");
            return jenkinsVersion.substring(0, lastIndex);
        }
        return jenkinsVersion;
    }

    public static String getJenkinsMinimumPatchVersion() {
        String jenkinsVersion = getJenkinsMinimumVersion();
        // Get last digit
        int lastIndex = jenkinsVersion.lastIndexOf(".");
        return jenkinsVersion.substring(lastIndex + 1);
    }

    public static String getBomArtifactId() {
        String jenkinsVersion = getJenkinsMinimumVersion();
        if (JENKINS_VERSION_LTS_PATTERN.test(jenkinsVersion)) {
            int lastIndex = jenkinsVersion.lastIndexOf(".");
            String prefix = jenkinsVersion.substring(0, lastIndex);
            return "bom-" + prefix + ".x";
        }
        return "bom-weekly";
    }

    private static URL getUpdateCenterUrl() throws MalformedURLException {
        String url = System.getenv("JENKINS_UC");
        if (url != null) {
            return new URL(url);
        }
        return new URL(readProperty("update.center.url", "urls.properties"));
    }

    private static URL getPluginVersions() throws MalformedURLException {
        String url = System.getenv("JENKINS_PLUGIN_INFO");
        if (url != null) {
            return new URL(url);
        }
        return new URL(readProperty("plugin.versions.url", "urls.properties"));
    }

    private static URL getGithubApiUrl() throws MalformedURLException {
        String host = System.getenv("GH_HOST");
        if (host == null) {
            host = System.getenv("GITHUB_HOST");
        }
        if (host == null) {
            host = "api.github.com";
        }
        return new URL("https://%s".formatted(host));
    }

    private static @NotNull String getRemediationPluginParentVersion() {
        return readProperty("remediation.jenkins.plugin.parent.version", "versions.properties");
    }

    private static URL getGithubPermissionsReportUrl() throws MalformedURLException {
        String url = System.getenv("GITHUB_PERMISSIONS_REPORT_URL");
        if (url != null) {
            return new URL(url);
        }
        return new URL(readProperty("github.permissions.report.url", "urls.properties"));
    }

    private static URL getHealthScoreUrl() throws MalformedURLException {
        String url = System.getenv("JENKINS_PHS");
        if (url != null) {
            return new URL(url);
        }
        return new URL(readProperty("plugin.health.score.url", "urls.properties"));
    }

    private static URL getPluginsStatsInstallationsUrl() throws MalformedURLException {
        String url = System.getenv("JENKINS_PLUGINS_STATS_INSTALLATIONS_URL");
        if (url != null) {
            return new URL(url);
        }
        return new URL(readProperty("plugin.stats.installations.plugin.url", "urls.properties"));
    }

    private static URL getOptOutPluginsUrl() throws MalformedURLException {
        String url = System.getenv("OPT_OUT_PLUGINS_URL");
        if (url != null) {
            return new URL(url);
        }
        return new URL(readProperty("opt.out.plugins.url", "urls.properties"));
    }

    private static String getGithubToken() {
        String token = System.getenv("PLUGIN_MODERNIZER_GH_TOKEN");
        if (token == null) {
            token = System.getenv("GH_TOKEN");
        }
        if (token == null) {
            token = System.getenv("GITHUB_TOKEN");
        }
        return token;
    }

    private static Path getGithubAppPrivateKeyFile() {
        String privateKeyFile = System.getenv("GH_APP_PRIVATE_KEY_FILE");
        if (privateKeyFile != null) {
            return Path.of(privateKeyFile);
        }
        return null;
    }

    private static String getGithubOwner() {
        String username = System.getenv("GH_OWNER");
        if (username == null) {
            username = System.getenv("GITHUB_OWNER");
        }
        return username;
    }

    private static String getTargetOrganisation() {
        String targetOrganisation = System.getenv("GH_TARGET_ORGANISATION");
        if (targetOrganisation == null) {
            targetOrganisation = "jenkinsci";
        }
        return targetOrganisation;
    }

    private static String getMetadataTargetOrganisation() {
        String metadataTargetOrganisation = System.getenv("GH_METADATA_TARGET_ORGANISATION");
        if (metadataTargetOrganisation == null) {
            metadataTargetOrganisation = "jenkins-infra";
        }
        return metadataTargetOrganisation;
    }

    public static Path getDefaultSdkManJava(final String key) {
        String homeDir = System.getProperty("user.home") != null ? System.getProperty("user.home") : "";
        String propertyValue = readProperty(key, "sdkman.properties").replace("$HOME", homeDir);
        return Path.of(propertyValue);
    }

    public static Path getPluginsDirectory(Plugin plugin) {
        return plugin.getConfig().getCachePath().resolve(plugin.getName());
    }

    /**
     * Read a property from a resource file.
     * @param key The key to read
     * @param resource The resource file to read from
     * @return The value of the property or null if it could not be read
     */
    private static String readProperty(@NonNull final String key, @NonNull final String resource) {
        Properties properties = new Properties();
        try (InputStream input = Settings.class.getClassLoader().getResourceAsStream(resource)) {
            properties.load(input);
        } catch (IOException e) {
            LOG.error("Error reading key {} from {}", key, resource, e);
            throw new ModernizerException("Error reading key " + key + " from " + resource, e);
        }

        return properties.getProperty(key).trim();
    }
}
