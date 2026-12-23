package io.jenkins.tools.pluginmodernizer.tui;

import java.util.List;

/**
 * Health score and open pull requests of a plugin, shown by the status action
 *
 * @param name plugin name
 * @param version latest released version, null if unknown
 * @param installations installations, null if unknown
 * @param healthScore total health score, null if unknown
 * @param healthUrl page of the plugin on the health score site
 * @param repositoryUrl GitHub page of the repository, null if unknown
 * @param flags notable labels such as deprecated or up for adoption
 * @param categories health score categories, worst first
 * @param pullRequests open pull requests, most recent first
 * @param errors parts that could not be collected
 * @param labels labels in the update center, like api-plugin
 */
public record PluginStatusInfo(
        String name,
        String version,
        Integer installations,
        Double healthScore,
        String healthUrl,
        String repositoryUrl,
        List<String> flags,
        List<Category> categories,
        List<PullRequest> pullRequests,
        List<String> errors,
        List<String> labels) {

    public PluginStatusInfo {
        flags = List.copyOf(flags);
        categories = List.copyOf(categories);
        pullRequests = List.copyOf(pullRequests);
        errors = List.copyOf(errors);
        labels = List.copyOf(labels);
    }

    /**
     * @param name category name
     * @param value score out of 100
     * @param reason first reason of the score, empty if none
     * @param link first link to improve the score, null if none
     */
    public record Category(String name, double value, String reason, String link) {}

    /**
     * @param number pull request number
     * @param title title
     * @param author author login
     * @param url web page
     * @param draft true for a draft
     * @param age short age like 3d
     * @param fromModernizer true if opened by the modernizer
     */
    public record PullRequest(
            int number, String title, String author, String url, boolean draft, String age, boolean fromModernizer) {}
}
