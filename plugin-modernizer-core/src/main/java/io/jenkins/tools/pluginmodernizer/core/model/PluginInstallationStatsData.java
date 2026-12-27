package io.jenkins.tools.pluginmodernizer.core.model;

import io.jenkins.tools.pluginmodernizer.core.impl.CacheManager;
import java.nio.file.Path;
import java.util.Map;

public class PluginInstallationStatsData extends CacheEntry<PluginInstallationStatsData> {

    /**
     * Plugins in the installation stats mapped by their name
     */
    private Map<String, Integer> plugins;

    private String sourceUrl;

    public PluginInstallationStatsData(CacheManager cacheManager) {
        super(cacheManager, PluginInstallationStatsData.class, CacheManager.INSTALLATION_STATS_KEY, Path.of("."));
    }

    public String getSourceUrl() {
        return sourceUrl;
    }

    public void setSourceUrl(String sourceUrl) {
        this.sourceUrl = sourceUrl;
    }

    public Map<String, Integer> getPlugins() {
        return plugins;
    }

    public void setPlugins(Map<String, Integer> plugins) {
        this.plugins = plugins;
    }
}
