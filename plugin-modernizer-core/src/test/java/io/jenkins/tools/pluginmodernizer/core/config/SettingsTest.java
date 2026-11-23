package io.jenkins.tools.pluginmodernizer.core.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

public class SettingsTest {

    @Test
    public void testGetBomArtifactId() {
        String jenkinsVersion = Settings.getJenkinsMinimumVersion();
        assertNotNull(jenkinsVersion, "Jenkins minimum version should not be null");
        String bomArtifactId = Settings.getBomArtifactId();
        if (Settings.JENKINS_VERSION_LTS_PATTERN.test(jenkinsVersion)) {
            int lastIndex = jenkinsVersion.lastIndexOf(".");
            String prefix = jenkinsVersion.substring(0, lastIndex);
            assertEquals("bom-" + prefix + ".x", bomArtifactId);
        } else {
            assertEquals("bom-weekly", bomArtifactId);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"2.479.1", "2.452.3", "2.440.1", "2.387.3", "1.651.2"})
    public void testJenkinsVersionLtsPatternMatchesLtsVersions(String version) {
        assertTrue(Settings.JENKINS_VERSION_LTS_PATTERN.test(version), "Should match LTS version: " + version);
    }

    @ParameterizedTest
    @ValueSource(strings = {"2.480", "2.452", "2.400", "2.479.1.1", "weekly", "", "2.x", "master"})
    public void testJenkinsVersionLtsPatternRejectsNonLtsVersions(String version) {
        assertFalse(Settings.JENKINS_VERSION_LTS_PATTERN.test(version), "Should reject non-LTS version: " + version);
    }

    @Test
    public void testGetJenkinsMinimumBaseline() {
        String jenkinsVersion = Settings.getJenkinsMinimumVersion();
        String baseline = Settings.getJenkinsMinimumBaseline();
        if (Settings.JENKINS_VERSION_LTS_PATTERN.test(jenkinsVersion)) {
            int lastIndex = jenkinsVersion.lastIndexOf(".");
            assertEquals(jenkinsVersion.substring(0, lastIndex), baseline);
        } else {
            assertEquals(jenkinsVersion, baseline);
        }
    }
}
