package io.jenkins.tools.pluginmodernizer.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.jenkins.tools.pluginmodernizer.core.model.JDK;
import io.jenkins.tools.pluginmodernizer.tui.DoctorCheck;
import io.jenkins.tools.pluginmodernizer.tui.DoctorCheck.Level;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DoctorReportTest {

    @TempDir
    Path base;

    @Test
    void usesSdkManJdkWhenInstalled() throws Exception {
        Path sdkMan = base.resolve("candidates/java/21.0.13.1+2-tem");
        Files.createDirectories(sdkMan);
        Files.writeString(sdkMan.resolve("release"), "IMPLEMENTOR=\"Eclipse Adoptium\"\nJAVA_VERSION=\"21.0.13\"\n");
        Path cached = base.resolve(".jdks/plugin-modernizer-jdk-21");

        List<DoctorCheck> checks =
                DoctorReport.jdkChecks(List.of(JDK.JAVA_21), jdk -> sdkMan, jdk -> Optional.of(cached));

        assertEquals(2, checks.size());
        assertEquals(Level.OK, checks.get(0).level());
        assertEquals("JDK 21 · SDKMAN", checks.get(0).name());
        assertEquals("21.0.13 · " + sdkMan + " · used", checks.get(0).value());
        assertEquals(Level.INFO, checks.get(1).level());
        assertEquals(cached.toString(), checks.get(1).value());
    }

    @Test
    void usesCachedJdkAndListsOtherSdkManVersions() throws Exception {
        Path candidates = base.resolve("candidates/java");
        Files.createDirectories(candidates.resolve("17.0.19-tem"));
        Files.createDirectories(candidates.resolve("21.0.10-tem"));
        Path cached = base.resolve(".jdks/plugin-modernizer-jdk-17");

        List<DoctorCheck> checks = DoctorReport.jdkChecks(
                List.of(JDK.JAVA_17), jdk -> candidates.resolve("17.0.21.1+2-tem"), jdk -> Optional.of(cached));

        assertEquals(Level.INFO, checks.get(0).level());
        assertEquals(
                "17.0.21.1+2-tem not installed, found 17.0.19-tem",
                checks.get(0).value());
        assertEquals(Level.OK, checks.get(1).level());
        assertEquals(cached + " · used", checks.get(1).value());
    }

    @Test
    void warnsWhenJdkMustBeDownloaded() {
        List<DoctorCheck> checks = DoctorReport.jdkChecks(
                List.of(JDK.JAVA_25, JDK.JAVA_11), jdk -> base.resolve("missing"), jdk -> Optional.empty());

        assertEquals(
                List.of("JDK 11 · SDKMAN", "JDK 11 · cache", "JDK 25 · SDKMAN", "JDK 25 · cache"),
                checks.stream().map(DoctorCheck::name).toList());
        assertEquals(Level.WARNING, checks.get(1).level());
        assertEquals("not downloaded, fetched on first use", checks.get(1).value());
    }
}
