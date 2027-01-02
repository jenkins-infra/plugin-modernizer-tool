package io.jenkins.tools.pluginmodernizer.core.utils;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import io.jenkins.tools.pluginmodernizer.core.config.Config;
import io.jenkins.tools.pluginmodernizer.core.config.Settings;
import io.jenkins.tools.pluginmodernizer.core.impl.CacheManager;
import io.jenkins.tools.pluginmodernizer.core.model.HealthScoreData;
import io.jenkins.tools.pluginmodernizer.core.model.HealthScoreDetails;
import io.jenkins.tools.pluginmodernizer.core.model.ModernizerException;
import io.jenkins.tools.pluginmodernizer.core.model.OptOutPluginsData;
import io.jenkins.tools.pluginmodernizer.core.model.Plugin;
import io.jenkins.tools.pluginmodernizer.core.model.PluginInstallationStatsData;
import io.jenkins.tools.pluginmodernizer.core.model.PluginVersionData;
import io.jenkins.tools.pluginmodernizer.core.model.UpdateCenterData;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.net.URL;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Utility class for Jenkins plugin center
 */
@Singleton
public class PluginService {

    private static final Logger LOG = LoggerFactory.getLogger(PluginService.class);

    /**
     * How long the detailed health scores are kept in memory before being downloaded again
     */
    private static final Duration HEALTH_SCORE_DETAILS_TTL = Duration.ofMinutes(15);

    /**
     * Detailed health scores of all plugins, kept in memory only: the payload is large and changes daily
     */
    private record HealthScores(JsonObject plugins, Instant fetchedAt) {}

    private volatile HealthScores healthScores;

    private final Object updateCenterLock = new Object();
    private final Object healthScoresLock = new Object();
    private final Object installationStatsLock = new Object();

    @Inject
    private Config config;

    @Inject
    private CacheManager cacheManager;

    /**
     * Extract the repository name for a plugin
     * @param plugin Plugin
     * @return Repository name
     */
    @SuppressFBWarnings("NP_NULL_ON_SOME_PATH_FROM_RETURN_VALUE")
    public String extractRepoName(Plugin plugin) {

        if (plugin.isLocal() && plugin.getLocalRepository() != null) {
            StaticPomParser parser = new StaticPomParser(
                    plugin.getLocalRepository().resolve("pom.xml").toString());
            String githubRepo = parser.getGithubRepoProperty();
            // Use SCM connection property and fallback to folder which might not be accurate
            if (githubRepo == null || githubRepo.isEmpty()) {

                String scmConnection = parser.getScmConnectionProperty();
                if (scmConnection != null && !scmConnection.isEmpty()) {
                    String localRepo = scmConnection.substring(scmConnection.lastIndexOf("/") + 1);
                    return localRepo.replaceAll(".git$", "");
                }

                Path localRepo = plugin.getLocalRepository().getFileName();
                // Take the name of the parent
                if (localRepo.toString().equals(".")) {
                    localRepo = localRepo.toAbsolutePath().getParent().getFileName();
                    LOG.debug("Parent folder is the repo name: {}", localRepo);
                }
                LOG.debug(
                        "No GitHub repo found in POM file for plugin. Assuming current folder is the repo name: {}",
                        localRepo);
                return localRepo.toString();
            }
            return githubRepo.replaceAll(Settings.ORGANIZATION + "/", "");
        }
        UpdateCenterData updateCenterData = getUpdateCenterData();
        UpdateCenterData.UpdateCenterPlugin updateCenterPlugin =
                updateCenterData.getPlugins().get(plugin.getName());
        if (updateCenterPlugin == null) {
            plugin.addError("Plugin not found in update center");
            plugin.raiseLastError();
            return null;
        }
        String scmUrl = updateCenterPlugin.scm();
        if (scmUrl == null || scmUrl.isBlank()) {
            plugin.addError("Plugin has no SCM URL in the update center");
            plugin.raiseLastError();
            return null;
        }
        int lastSlashIndex = scmUrl.lastIndexOf('/');
        if (lastSlashIndex != -1 && lastSlashIndex < scmUrl.length() - 1) {
            return scmUrl.substring(lastSlashIndex + 1).replaceAll(".git$", "");
        } else {
            plugin.addError("Invalid SCM URL format");
            plugin.raiseLastError();
        }
        throw new ModernizerException("Invalid SCM URL format: " + scmUrl);
    }

    /**
     * Check if a plugin exists in the update center
     * @param plugin Plugin
     * @return True if plugin exists in the update center
     */
    public boolean existsInUpdateCenter(Plugin plugin) {
        UpdateCenterData updateCenterData = getUpdateCenterData();
        return updateCenterData.getPlugins().containsKey(plugin.getName());
    }

    /**
     * Check if a plugin is deprecated
     * @param plugin Plugin
     * @return True if deprecated
     */
    public boolean isDeprecated(Plugin plugin) {
        // Some old plugin are under a deprecations list
        UpdateCenterData updateCenterData = getUpdateCenterData();
        if (updateCenterData.getDeprecations().containsKey(plugin.getName())) {
            return true;
        }
        // More recent deprecated plugins are marked with a label
        UpdateCenterData.UpdateCenterPlugin updateCenterPlugin =
                updateCenterData.getPlugins().get(plugin.getName());
        return updateCenterPlugin != null
                && updateCenterPlugin.labels() != null
                && updateCenterPlugin.labels().contains("deprecated");
    }

    /**
     * Return if a plugin is for adoption
     * @param plugin Plugin
     * @return True if for adoption
     */
    public boolean isForAdoption(Plugin plugin) {
        UpdateCenterData updateCenterData = getUpdateCenterData();
        UpdateCenterData.UpdateCenterPlugin updateCenterPlugin =
                updateCenterData.getPlugins().get(plugin.getName());
        return updateCenterPlugin != null
                && updateCenterPlugin.labels() != null
                && updateCenterPlugin.labels().contains("adopt-this-plugin");
    }

    /**
     * Labels of a plugin in the update center, from the topics of its repository
     * @param plugin Plugin
     * @return the labels, empty for a local plugin or a plugin not in the update center
     */
    public List<String> getLabels(Plugin plugin) {
        if (plugin.isLocal()) {
            return List.of();
        }
        UpdateCenterData.UpdateCenterPlugin updateCenterPlugin =
                getUpdateCenterData().getPlugins().get(plugin.getName());
        return updateCenterPlugin == null || updateCenterPlugin.labels() == null
                ? List.of()
                : updateCenterPlugin.labels();
    }

    /**
     * Check if a plugin is an API plugin
     * @param plugin Plugin
     * @return True if API plugin
     */
    public boolean isApiPlugin(Plugin plugin) {
        UpdateCenterData updateCenterData = getUpdateCenterData();
        UpdateCenterData.UpdateCenterPlugin updateCenterPlugin =
                updateCenterData.getPlugins().get(plugin.getName());

        // Let's consider only recent convention that API plugins have a labels and end with -api
        return updateCenterPlugin != null
                && updateCenterPlugin.labels() != null
                && updateCenterPlugin.labels().contains("api-plugin")
                && plugin.getName().endsWith("-api");
    }

    /**
     * Extract the version for a plugin in the update center
     * @param plugin Plugin
     * @return Version
     */
    public String extractVersion(Plugin plugin) {
        if (plugin.isLocal()) {
            return null;
        }
        UpdateCenterData updateCenterData = getUpdateCenterData();
        UpdateCenterData.UpdateCenterPlugin updateCenterPlugin =
                updateCenterData.getPlugins().get(plugin.getName());
        if (updateCenterPlugin == null) {
            plugin.addError("Plugin not found in update center");
            plugin.raiseLastError();
            return null;
        }
        return updateCenterPlugin.version();
    }

    /**
     * Retrieve update center data from the given URL or from cache if it exists
     * @return Update center data
     */
    public UpdateCenterData getUpdateCenterData() {
        synchronized (updateCenterLock) {
            UpdateCenterData updateCenterData =
                    cacheManager.get(cacheManager.root(), CacheManager.UPDATE_CENTER_CACHE_KEY, UpdateCenterData.class);
            // Download and update cache
            if (updateCenterData == null) {
                updateCenterData = downloadUpdateCenterData();
                updateCenterData.setKey(CacheManager.UPDATE_CENTER_CACHE_KEY);
                updateCenterData.setPath(cacheManager.root());
                cacheManager.put(updateCenterData);
            }
            return updateCenterData;
        }
    }

    /**
     * Retrieve health score data from the given URL or from cache if it exists
     * @return Health score data
     */
    public HealthScoreData getHealthScoreData() {
        HealthScoreData healthScoreData =
                cacheManager.get(cacheManager.root(), CacheManager.HEALTH_SCORE_KEY, HealthScoreData.class);
        // Download and update cache
        if (healthScoreData == null) {
            healthScoreData = downloadHealthScoreData();
            healthScoreData.setKey(CacheManager.HEALTH_SCORE_KEY);
            healthScoreData.setPath(cacheManager.root());
            cacheManager.put(healthScoreData);
        }
        return healthScoreData;
    }

    /**
     * Get the up-to-date health score of a plugin with the details of each category.
     * The scores of all plugins are downloaded once and kept in memory for a few minutes.
     * @param plugin Plugin
     * @return the health score, empty for a local plugin or a plugin without score
     */
    public Optional<HealthScoreDetails> getHealthScoreDetails(Plugin plugin) {
        if (plugin.isLocal()) {
            return Optional.empty();
        }
        HealthScores scores = healthScores;
        if (scores == null || scores.fetchedAt().plus(HEALTH_SCORE_DETAILS_TTL).isBefore(Instant.now())) {
            synchronized (healthScoresLock) {
                scores = healthScores;
                if (scores == null
                        || scores.fetchedAt().plus(HEALTH_SCORE_DETAILS_TTL).isBefore(Instant.now())) {
                    JsonObject data = JsonUtils.fromUrl(config.getPluginHealthScore(), JsonObject.class);
                    JsonElement plugins = data == null ? null : data.get("plugins");
                    if (plugins == null || !plugins.isJsonObject()) {
                        throw new ModernizerException("No plugins in the health score data");
                    }
                    scores = new HealthScores(plugins.getAsJsonObject(), Instant.now());
                    healthScores = scores;
                }
            }
        }
        return HealthScoreDetails.from(scores.plugins(), plugin.getName());
    }

    /**
     * Retrieve opt out plugins data from the given URL or from cache if it exists
     * @return Opt out plugins data
     */
    public OptOutPluginsData getOptOutPluginsData() {
        OptOutPluginsData optOutPluginsData =
                cacheManager.get(cacheManager.root(), CacheManager.OPT_OUT_PLUGINS_CACHE_KEY, OptOutPluginsData.class);
        // Download and update cache
        if (optOutPluginsData == null) {
            optOutPluginsData = downloadOptOutPluginsData();
            optOutPluginsData.setKey(CacheManager.OPT_OUT_PLUGINS_CACHE_KEY);
            optOutPluginsData.setPath(cacheManager.root());
            cacheManager.put(optOutPluginsData);
        }
        return optOutPluginsData;
    }

    /**
     * Download refreshed update center data from the remote service
     * @return Update center data
     */
    public UpdateCenterData downloadUpdateCenterData() {
        return JsonUtils.fromUrl(config.getJenkinsUpdateCenter(), UpdateCenterData.class);
    }

    /**
     * Download refreshed health score data from the remote service
     * @return Health score data
     */
    public HealthScoreData downloadHealthScoreData() {
        return JsonUtils.fromUrl(config.getPluginHealthScore(), HealthScoreData.class);
    }

    /**
     * Download refreshed opt out plugins data from the metadata repository
     * @return Opt out plugins data
     */
    public OptOutPluginsData downloadOptOutPluginsData() {
        return JsonUtils.fromUrl(config.getOptOutPlugins(), OptOutPluginsData.class);
    }

    /**
     * Retrieve installation stats data from the given URL
     */
    public PluginInstallationStatsData downloadInstallationStatsData() {
        URL url = config.getPluginStatsInstallations();
        String data = CSVUtils.fromUrl(url);
        PluginInstallationStatsData pluginInstallationStatsData = new PluginInstallationStatsData(cacheManager);
        pluginInstallationStatsData.setSourceUrl(url.toExternalForm());
        pluginInstallationStatsData.setPlugins(CSVUtils.parseStats(data));
        return pluginInstallationStatsData;
    }

    /**
     * Return the top N most-installed plugins ordered by installation count descending.
     * If n exceeds the number of known plugins, all known plugins are returned.
     * @param n Number of plugins to return; must be positive
     * @return Ordered list of plugins, highest-install-count first
     */
    public List<Plugin> getTopPlugins(int n) {
        if (n <= 0) {
            throw new IllegalArgumentException("n must be a positive integer, got: " + n);
        }
        PluginInstallationStatsData stats = getPluginInstallationStatsData();
        return stats.getPlugins().entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue(Comparator.reverseOrder()))
                .limit(n)
                .map(entry -> Plugin.build(entry.getKey()))
                .toList();
    }

    /**
     * Find the plugins a maintainer has permissions on, from the developers listed in the update center
     * @param developerId Jenkins account ID of the maintainer, matched ignoring case
     * @return the plugins, sorted by name
     */
    public List<Plugin> getMaintainedPlugins(String developerId) {
        if (developerId == null || developerId.isBlank()) {
            throw new IllegalArgumentException("A maintainer is required");
        }
        return getUpdateCenterData().getPlugins().entrySet().stream()
                .filter(entry -> entry.getValue().developers() != null
                        && entry.getValue().developers().stream()
                                .anyMatch(developer -> developerId.strip().equalsIgnoreCase(developer.developerId())))
                .map(Map.Entry::getKey)
                .sorted()
                .map(Plugin::build)
                .toList();
    }

    /**
     * Permissions on a repository that make a GitHub user one of its maintainers
     */
    private static final Set<String> MAINTAINER_PERMISSIONS = Set.of("ADMIN", "MAINTAIN", "WRITE");

    /**
     * Find the plugins whose repository a GitHub user can push to, from the permissions report of the jenkinsci
     * organization. Unlike the developers of the update center, this matches the GitHub login, which can differ from
     * the Jenkins account ID.
     * @param login GitHub login, matched ignoring case
     * @return the plugins built from these repositories, sorted by name
     */
    public List<Plugin> getPluginsWithGithubPermission(String login) {
        if (login == null || login.isBlank()) {
            throw new IllegalArgumentException("A GitHub login is required");
        }
        JsonArray rows = JsonUtils.fromUrl(config.getGithubPermissionsReport(), JsonArray.class);
        if (rows == null) {
            throw new ModernizerException("Empty GitHub permissions report");
        }
        return getPluginsInRepositories(repositoriesWithPermission(rows, login));
    }

    /**
     * @param rows rows of the permissions report: repository, login, permission
     * @param login GitHub login, matched ignoring case
     * @return the repositories the user can push to, in lower case
     */
    static Set<String> repositoriesWithPermission(JsonArray rows, String login) {
        Set<String> repositories = new HashSet<>();
        for (JsonElement row : rows) {
            if (row.isJsonArray() && row.getAsJsonArray().size() >= 3) {
                JsonArray values = row.getAsJsonArray();
                if (login.strip().equalsIgnoreCase(values.get(1).getAsString())
                        && MAINTAINER_PERMISSIONS.contains(
                                values.get(2).getAsString().toUpperCase(Locale.ROOT))) {
                    repositories.add(values.get(0).getAsString().toLowerCase(Locale.ROOT));
                }
            }
        }
        return repositories;
    }

    /**
     * @param repositories repository names in lower case
     * @return the plugins of the update center built from these repositories, sorted by name
     */
    List<Plugin> getPluginsInRepositories(Set<String> repositories) {
        return getUpdateCenterData().getPlugins().entrySet().stream()
                .filter(entry -> {
                    String repository = repositoryName(entry.getValue().scm());
                    return repository != null && repositories.contains(repository.toLowerCase(Locale.ROOT));
                })
                .map(Map.Entry::getKey)
                .sorted()
                .map(Plugin::build)
                .collect(Collectors.toList());
    }

    /**
     * @param scm SCM URL from the update center
     * @return the repository name, null if the URL has none
     */
    static String repositoryName(String scm) {
        if (scm == null || scm.isBlank()) {
            return null;
        }
        String trimmed = scm.strip().replaceAll("/+$", "");
        int slash = trimmed.lastIndexOf('/');
        String name = trimmed.substring(slash + 1).replaceAll("\\.git$", "");
        return name.isEmpty() ? null : name;
    }

    /**
     * Extract the installation stats for a plugin
     * @param plugin Plugin
     * @return Installation stats
     */
    public Integer extractInstallationStats(Plugin plugin) {
        PluginInstallationStatsData pluginInstallationStatsData = getPluginInstallationStatsData();
        return pluginInstallationStatsData.getPlugins().get(plugin.getName());
    }

    /**
     * Extract the score for a plugin. Null if not found
     * @param plugin Plugin
     * @return Score
     */
    public Double extractScore(Plugin plugin) {
        if (plugin.isLocal()) {
            return null;
        }
        HealthScoreData healthScoreData = getHealthScoreData();
        HealthScoreData.HealthScorePlugin healthScorePlugin =
                healthScoreData.getPlugins().get(plugin.getName());
        if (healthScorePlugin == null) {
            return null;
        }
        return healthScorePlugin.value();
    }

    /**
     * Check if a plugin has a max score (100 %)
     * @param plugin Plugin
     * @return True if max score
     */
    public boolean hasMaxScore(Plugin plugin) {
        Double score = extractScore(plugin);
        return score != null && score.equals(100.0);
    }

    /**
     * Check if a plugin has a low score
     * @param plugin Plugin
     * @return True if low score
     */
    public boolean hasLowScore(Plugin plugin) {
        Double score = extractScore(plugin);
        return score != null && score < Settings.PLUGIN_LOW_SCORE_THRESHOLD;
    }

    /**
     * Check if a plugin has no known installations
     * @param plugin Plugin
     * @return True if no known installation
     */
    public boolean hasNoKnownInstallations(Plugin plugin) {
        Integer installations = extractInstallationStats(plugin);
        return installations == null || installations == 0;
    }

    /**
     * Retrieve plugin version data from the given URL or from cache if it exists
     * @return Plugin version data
     */
    public PluginVersionData getPluginVersionData() {
        PluginVersionData pluginVersionData =
                cacheManager.get(cacheManager.root(), CacheManager.PLUGIN_VERSIONS_CACHE_KEY, PluginVersionData.class);
        // Download and update cache
        if (pluginVersionData == null) {
            pluginVersionData = downloadPluginVersionData(config);
            pluginVersionData.setKey(CacheManager.PLUGIN_VERSIONS_CACHE_KEY);
            pluginVersionData.setPath(cacheManager.root());
            cacheManager.put(pluginVersionData);
        }
        return pluginVersionData;
    }

    /**
     * Retrieve plugin installation stats data from the given URL or from cache if it exists
     * @return Plugin installation stats data
     */
    public PluginInstallationStatsData getPluginInstallationStatsData() {
        synchronized (installationStatsLock) {
            PluginInstallationStatsData pluginInstallationStatsData = cacheManager.get(
                    cacheManager.root(), CacheManager.INSTALLATION_STATS_KEY, PluginInstallationStatsData.class);
            // Download and update cache
            if (pluginInstallationStatsData == null
                    || !config.getPluginStatsInstallations()
                            .toExternalForm()
                            .equals(pluginInstallationStatsData.getSourceUrl())) {
                pluginInstallationStatsData = downloadInstallationStatsData();
                pluginInstallationStatsData.setKey(CacheManager.INSTALLATION_STATS_KEY);
                pluginInstallationStatsData.setPath(cacheManager.root());
                cacheManager.put(pluginInstallationStatsData);
            }
            return pluginInstallationStatsData;
        }
    }

    /**
     * Download refreshed update center data from the remote service
     * @param config Configuration
     * @return Update center data
     */
    public PluginVersionData downloadPluginVersionData(Config config) {
        return JsonUtils.fromUrl(config.getJenkinsPluginVersions(), PluginVersionData.class);
    }
}
