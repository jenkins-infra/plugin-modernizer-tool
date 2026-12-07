package io.jenkins.tools.pluginmodernizer.core.model;

import java.time.Instant;
import java.util.List;

/**
 * What a maintainer wants to know about a plugin before modernizing it: its health score and the pull requests
 * waiting on its repository. Each part is collected on its own, a part that cannot be collected is reported in
 * {@link #errors()} and left empty.
 *
 * @param name plugin name
 * @param repository repository name in the jenkinsci organization, null if unknown
 * @param version latest version in the update center, null if unknown
 * @param installations installations reported by the installation statistics, null if unknown
 * @param healthScore total health score, null if unknown
 * @param health health score categories, worst first
 * @param deprecated true if the update center marks the plugin as deprecated
 * @param forAdoption true if the plugin is up for adoption
 * @param pullRequests open pull requests, most recent first
 * @param errors parts that could not be collected
 * @param labels labels of the plugin in the update center, like api-plugin, from the topics of its repository
 */
public record PluginStatus(
        String name,
        String repository,
        String version,
        Integer installations,
        Double healthScore,
        List<HealthCategory> health,
        boolean deprecated,
        boolean forAdoption,
        List<PullRequest> pullRequests,
        List<String> errors,
        List<String> labels) {

    /**
     * Base URL of the plugin health score site
     */
    public static final String HEALTH_SCORE_SITE = "https://plugin-health.jenkins.io/scores/";

    public PluginStatus {
        health = List.copyOf(health);
        pullRequests = List.copyOf(pullRequests);
        errors = List.copyOf(errors);
        labels = labels == null ? List.of() : List.copyOf(labels);
    }

    /**
     * Status without labels
     */
    public PluginStatus(
            String name,
            String repository,
            String version,
            Integer installations,
            Double healthScore,
            List<HealthCategory> health,
            boolean deprecated,
            boolean forAdoption,
            List<PullRequest> pullRequests,
            List<String> errors) {
        this(
                name,
                repository,
                version,
                installations,
                healthScore,
                health,
                deprecated,
                forAdoption,
                pullRequests,
                errors,
                List.of());
    }

    /**
     * @return the page of the plugin on the health score site
     */
    public String healthScoreUrl() {
        return HEALTH_SCORE_SITE + name;
    }

    /**
     * @return the GitHub page of the repository, null if unknown
     */
    public String repositoryUrl() {
        return repository == null ? null : "https://github.com/jenkinsci/" + repository;
    }

    /**
     * @return the open pull requests opened by the modernizer
     */
    public List<PullRequest> modernizerPullRequests() {
        return pullRequests.stream().filter(PullRequest::fromModernizer).toList();
    }

    /**
     * A category of the health score, like security or documentation
     *
     * @param name category name
     * @param value score of the category, out of 100
     * @param weight weight of the category in the total score
     * @param reasons why the category got its score
     * @param resolutions how to improve the score, usually links
     */
    public record HealthCategory(
            String name, double value, double weight, List<String> reasons, List<String> resolutions) {

        public HealthCategory {
            reasons = List.copyOf(reasons);
            resolutions = List.copyOf(resolutions);
        }

        /**
         * @return true if the category has the maximum score
         */
        public boolean isMax() {
            return value >= 100;
        }
    }

    /**
     * An open pull request of the plugin repository
     *
     * @param number pull request number
     * @param title title
     * @param author login of the author, null if unknown
     * @param url web page of the pull request
     * @param draft true for a draft
     * @param branch head branch
     * @param createdAt creation time, null if unknown
     * @param fromModernizer true if the branch was pushed by the modernizer
     */
    public record PullRequest(
            int number,
            String title,
            String author,
            String url,
            boolean draft,
            String branch,
            Instant createdAt,
            boolean fromModernizer) {}
}
