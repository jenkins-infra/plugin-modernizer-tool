package io.jenkins.tools.pluginmodernizer.core.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.jenkins.tools.pluginmodernizer.core.config.Settings;
import io.jenkins.tools.pluginmodernizer.core.model.ModernizerException;
import org.apache.maven.artifact.versioning.ComparableVersion;
import org.junit.jupiter.api.Test;

class MavenVersionValidationTest {
    @Test
    void reportsDetectedAndMinimumMavenVersionsWhenVersionIsTooOld() {
        MavenInvoker invoker = new MavenInvoker() {
            @Override
            public ComparableVersion getMavenVersion() {
                return new ComparableVersion("3.9.11");
            }
        };

        ModernizerException exception = assertThrows(ModernizerException.class, invoker::validateMavenVersion);
        assertThat(exception)
                .hasMessage("Maven version detected 3.9.11, is too old. Please use at least version "
                        + Settings.MAVEN_MINIMAL_VERSION);
    }
}
