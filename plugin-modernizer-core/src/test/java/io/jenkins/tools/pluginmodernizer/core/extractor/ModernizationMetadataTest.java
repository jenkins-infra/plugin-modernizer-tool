package io.jenkins.tools.pluginmodernizer.core.extractor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.jenkins.tools.pluginmodernizer.core.impl.CacheManager;
import io.jenkins.tools.pluginmodernizer.core.model.Plugin;
import io.jenkins.tools.pluginmodernizer.core.utils.JsonUtils;
import java.nio.file.Path;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Unit tests for {@link ModernizationMetadata}.
 */
@Execution(ExecutionMode.CONCURRENT)
public class ModernizationMetadataTest {

    private static ModernizationMetadata createValidMetadata() {
        ModernizationMetadata metadata = new ModernizationMetadata();
        metadata.setPluginName("example-plugin");
        metadata.setPluginRepository("https://github.com/jenkinsci/example-plugin.git");
        metadata.setPluginVersion("1.0.0");
        metadata.setEffectiveBaseline("2.479");
        metadata.setTargetBaseline("2.504");
        metadata.setJenkinsVersion("2.479.3");
        metadata.setMigrationName("Upgrade parent version");
        metadata.setMigrationDescription("Upgrade the plugin parent POM.");
        metadata.setMigrationStatus("success");
        metadata.setTags(Set.of("parent"));
        metadata.setMigrationId("io.jenkins.tools.pluginmodernizer.UpgradeParent");
        metadata.setDryRun(false);
        metadata.setAdditions(5);
        metadata.setDeletions(2);
        metadata.setChangedFiles(1);
        return metadata;
    }

    @Test
    public void testValidateReturnsTrueWhenAllRequiredFieldsPresent() {
        ModernizationMetadata metadata = createValidMetadata();
        assertNull(metadata.getCampaignId());
        assertTrue(metadata.validate());

        metadata.setCampaignId("java-21-baseline");
        assertTrue(metadata.validate());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "pluginName",
                "pluginRepository",
                "pluginVersion",
                "effectiveBaseline",
                "targetBaseline",
                "jenkinsVersion",
                "migrationName",
                "migrationDescription",
                "migrationStatus",
                "tags",
                "emptyTags",
                "migrationId",
                "additions",
                "deletions",
                "changedFiles"
            })
    public void testValidateReturnsFalseWhenRequiredFieldMissing(String field) {
        ModernizationMetadata metadata = createValidMetadata();
        switch (field) {
            case "pluginName" -> metadata.setPluginName(null);
            case "pluginRepository" -> metadata.setPluginRepository(null);
            case "pluginVersion" -> metadata.setPluginVersion(null);
            case "effectiveBaseline" -> metadata.setEffectiveBaseline(null);
            case "targetBaseline" -> metadata.setTargetBaseline(null);
            case "jenkinsVersion" -> metadata.setJenkinsVersion(null);
            case "migrationName" -> metadata.setMigrationName(null);
            case "migrationDescription" -> metadata.setMigrationDescription(null);
            case "migrationStatus" -> metadata.setMigrationStatus(null);
            case "tags" -> metadata.setTags(null);
            case "emptyTags" -> metadata.setTags(Set.of());
            case "migrationId" -> metadata.setMigrationId(null);
            case "additions" -> metadata.setAdditions(null);
            case "deletions" -> metadata.setDeletions(null);
            case "changedFiles" -> metadata.setChangedFiles(null);
            default -> throw new IllegalArgumentException("Unexpected field: " + field);
        }
        assertFalse(metadata.validate());
    }

    @Test
    public void testSerializationOmitsNullCampaignId() {
        ModernizationMetadata metadata = createValidMetadata();
        String json = JsonUtils.toJson(metadata);
        assertFalse(json.contains("campaignId"), "Null campaignId should be omitted from JSON: " + json);
    }

    @Test
    public void testSerializationIncludesCampaignIdWhenSet() {
        ModernizationMetadata metadata = createValidMetadata();
        metadata.setCampaignId("repo-hygiene");
        String json = JsonUtils.toJson(metadata);
        assertTrue(json.contains("\"campaignId\":\"repo-hygiene\""), "Expected campaignId in JSON: " + json);
    }

    @Test
    public void testSaveAndRefreshRoundTripWithCampaignId(@TempDir Path tempDir) {
        CacheManager cacheManager = new CacheManager(tempDir);
        cacheManager.init();
        Plugin plugin = Plugin.build("example-plugin");

        ModernizationMetadata metadata = new ModernizationMetadata(cacheManager, plugin);
        metadata.setPluginName("example-plugin");
        metadata.setPluginRepository("https://github.com/jenkinsci/example-plugin.git");
        metadata.setPluginVersion("1.0.0");
        metadata.setEffectiveBaseline("2.479");
        metadata.setTargetBaseline("2.504");
        metadata.setJenkinsVersion("2.479.3");
        metadata.setMigrationName("Upgrade parent version");
        metadata.setMigrationDescription("Upgrade the plugin parent POM.");
        metadata.setMigrationStatus("success");
        metadata.setTags(Set.of("parent"));
        metadata.setMigrationId("io.jenkins.tools.pluginmodernizer.UpgradeParent");
        metadata.setCampaignId("java-21-baseline");
        metadata.setDryRun(false);
        metadata.setAdditions(5);
        metadata.setDeletions(2);
        metadata.setChangedFiles(1);
        metadata.save();

        ModernizationMetadata loaded = metadata.refresh();
        assertNotNull(loaded);
        assertEquals("java-21-baseline", loaded.getCampaignId());
        assertEquals("example-plugin", loaded.getPluginName());
        assertEquals("success", loaded.getMigrationStatus());
        assertTrue(loaded.validate());
    }
}
