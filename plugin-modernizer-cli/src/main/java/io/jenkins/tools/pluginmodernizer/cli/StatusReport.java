package io.jenkins.tools.pluginmodernizer.cli;

import io.jenkins.tools.pluginmodernizer.core.model.PluginStatus;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * Text report of the {@code status} command
 */
public final class StatusReport {

    private StatusReport() {}

    /**
     * @param status the status of a plugin
     * @param now the current time, to show the age of pull requests
     * @return the lines of the report
     */
    public static List<String> lines(PluginStatus status, Instant now) {
        List<String> lines = new ArrayList<>();
        lines.add("%s%s".formatted(status.name(), status.version() == null ? "" : " " + status.version()));
        if (status.repositoryUrl() != null) {
            lines.add("  Repository     " + status.repositoryUrl());
        }
        if (status.installations() != null) {
            lines.add("  Installations  %,d".formatted(status.installations()));
        }
        List<String> flags = new ArrayList<>();
        if (status.deprecated()) {
            flags.add("deprecated");
        }
        if (status.forAdoption()) {
            flags.add("up for adoption");
        }
        if (!flags.isEmpty()) {
            lines.add("  Flags          " + String.join(", ", flags));
        }
        if (!status.labels().isEmpty()) {
            lines.add("  Labels         " + String.join(", ", status.labels()));
        }
        if (status.healthScore() != null) {
            lines.add("  Health score   %s/100  %s".formatted(score(status.healthScore()), status.healthScoreUrl()));
            for (PluginStatus.HealthCategory category : status.health()) {
                lines.add("    %s %-26s %5s  weight %s"
                        .formatted(
                                category.isMax() ? "✓" : "✗",
                                category.name(),
                                score(category.value()),
                                score(category.weight())));
                if (!category.isMax()) {
                    category.reasons().stream().limit(3).forEach(reason -> lines.add("        " + reason));
                }
            }
        }
        if (status.repository() != null
                && status.errors().stream().noneMatch(error -> error.startsWith("Pull requests"))) {
            lines.add("  Open pull requests  %d (%d from the modernizer)"
                    .formatted(
                            status.pullRequests().size(),
                            status.modernizerPullRequests().size()));
            for (PluginStatus.PullRequest pr : status.pullRequests()) {
                lines.add("    %s #%-5d %s%s · %s · %s"
                        .formatted(
                                pr.fromModernizer() ? "★" : " ",
                                pr.number(),
                                pr.draft() ? "[draft] " : "",
                                pr.title(),
                                pr.author() == null ? "?" : pr.author(),
                                age(pr.createdAt(), now)));
                lines.add("             " + pr.url());
            }
        }
        for (String error : status.errors()) {
            lines.add("  ! " + error);
        }
        return lines;
    }

    /**
     * One line per plugin, worst health score first, without pull requests
     * @param statuses the statuses
     * @return a header then the lines
     */
    public static List<String> summary(List<PluginStatus> statuses) {
        int width = Math.max(
                6,
                statuses.stream()
                        .mapToInt(status -> status.name().length())
                        .max()
                        .orElse(0));
        String format = "%-" + width + "s  %6s  %-28s  %9s  %s";
        List<String> lines = new ArrayList<>();
        lines.add(format.formatted("PLUGIN", "SCORE", "VERSION", "INSTALLS", "TO IMPROVE"));
        statuses.stream()
                .sorted(Comparator.comparingDouble(
                                (PluginStatus status) -> status.healthScore() == null ? -1 : status.healthScore())
                        .thenComparing(PluginStatus::name))
                .forEach(status -> lines.add(format.formatted(
                                status.name(),
                                status.healthScore() == null ? "?" : score(status.healthScore()),
                                status.version() == null ? "?" : status.version(),
                                status.installations() == null ? "?" : "%,d".formatted(status.installations()),
                                toImprove(status))
                        .stripTrailing()));
        return lines;
    }

    /**
     * @return the categories missing points, or the errors when the status is incomplete
     */
    static String toImprove(PluginStatus status) {
        if (!status.errors().isEmpty()) {
            return "! " + String.join("; ", status.errors());
        }
        return status.health().stream()
                .filter(category -> !category.isMax())
                .map(category -> "%s %s".formatted(category.name(), score(category.value())))
                .collect(Collectors.joining(", "));
    }

    static String score(double value) {
        return value == Math.rint(value) ? String.valueOf((long) value) : String.format(Locale.ROOT, "%.1f", value);
    }

    /**
     * @return a short age like 3d, 5h or 2mo
     */
    public static String age(Instant createdAt, Instant now) {
        if (createdAt == null) {
            return "?";
        }
        Duration age = Duration.between(createdAt, now);
        if (age.isNegative() || age.toHours() < 1) {
            return Math.max(0, age.toMinutes()) + "m";
        }
        if (age.toDays() < 1) {
            return age.toHours() + "h";
        }
        if (age.toDays() < 60) {
            return age.toDays() + "d";
        }
        if (age.toDays() < 730) {
            return age.toDays() / 30 + "mo";
        }
        return age.toDays() / 365 + "y";
    }
}
