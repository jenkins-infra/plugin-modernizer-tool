package io.jenkins.tools.pluginmodernizer.core.campaign;

import io.jenkins.tools.pluginmodernizer.core.config.Config;
import io.jenkins.tools.pluginmodernizer.core.impl.PluginModernizer;
import io.jenkins.tools.pluginmodernizer.core.model.Plugin;
import io.jenkins.tools.pluginmodernizer.core.model.PluginProcessingException;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * Default stage runner backed by the existing PluginModernizer orchestration.
 */
@Singleton
public class DefaultCampaignModernizerRunner implements CampaignModernizerRunner {

    @Inject
    private PluginModernizer modernizer;

    // shortcut: PluginModernizer shares one Config, so stages run one at a time even with concurrency > 1
    @Override
    public synchronized CampaignStageReport runStage(Config stageConfig, CampaignStage stage) {
        Instant startedAt = Instant.now();
        Plugin plugin = stageConfig.getPlugins().get(0);
        List<String> errors = new ArrayList<>();

        try {
            modernizer.start(List.of(plugin), stageConfig.getRecipe(), true);
        } catch (Exception e) {
            errors.add(messageOf(e));
        }

        errors.addAll(plugin.getErrors().stream()
                .map(PluginProcessingException::getMessage)
                .collect(LinkedHashSet::new, LinkedHashSet::add, LinkedHashSet::addAll));
        if (plugin.hasPreconditionErrors()) {
            plugin.getPreconditionErrors().stream().map(Object::toString).forEach(errors::add);
        }

        Instant finishedAt = Instant.now();
        CampaignStageReport report = new CampaignStageReport();
        report.setStageName(
                stage.getName() != null && !stage.getName().isBlank() ? stage.getName() : stage.getRecipe());
        report.setRecipe(stageConfig.getRecipe().getName());
        report.setSuccess(errors.isEmpty());
        report.setStartedAt(startedAt.toString());
        report.setFinishedAt(finishedAt.toString());
        report.setDurationMillis(finishedAt.toEpochMilli() - startedAt.toEpochMilli());
        if (plugin.getLocalRepository() != null) {
            report.setLocalRepository(
                    plugin.getLocalRepository().toAbsolutePath().toString());
        }
        report.setModifiedFiles(plugin.getModifiedFiles().stream()
                .sorted(Comparator.naturalOrder())
                .toList());
        report.setErrors(List.copyOf(errors));
        return report;
    }

    private String messageOf(Exception e) {
        return e.getMessage() != null && !e.getMessage().isBlank()
                ? e.getMessage()
                : e.getClass().getName();
    }
}
