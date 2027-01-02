package io.jenkins.tools.pluginmodernizer.core.impl;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import io.jenkins.tools.pluginmodernizer.core.config.Config;
import io.jenkins.tools.pluginmodernizer.core.config.Settings;
import io.jenkins.tools.pluginmodernizer.core.extractor.ModernizationMetadata;
import io.jenkins.tools.pluginmodernizer.core.extractor.PluginMetadata;
import io.jenkins.tools.pluginmodernizer.core.github.GHService;
import io.jenkins.tools.pluginmodernizer.core.model.DiffStats;
import io.jenkins.tools.pluginmodernizer.core.model.HealthScoreDetails;
import io.jenkins.tools.pluginmodernizer.core.model.JDK;
import io.jenkins.tools.pluginmodernizer.core.model.ModernizerException;
import io.jenkins.tools.pluginmodernizer.core.model.Plugin;
import io.jenkins.tools.pluginmodernizer.core.model.PluginProcessingException;
import io.jenkins.tools.pluginmodernizer.core.model.PluginStatus;
import io.jenkins.tools.pluginmodernizer.core.model.PreconditionError;
import io.jenkins.tools.pluginmodernizer.core.model.Recipe;
import io.jenkins.tools.pluginmodernizer.core.model.RepoType;
import io.jenkins.tools.pluginmodernizer.core.utils.JdkFetcher;
import io.jenkins.tools.pluginmodernizer.core.utils.PluginService;
import io.jenkins.tools.pluginmodernizer.core.utils.StaticPomParser;
import io.jenkins.tools.pluginmodernizer.core.utils.TemplateUtils;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@SuppressFBWarnings(value = "CRLF_INJECTION_LOGS", justification = "safe because versions from pom.xml")
@Singleton
public class PluginModernizer {

    private static final Logger LOG = LoggerFactory.getLogger(PluginModernizer.class);

    @Inject
    private Config config;

    @Inject
    private MavenInvoker mavenInvoker;

    @Inject
    private GHService ghService;

    @Inject
    private PluginService pluginService;

    @Inject
    private CacheManager cacheManager;

    @Inject
    private JdkFetcher jdkFetcher;

    /**
     * Validate the configuration
     */
    public void validate() {
        mavenInvoker.validateMaven();
        mavenInvoker.validateMavenVersion();
        if (!ghService.isConnected()) {
            ghService.connect();
            ghService.validate();
        }
    }

    /**
     * List available recipes
     */
    public void listRecipes() {
        Settings.AVAILABLE_RECIPES.stream()
                .sorted()
                .forEach(recipe ->
                        LOG.info("{} - {}", TemplateUtils.shortRecipeName(recipe.getName()), recipe.getDescription()));
    }

    /**
     * Expoose the dry run option
     * @return If the tool is running in dry run mode
     */
    public Boolean isDryRun() {
        return config.isDryRun();
    }

    /**
     * Expose the effective GitHub owner from either config or current owner of token
     * @return The GitHub owner
     */
    public String getGithubOwner() {
        return ghService.getGithubOwner();
    }

    /**
     * Expose the effective SSH private key path
     * @return The SSH private key path
     */
    public String getSshPrivateKeyPath() {
        return config.getSshPrivateKey().toString();
    }

    /**
     * Expose the effective Maven version
     * @return The Maven version
     */
    public String getMavenVersion() {
        return mavenInvoker.getMavenVersion() != null
                ? mavenInvoker.getMavenVersion().toString()
                : "unknown";
    }

    /**
     * Expose the effective Maven home
     * @return The Maven home
     */
    public String getMavenHome() {
        return config.getMavenHome().toString();
    }

    /**
     * Expose the effective Maven local repository
     * @return The Maven local repository
     */
    public String getMavenLocalRepo() {
        return config.getMavenLocalRepo().toString();
    }

    /**
     * Expose the effective cache path
     * @return The cache path
     */
    public String getCachePath() {
        return config.getCachePath().toString();
    }

    /**
     * Expose the effective Java version
     * @return The Java version
     */
    public String getJavaVersion() {
        return System.getProperty("java.version");
    }

    /**
     * Find a JDK already downloaded to the cache, without downloading it
     * @param jdk The JDK
     * @return The JDK home, or empty if the JDK is not in the cache
     * @throws IOException If the cache cannot be read
     */
    public Optional<Path> getCachedJdkHome(JDK jdk) throws IOException {
        return jdkFetcher.findCachedJdk(jdk.getMajor());
    }

    /**
     * The plugins of the maintainer. With a configured Jenkins account ID, the plugins listing it as a developer in the
     * update center. Otherwise, the plugins whose repository the user of the token can push to: the Jenkins account ID
     * can differ from the GitHub login, so it is not guessed from it.
     * @return the plugins, sorted by name
     * @throws ModernizerException if the maintainer is unknown or maintains no plugin
     */
    public List<Plugin> getMaintainedPlugins() {
        cacheManager.init();
        String jenkinsId = config.getMaintainer();
        if (jenkinsId != null && !jenkinsId.isBlank()) {
            List<Plugin> plugins = pluginService.getMaintainedPlugins(jenkinsId.strip());
            if (plugins.isEmpty()) {
                throw new ModernizerException("No plugin lists the Jenkins account %s as developer in the update center"
                        .formatted(jenkinsId.strip()));
            }
            LOG.info("Found {} plugins maintained by the Jenkins account {}", plugins.size(), jenkinsId.strip());
            return plugins;
        }
        ghService.connect();
        String login = ghService.getCurrentUser().getLogin();
        List<Plugin> plugins = pluginService.getPluginsWithGithubPermission(login);
        if (plugins.isEmpty()) {
            throw new ModernizerException(("The GitHub user %s cannot push to any plugin repository. Set"
                            + " PLUGIN_MODERNIZER_MAINTAINER or --maintained-by to your Jenkins account ID")
                    .formatted(login));
        }
        LOG.info("Found {} plugins whose repository the GitHub user {} can push to", plugins.size(), login);
        return plugins;
    }

    /**
     * Maximum number of open pull requests listed by {@link #getStatus(Plugin)}
     */
    public static final int MAX_STATUS_PULL_REQUESTS = 50;

    /**
     * Default maximum number of concurrent plugin status lookups
     */
    public static final int DEFAULT_STATUS_CONCURRENCY = 4;

    /**
     * Collect the status of multiple plugins concurrently with default bounded parallelism,
     * preserving the original plugin ordering and isolating individual lookup failures.
     * @param plugins The plugins to inspect
     * @param withPullRequests True to list the open pull requests
     * @return The statuses in the same order as {@code plugins}
     */
    public List<PluginStatus> getStatuses(List<Plugin> plugins, boolean withPullRequests) {
        return getStatuses(plugins, withPullRequests, DEFAULT_STATUS_CONCURRENCY);
    }

    /**
     * Collect the status of multiple plugins concurrently with bounded parallelism,
     * preserving the original plugin ordering and isolating individual lookup failures.
     * @param plugins The plugins to inspect
     * @param withPullRequests True to list the open pull requests
     * @param maxConcurrency Maximum number of concurrent lookups (must be at least 1)
     * @return The statuses in the same order as {@code plugins}
     */
    public List<PluginStatus> getStatuses(List<Plugin> plugins, boolean withPullRequests, int maxConcurrency) {
        if (maxConcurrency < 1) {
            throw new IllegalArgumentException("maxConcurrency must be at least 1, got " + maxConcurrency);
        }
        if (plugins.isEmpty()) {
            return List.of();
        }
        if (plugins.size() == 1 || maxConcurrency == 1) {
            List<PluginStatus> results = new ArrayList<>(plugins.size());
            for (Plugin plugin : plugins) {
                results.add(getStatusSafely(plugin, withPullRequests));
            }
            return results;
        }

        if (cacheManager != null) {
            cacheManager.init();
        }

        int poolSize = Math.min(maxConcurrency, plugins.size());
        AtomicInteger threadNumber = new AtomicInteger(1);
        ExecutorService executor = Executors.newFixedThreadPool(poolSize, runnable -> {
            Thread thread = new Thread(runnable, "status-fetcher-" + threadNumber.getAndIncrement());
            thread.setDaemon(true);
            return thread;
        });

        try {
            List<Future<PluginStatus>> futures = new ArrayList<>(plugins.size());
            for (Plugin plugin : plugins) {
                futures.add(executor.submit(() -> getStatusSafely(plugin, withPullRequests)));
            }

            List<PluginStatus> results = new ArrayList<>(plugins.size());
            for (int i = 0; i < plugins.size(); i++) {
                Plugin plugin = plugins.get(i);
                try {
                    results.add(futures.get(i).get());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    results.add(errorStatus(plugin, "Status lookup interrupted"));
                    for (int j = i + 1; j < plugins.size(); j++) {
                        futures.get(j).cancel(true);
                        results.add(errorStatus(plugins.get(j), "Status lookup interrupted"));
                    }
                    break;
                } catch (ExecutionException e) {
                    Throwable cause = e.getCause() != null ? e.getCause() : e;
                    String message = cause.getMessage() != null
                            ? cause.getMessage()
                            : cause.getClass().getSimpleName();
                    results.add(errorStatus(plugin, "Status lookup failed: " + message));
                }
            }
            return results;
        } finally {
            executor.shutdownNow();
        }
    }

    private PluginStatus getStatusSafely(Plugin plugin, boolean withPullRequests) {
        try {
            return getStatus(plugin, withPullRequests);
        } catch (RuntimeException e) {
            String message =
                    e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            return errorStatus(plugin, "Status lookup failed: " + message);
        }
    }

    private static PluginStatus errorStatus(Plugin plugin, String error) {
        return new PluginStatus(
                plugin.getName(),
                null,
                null,
                null,
                null,
                List.of(),
                false,
                false,
                List.of(),
                List.of(error),
                List.of());
    }

    /**
     * Collect the health score and the open pull requests of a plugin. Nothing is cloned or changed.
     * Each part is collected on its own: a part that fails is reported in the errors of the status.
     * @param plugin The plugin
     * @return The status of the plugin
     */
    public PluginStatus getStatus(Plugin plugin) {
        return getStatus(plugin, true);
    }

    /**
     * Collect the status of a plugin, optionally without its pull requests, which take a GitHub call per plugin.
     * The other parts come from data downloaded once for all plugins.
     * @param plugin The plugin
     * @param withPullRequests True to list the open pull requests
     * @return The status of the plugin
     */
    public PluginStatus getStatus(Plugin plugin, boolean withPullRequests) {
        cacheManager.init();
        plugin.withConfig(config);
        List<String> errors = new ArrayList<>();
        String repository = null;
        String version = null;
        Integer installations = null;
        boolean deprecated = false;
        boolean forAdoption = false;
        List<String> labels = List.of();
        try {
            if (plugin.isLocal() || pluginService.existsInUpdateCenter(plugin)) {
                repository = pluginService.extractRepoName(plugin);
                plugin.withRepositoryName(repository);
                version = pluginService.extractVersion(plugin);
                deprecated = pluginService.isDeprecated(plugin);
                forAdoption = pluginService.isForAdoption(plugin);
                labels = pluginService.getLabels(plugin);
            } else {
                errors.add("Plugin not found in the update center");
            }
        } catch (RuntimeException e) {
            errors.add("Update center: " + e.getMessage());
        }
        try {
            installations = pluginService.extractInstallationStats(plugin);
        } catch (RuntimeException e) {
            errors.add("Installation statistics: " + e.getMessage());
        }
        HealthScoreDetails health = null;
        try {
            health = pluginService.getHealthScoreDetails(plugin).orElse(null);
        } catch (RuntimeException e) {
            errors.add("Health score: " + e.getMessage());
        }
        List<PluginStatus.PullRequest> pullRequests = List.of();
        if (repository != null && withPullRequests) {
            try {
                pullRequests = ghService.getOpenPullRequests(plugin, MAX_STATUS_PULL_REQUESTS);
            } catch (RuntimeException e) {
                errors.add("Pull requests: " + e.getMessage());
            }
        }
        return new PluginStatus(
                plugin.getName(),
                repository,
                version,
                installations,
                health == null ? null : health.value(),
                health == null ? List.of() : health.categories(),
                deprecated,
                forAdoption,
                pullRequests,
                errors,
                labels);
    }

    /**
     * Clean the cache
     */
    public void cleanCache() {
        cacheManager.wipe();
    }

    /**
     * Entry point to start the plugin modernization process
     */
    public void start() {
        startWithResult();
    }

    /**
     * @return true if all plugins were processed successfully or intentionally skipped
     */
    public boolean startWithResult() {
        prepare();
        LOG.debug("Plugins: {}", config.getPlugins());
        List<Plugin> plugins = getPlugins();
        boolean success = true;
        for (Plugin plugin : plugins) {
            if (!process(plugin)) {
                success = false;
            }
        }
        printResults(plugins);
        return success;
    }

    /**
     * The configured plugins, or the most installed ones when configured with a top plugins count
     * @return The plugins to process
     */
    public List<Plugin> getPlugins() {
        List<Plugin> plugins;
        if (config.isMaintainedPlugins()) {
            plugins = getMaintainedPlugins();
            LOG.debug("Will process: {}", plugins.stream().map(Plugin::getName).toList());
        } else if (config.getTopPluginsCount() > 0) {
            LOG.info("Resolving top {} most-installed plugins from installation stats...", config.getTopPluginsCount());
            plugins = pluginService.getTopPlugins(config.getTopPluginsCount());
            LOG.info(
                    "Will process {} plugins: {}",
                    plugins.size(),
                    plugins.stream().map(Plugin::getName).toList());
        } else {
            plugins = config.getPlugins();
        }
        List<String> labels = config.getPluginLabels();
        if (!labels.isEmpty()) {
            List<Plugin> labeled = plugins.stream()
                    .filter(plugin -> pluginService.getLabels(plugin).stream().anyMatch(labels::contains))
                    .toList();
            LOG.info("{} of {} plugins have the label {}", labeled.size(), plugins.size(), String.join(" or ", labels));
            plugins = labeled;
        }
        return plugins;
    }

    /**
     * Run the configured recipe on the given plugins instead of the configured ones
     * @param plugins The plugins to process
     */
    public void start(List<Plugin> plugins) {
        prepare();
        LOG.debug("Plugins: {}", plugins);
        plugins.forEach(this::process);
        printResults(plugins);
    }

    /**
     * Run a recipe on the given plugins, overriding the configured recipe and dry-run mode.
     * The configuration is shared, so callers must not process plugins concurrently.
     * @param plugins The plugins to process
     * @param recipe The recipe to apply
     * @param dryRun True to only apply the recipe locally, false to also open pull requests
     */
    public void start(List<Plugin> plugins, Recipe recipe, boolean dryRun) {
        config.reconfigure(recipe, dryRun);
        // GitHub settings are not validated at startup when only fetching metadata
        ghService.validate();
        start(plugins);
    }

    private void prepare() {
        validate();
        cacheManager.init();

        // Debug config
        LOG.debug("Recipe: {}", config.getRecipe().getName());
        LOG.debug("GitHub owner: {}", getGithubOwner());
        if (ghService.isSshKeyAuth()) {
            LOG.debug("SSH private key: {}", getSshPrivateKeyPath());
        } else {
            LOG.debug("Using GitHub token for git authentication");
        }
        LOG.debug("Update Center Url: {}", config.getJenkinsUpdateCenter());
        LOG.debug("Plugin versions Url: {}", config.getJenkinsPluginVersions());
        LOG.debug("Plugin Health Score Url: {}", config.getPluginHealthScore());
        LOG.debug("Installation Stats Url: {}", config.getPluginStatsInstallations());
        LOG.debug("Cache Path: {}", config.getCachePath());
        LOG.debug("Java Version: {}", getJavaVersion());
        LOG.debug("Maven Home: {}", config.getMavenHome());
        LOG.debug("Maven Local Repository: {}", config.getMavenLocalRepo());
        LOG.debug("Dry Run: {}", config.isDryRun());
        LOG.debug("Maven rewrite plugin version: {}", Settings.MAVEN_REWRITE_PLUGIN_VERSION);

        // Fetch plugin versions
        pluginService.getPluginVersionData();
    }

    /**
     * Check if the plugin has opted out of receiving pull requests.
     * A dry run never forks, pushes or opens a pull request, so it does not need the opt-out list.
     * Skipping it there means a failed download of the list cannot discard a dry run that otherwise succeeded.
     * @param plugin The plugin
     * @return true if the plugin has opted out and this is not a dry run
     */
    boolean isOptedOut(Plugin plugin) {
        if (config.isDryRun()) {
            return false;
        }
        return pluginService.getOptOutPluginsData().getOptedOutPlugins().contains(plugin.getName());
    }

    /**
     * Process a plugin
     * @param plugin The plugin to process
     */
    private boolean process(Plugin plugin) {
        boolean earlySkip = false;
        boolean failedVerification = false;
        try {

            // Set config
            plugin.withConfig(config);

            // Early validation: Check if plugin exists in update center before any operations that might create
            // directories
            if (!plugin.isLocal() && !pluginService.existsInUpdateCenter(plugin)) {
                // Use general LOG without plugin marker to avoid creating directories
                LOG.info("Plugin {} not found in update center. Skipping.", plugin.getName());
                // Don't add error to plugin object to avoid directory creation through logging discriminator
                earlySkip = true;
                return true;
            }

            // Determine repo name
            plugin.withRepositoryName(pluginService.extractRepoName(plugin));

            LOG.debug("Repository name: {}", plugin.getRepositoryName());
            LOG.debug("Plugin {} latest version: {}", plugin.getName(), pluginService.extractVersion(plugin));
            LOG.debug("Plugin {} health score: {}", plugin.getName(), pluginService.extractScore(plugin));
            LOG.debug("Is API plugin {} : {}", plugin.getName(), plugin.isApiPlugin(pluginService));
            if (plugin.isDeprecated(pluginService) && !config.isAllowDeprecatedPlugins()) {
                LOG.info("Plugin {} is deprecated. Skipping.", plugin.getName());
                plugin.addError("Plugin is deprecated. Modernization is blocked by default for deprecated plugins.\n"
                        + "If you are a maintainer or understand the risks, you can bypass this restriction by adding:\n"
                        + "  --allow-deprecated-plugins\n"
                        + "Example:\n"
                        + "  java -jar ./plugin-modernizer-cli/target/jenkins-plugin-modernizer-999999-SNAPSHOT.jar run --plugins="
                        + plugin.getName() + " --recipe=<your-recipe> --allow-deprecated-plugins");
                return true;
            }
            if (plugin.isArchived(ghService)) {
                LOG.info("Plugin {} is archived. Skipping.", plugin.getName());
                plugin.addError("Plugin is archived");
                return true;
            }
            if (config.isSkipVerification()) {
                LOG.info("Skipping verification for plugin {}", plugin.getName());
            }

            if (config.isRemoveForks()) {
                plugin.deleteFork(ghService);
            }
            plugin.fetch(ghService);

            // Adjust for multi-module projects after fetching
            plugin.adjustForMultiModule();

            if (plugin.hasErrors()) {
                LOG.info("Plugin {} has errors. Will not process this plugin.", plugin.getName());
                return false;
            }

            // Set the metadata from cache if available
            plugin.loadMetadata(cacheManager);
            discardPreconditionOnlyMetadata(plugin);
            remediateCachedPreconditions(plugin);

            // Compile only if we are able to find metadata
            // For the moment it's local cache only but later will fetch on remote storage
            if (!config.isFetchMetadataOnly() && !config.isSkipVerification()) {
                if (plugin.getMetadata() != null && !plugin.hasPreconditionErrors()) {
                    JDK jdk = compilePlugin(plugin);
                    if (!plugin.hasErrors()) {
                        LOG.debug("Plugin {} compiled successfully with JDK {}", plugin.getName(), jdk.getMajor());
                    }
                } else {
                    LOG.debug(
                            "No metadata or precondition errors found for plugin {}. Skipping initial compilation.",
                            plugin.getName());
                }
            }

            plugin.checkoutBranch(ghService);

            // Checkout of an existing branch hard resets the pom remediations
            remediateCachedPreconditions(plugin);

            // Minimum JDK to run openrewrite
            plugin.withJDK(JDK.JAVA_25);

            // Collect metadata and move metadata from the target directory of the plugin to the common cache
            if (!plugin.hasMetadata() || config.isFetchMetadataOnly()) {
                collectMetadata(plugin, true);

            } else {
                LOG.debug("Metadata already computed for plugin {}. Using cached metadata.", plugin.getName());
            }

            if (plugin.hasPreconditionErrors()) {
                plugin.getPreconditionErrors().forEach(preconditionError -> {
                    if (remediate(plugin, preconditionError)) {
                        plugin.removePreconditionError(preconditionError);
                    }
                });

                // Retry to collect metadata after remediation to get up-to-date results
                if (!config.isFetchMetadataOnly()) {
                    collectMetadata(plugin, true);
                }
            }

            // Check if we still have errors and abort if not remediation is possible
            if (plugin.hasErrors() || plugin.hasPreconditionErrors()) {
                plugin.addPreconditionErrors(plugin.getMetadata());
                LOG.info(
                        "Skipping plugin {} due to metadata/precondition errors. Check logs for more details.",
                        plugin.getName());
                return false;
            }

            // Handle outdated plugin or unparsable Jenkinsfile
            if (plugin.getMetadata().getJdks().stream().allMatch(jdk -> jdk.equals(JDK.getImplicit()))) {
                LOG.info(
                        "Plugin look outdated or without Jenkinsfile. Or fail it's parsing, falling back to jenkins.version");
                StaticPomParser parser =
                        new StaticPomParser(pomForImplicitJdkFallback(plugin).toString());
                String jenkinsVersion = parser.getResolvedJenkinsVersion();
                JDK jdk = JDK.get(jenkinsVersion).stream().findFirst().orElse(JDK.min());
                LOG.info("Found jenkins version {} from pom which support Java {}", jenkinsVersion, jdk.getMajor());
                applyFallbackJdk(plugin, jdk);
                if (jdk.getMajor() <= 8) {
                    LOG.info("Need a first compile to generate classes due to Java 8 and lower");
                    plugin.verifyQuickBuild(mavenInvoker, jdk);
                    if (plugin.hasErrors()) {
                        if (!config.isSkipVerification()) {
                            plugin.raiseLastError();
                        } else {
                            LOG.info(
                                    "Quick build failed for plugin {}. Skip verification is enabled, trying to run recipe any.",
                                    plugin.getName());
                            plugin.removeErrors();
                        }
                    }

                    // Ensure we recollect metadata
                    collectMetadata(plugin, false);
                    if (plugin.getMetadata().getJdks().isEmpty()) {
                        applyFallbackJdk(plugin, jdk);
                    }
                }

                // Reset the repo to not keep changes for build-metadata
                // and try to set the right JDK and jenkins version
                if (config.isFetchMetadataOnly()) {
                    plugin.fetch(ghService);
                }
            }

            plugin.setJenkinsBaseline(plugin.getMetadata().getProperties().get("jenkins.baseline"));
            String jenkinsVersion = plugin.getMetadata().getJenkinsVersion();
            plugin.setJenkinsVersion(jenkinsVersion);
            if (jenkinsVersion != null) {
                plugin.setEffectiveBaseline(jenkinsVersion.replaceAll("(\\d+\\.\\d+)\\.\\d+", "$1"));
            } else {
                LOG.warn("Jenkins version is null for plugin {}, skipping effective baseline", plugin.getName());
            }

            // Run OpenRewrite
            plugin.runOpenRewrite(mavenInvoker);
            if (plugin.hasErrors()) {
                LOG.warn(
                        "Skipping plugin {} due to openrewrite recipes errors. Check logs for more details.",
                        plugin.getName());
                return false;
            }

            // Verify plugin
            if (!config.isFetchMetadataOnly() && !config.isSkipVerification()) {
                JDK jdk = verifyPlugin(plugin);
                if (!plugin.hasErrors()) {
                    LOG.info("Plugin {} verified successfully with JDK {}", plugin.getName(), jdk.getMajor());
                }
            }

            if (plugin.hasErrors()) {
                LOG.warn(
                        "Plugin {} failed verification after modernization. Check logs for more details.",
                        plugin.getName());
                if (!config.isDryRun()) {
                    return false;
                }
                // In dry-run mode we are only previewing changes, so clear the error and
                // continue so the diff is still displayed to the user. The failure is added
                // back at the end so the dry run does not report this plugin as successful.
                failedVerification = true;
                plugin.withoutErrors();
            }

            // Recollect metadata after modernization
            if (!config.isFetchMetadataOnly()) {
                plugin.withJDK(JDK.JAVA_25);
                plugin.clean(mavenInvoker);
                collectMetadata(plugin, true);
                LOG.debug(
                        "Plugin {} metadata after modernization: {}",
                        plugin.getName(),
                        plugin.getMetadata().toJson());

                // Clean target folder before committing changes
                if (!config.isDryRun()) {
                    plugin.clean(mavenInvoker);
                }
                plugin.commit(ghService);

                // A dry run does not commit the changes and the next run resets the sources,
                // so the metadata collected after modernization must not stay in the cache
                if (config.isDryRun()
                        && !plugin.isLocal()
                        && !plugin.getModifiedFiles().isEmpty()) {
                    LOG.debug("Removing cached metadata of plugin {} modified by a dry run", plugin.getName());
                    cacheManager.remove(Path.of(plugin.getName()), CacheManager.PLUGIN_METADATA_CACHE_KEY);
                }

                boolean isOptOutPlugin = isOptedOut(plugin);
                // Only fork/push/PR if we have any changes and the plugin hasn't opted out for receiving PRs or
                // override the default behaviour
                if (!plugin.getModifiedFiles().isEmpty() && (!isOptOutPlugin || config.isOverrideOptOutPlugins())) {
                    plugin.fork(ghService);
                    plugin.sync(ghService);
                    plugin.push(ghService);
                    plugin.openPullRequest(ghService);
                } else {
                    if (isOptOutPlugin) {
                        LOG.info(
                                "Plugin {} has opted out for receiving PRs. See https://github.com/jenkins-infra/metadata-plugin-modernizer/blob/main/opt-out-plugins.json, Use the --override-opt-out-plugins to override the default behaviour",
                                plugin.getName());
                    } else {
                        LOG.info("No changes were made for plugin {}", plugin.getName());
                    }
                }

                if (config.isRemoveForks()) {
                    plugin.deleteFork(ghService);
                }
            }

        }
        // Uncatched plugin processing errors
        catch (PluginProcessingException e) {
            if (!plugin.hasErrors()) {
                plugin.addError("Plugin processing error. Check the logs at " + plugin.getLogFile(), e);
            }
        }
        // Catch any unexpected exception here
        catch (Exception e) {
            if (!plugin.hasErrors()) {
                plugin.addError("Unexpected processing error. Check the logs at " + plugin.getLogFile(), e);
            }
        } finally {
            if (!config.isSkipMetadata() && !earlySkip && !config.isDryRun()) {
                try {
                    collectModernizationMetadata(plugin);
                    validateModernizationMetadata(plugin);
                    if (plugin.getModernizationMetadata() != null) {
                        plugin.fetchMetadata(ghService);
                        plugin.forkMetadata(ghService);
                        plugin.syncMetadata(ghService);
                        plugin.checkoutMetadataBranch(ghService);
                        plugin.copyMetadataToLocalMetadataRepo(cacheManager);
                        plugin.commitMetadata(ghService);
                        plugin.pushMetadata(ghService);
                        plugin.openMetadataPullRequest(ghService);
                    }
                } catch (Exception e) {
                    plugin.addError("Failed to collect modernization metadata for plugin " + plugin.getName(), e);
                }
            }
        }
        if (failedVerification) {
            plugin.addError("Plugin failed verification after modernization. Check the logs at " + plugin.getLogFile());
        }
        return !plugin.hasErrors();
    }

    /**
     * Collect metadata for a plugin
     * @param plugin The plugin
     */
    private void collectMetadata(Plugin plugin, boolean retryAfterFirstCompile) {
        LOG.trace("Collecting metadata for plugin {}... Please be patient", plugin.getName());
        plugin.withJDK(JDK.JAVA_25);
        try {
            plugin.collectMetadata(mavenInvoker);
            plugin.raiseLastError();
        } catch (ModernizerException e) {
            if (!retryAfterFirstCompile) {
                LOG.info("Failed to collect metadata for plugin {}. Not retrying.", plugin.getName());
                throw e;
            }
            LOG.warn("Failed to collect metadata for plugin {}. Retrying with an older JDK", plugin.getName());
            for (JDK jdk : List.of(JDK.JAVA_8, JDK.JAVA_21, JDK.JAVA_17, JDK.JAVA_11)) {
                plugin.removeErrors();
                if (jdk != JDK.JAVA_8) {
                    plugin.withJDK(jdk);
                    plugin.clean(mavenInvoker);
                    if (plugin.hasErrors()) {
                        continue;
                    }
                }
                plugin.verifyQuickBuild(mavenInvoker, jdk);
                if (!plugin.hasErrors()) {
                    break;
                }
                LOG.debug("Plugin {} failed to compile with JDK {}", plugin.getName(), jdk.getMajor());
            }
            plugin.raiseLastError();

            // Preserve the Java 8 retry. For newer plugins, avoid running incompatible annotation processors again.
            boolean runNoFork = plugin.getJDK() != JDK.JAVA_8;
            plugin.withJDK(JDK.JAVA_25);
            plugin.collectMetadata(mavenInvoker, runNoFork);
            plugin.raiseLastError();
        }
        plugin.copyMetadata(cacheManager);
        plugin.loadMetadata(cacheManager);
        plugin.enrichMetadata(pluginService);
    }

    /**
     * Collect modernization metadata for a plugin
     * @param plugin The plugin
     */
    private void collectModernizationMetadata(Plugin plugin) {
        if (plugin.getMetadata() == null) {
            LOG.warn("Cannot collect modernization metadata for plugin {} - plugin metadata is null", plugin.getName());
            return;
        }

        ModernizationMetadata modernizationMetadata = new ModernizationMetadata(cacheManager, plugin);
        modernizationMetadata.setPluginName(plugin.getMetadata().getPluginName());
        modernizationMetadata.setJenkinsBaseline(plugin.getJenkinsBaseline());
        modernizationMetadata.setJenkinsVersion(plugin.getJenkinsVersion());
        modernizationMetadata.setEffectiveBaseline(plugin.getEffectiveBaseline());
        if (plugin.getMetadata().getJenkinsVersion() != null) {
            modernizationMetadata.setTargetBaseline(
                    plugin.getMetadata().getJenkinsVersion().replaceAll("(\\d+\\.\\d+)\\.\\d+", "$1"));
        }
        try {
            modernizationMetadata.setPluginRepository(
                    ghService.getRepository(plugin, RepoType.PLUGIN).getHttpTransportUrl());
        } catch (PluginProcessingException e) {
            LOG.warn("Skipping GitHub repo fetch in CI test for plugin {}", plugin.getName());
        }
        modernizationMetadata.setPluginVersion(pluginService.extractVersion(plugin));
        modernizationMetadata.setMigrationName(plugin.getConfig().getRecipe().getDisplayName());
        modernizationMetadata.setMigrationDescription(
                plugin.getConfig().getRecipe().getDescription());
        modernizationMetadata.setPluginName(plugin.getName());
        modernizationMetadata.setTags(plugin.getConfig().getRecipe().getTags());
        modernizationMetadata.setMigrationId(plugin.getConfig().getRecipe().getName());
        modernizationMetadata.setPullRequestUrl(plugin.getPullRequestUrl());
        // if the there is any PR created, set the status to open by default
        if (plugin.getPullRequestUrl() != null && !plugin.getPullRequestUrl().isEmpty()) {
            modernizationMetadata.setPullRequestStatus("open");
        }
        modernizationMetadata.setDryRun(config.isDryRun());
        // get the diff stats for the plugin
        DiffStats diffStats = plugin.getDiffStats(ghService, config.isDryRun());
        modernizationMetadata.setAdditions(diffStats.additions());
        modernizationMetadata.setDeletions(diffStats.deletions());
        modernizationMetadata.setChangedFiles(diffStats.changedFiles());
        if (plugin.hasErrors() || plugin.hasPreconditionErrors()) {
            modernizationMetadata.setMigrationStatus("fail");
        } else {
            modernizationMetadata.setMigrationStatus("success");
        }
        plugin.setModernizationMetadata(modernizationMetadata);
        modernizationMetadata.save();
        LOG.info(
                "Modernization metadata for plugin {}: {}",
                plugin.getName(),
                modernizationMetadata.getLocation().toAbsolutePath());
    }

    /**
     * Validate modernization metadata for a plugin
     * @param plugin The plugin
     */
    public void validateModernizationMetadata(Plugin plugin) {
        if (plugin.isLocal()) {
            LOG.warn("Skipping modernization metadata validation for local plugin {}.", plugin.getName());
            return;
        }
        if (plugin.getModernizationMetadata() == null) {
            LOG.warn("Plugin {} has no modernization metadata. Skipping validation.", plugin.getName());
            return;
        }
        if (plugin.getModernizationMetadata().validate()) {
            LOG.info("Plugin {} modernization metadata is valid.", plugin.getName());
        } else {
            throw new ModernizerException("Plugin " + plugin.getName() + " has invalid modernization metadata.");
        }
    }

    /**
     * Metadata cached with precondition errors was saved before running Maven, so it only lists the errors
     * found on that tree and holds no plugin data. Reusing it would remediate only those errors and skip the
     * other ones of the fresh checkout, so it is discarded to collect the metadata again.
     * @param plugin The plugin
     */
    private void discardPreconditionOnlyMetadata(Plugin plugin) {
        if (plugin.hasPreconditionErrors()) {
            LOG.debug(
                    "Discarding cached metadata of plugin {} with precondition errors {}",
                    plugin.getName(),
                    plugin.getPreconditionErrors());
            plugin.setMetadata(null);
        }
    }

    /**
     * Remediate precondition errors of the working tree when the metadata comes from the cache.
     * The cached metadata was collected on a remediated tree, but each run starts from a fresh checkout.
     * @param plugin The plugin
     */
    private void remediateCachedPreconditions(Plugin plugin) {
        if (plugin.getMetadata() == null || plugin.hasErrors() || plugin.hasPreconditionErrors()) {
            return;
        }
        Set<PreconditionError> remaining = plugin.findPreconditionErrors().stream()
                .filter(preconditionError -> !remediate(plugin, preconditionError))
                .collect(Collectors.toSet());
        if (!remaining.isEmpty()) {
            plugin.getMetadata().setErrors(remaining);
        }
    }

    /**
     * Remediate a precondition error
     * @param plugin The plugin
     * @param preconditionError The precondition error
     * @return true if the error was remediated
     */
    private boolean remediate(Plugin plugin, PreconditionError preconditionError) {
        boolean remediated = preconditionError.remediate(plugin);
        LOG.info(
                "Precondition error {} was {}remediated for plugin {}",
                preconditionError,
                remediated ? "" : "not ",
                plugin.getName());
        return remediated;
    }

    /**
     * Set the JDK deduced from jenkins.version when the metadata has none
     * @param plugin The plugin
     * @param jdk The JDK supporting the plugin jenkins.version
     */
    private void applyFallbackJdk(Plugin plugin, JDK jdk) {
        plugin.getMetadata().setJdks(Set.of(jdk));
        plugin.getMetadata().save();
        LOG.debug("Metadata after fallback: {}", plugin.getMetadata().toJson());
    }

    /**
     * Compile a plugin
     * @param plugin The plugin to compile
     */
    Path pomForImplicitJdkFallback(Plugin plugin) {
        return plugin.getMavenPomDirectory().resolve("pom.xml");
    }

    private JDK compilePlugin(Plugin plugin) {
        PluginMetadata metadata = plugin.getMetadata();
        JDK jdk = JDK.min(metadata.getJdks(), metadata.getJenkinsVersion());
        plugin.withJDK(jdk);
        plugin.clean(mavenInvoker);
        plugin.compile(mavenInvoker);
        return jdk;
    }

    /**
     * Verify a plugin and return the first JDK that successfully verifies it, starting from the target JDK and moving backward
     * @param plugin The plugin to verify
     * @return The JDK that verifies the plugin
     */
    private JDK verifyPlugin(Plugin plugin) {
        PluginMetadata metadata = plugin.getMetadata();
        String jenkinsVersion = getJenkinsVersionAfterRecipes(plugin);

        // Determine the JDK
        JDK jdk;
        if (metadata.getJdks() == null || metadata.getJdks().isEmpty()) {
            jdk = JDK.JAVA_25;
            LOG.info(
                    "No JDKs found in metadata for plugin {}. Using same JDK as rewrite for verification",
                    plugin.getName());
        } else {
            jdk = JDK.min(metadata.getJdks(), jenkinsVersion);
            LOG.info("Using minimum JDK {} from metadata for plugin {}", jdk.getMajor(), plugin.getName());
        }
        // If the plugin was modernized we should find next JDK compatible
        // For example a Java 8 plugin was modernized to Java 11
        while (JDK.hasNext(jdk) && !jdk.supported(jenkinsVersion)) {
            jdk = jdk.next();
        }

        // Build it
        plugin.withJDK(jdk);
        plugin.clean(mavenInvoker);
        plugin.format(mavenInvoker);
        plugin.verify(mavenInvoker);
        if (plugin.hasErrors()) {
            LOG.warn("Plugin {} failed to verify with JDK {}", plugin.getName(), jdk.getMajor());
        }

        return jdk;
    }

    /**
     * Get the Jenkins version of a plugin after the recipes ran.
     * The metadata is collected before the recipes, so its version is outdated if they upgraded Jenkins.
     * @param plugin The plugin
     * @return The version from the module pom or its parents in the same sources, or from the metadata if none sets it
     * or if it can't be resolved
     */
    private String getJenkinsVersionAfterRecipes(Plugin plugin) {
        // The local repository of a local plugin is the module itself, so find the root pom from the module
        Path pom = plugin.getMavenPomDirectory().resolve("pom.xml");
        Set<Path> visited = new HashSet<>();
        String jenkinsVersion = null;
        String baseline = null;
        while (pom != null && Files.isRegularFile(pom) && visited.add(pom)) {
            StaticPomParser parser = new StaticPomParser(pom.toString());
            // A property of the module overrides the one of its parents
            jenkinsVersion = jenkinsVersion == null ? parser.getJenkinsVersion() : jenkinsVersion;
            baseline = baseline == null ? parser.getBaseline() : baseline;
            pom = parser.getLocalParentPom();
        }
        jenkinsVersion = StaticPomParser.resolveJenkinsVersion(jenkinsVersion, baseline);
        return jenkinsVersion == null || jenkinsVersion.contains("${")
                ? plugin.getMetadata().getJenkinsVersion()
                : jenkinsVersion;
    }

    /**
     * Collect results from the plugins and display a summary
     * @param plugins The plugins
     */
    private void printResults(List<Plugin> plugins) {
        for (Plugin plugin : plugins) {
            LOG.info("*************");
            LOG.info("Plugin: {}", plugin.getName());

            // Display error
            if (plugin.hasErrors()) {
                for (PluginProcessingException error : plugin.getErrors()) {
                    LOG.error("Error: {}", error.getMessage());
                    if (config.isDebug()) {
                        LOG.error("Stacktrace: ", error);
                        break;
                    }
                }
                // A dry run still shows the changes of a plugin that failed verification
                if (config.isDryRun() && !plugin.getModifiedFiles().isEmpty()) {
                    LOG.info(
                            "Dry run mode. Changes were made on " + plugin.getLocalRepository() + " but not committed");
                    printModifiedFiles(plugin);
                }
            }
            // Display what's done
            else if (plugin.getMetadata() != null) {
                if (config.isFetchMetadataOnly()) {
                    LOG.info(
                            "Metadata was fetched for plugin {} and is available at {}",
                            plugin.getName(),
                            plugin.getMetadata().getLocation().toAbsolutePath());
                } else if (plugin.getModifiedFiles().isEmpty()) {
                    LOG.info("Recipe didn't make any change.");
                } else if (config.isDryRun()) {
                    LOG.info(
                            "Dry run mode. Changes were made on " + plugin.getLocalRepository() + " but not committed");
                    printModifiedFiles(plugin);
                } else if (plugin.isLocal()) {
                    LOG.info("Changes were made on " + plugin.getLocalRepository());
                    printModifiedFiles(plugin);
                } else if (!plugin.hasErrors()) {
                    // Changes were made
                    LOG.info("Pull request was open on "
                            + plugin.getRemoteRepository(this.ghService).getHtmlUrl());
                    printModifiedFiles(plugin);
                }
            }
            // Plugin was skipped early (no metadata and no errors)
            else {
                LOG.info("Plugin {} was skipped", plugin.getName());
            }
            LOG.info("*************");
        }
    }

    private void printModifiedFiles(Plugin plugin) {
        for (String modification : plugin.getModifiedFiles()) {
            LOG.info("Modified file: {}", modification);
        }
    }
}
