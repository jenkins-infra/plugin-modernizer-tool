package io.jenkins.tools.pluginmodernizer.core.extractor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.jenkins.tools.pluginmodernizer.core.model.JDK;
import io.jenkins.tools.pluginmodernizer.core.model.Platform;
import io.jenkins.tools.pluginmodernizer.core.model.PlatformConfig;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;

/**
 * Unit tests for {@link PluginMetadata}.
 */
@Execution(ExecutionMode.CONCURRENT)
public class PluginMetadataTest {

    @Test
    public void testGetFileWhenCommonFilesIsNull() {
        PluginMetadata metadata = new PluginMetadata();
        assertNull(metadata.getFile(Path.of("Jenkinsfile")));
    }

    @Test
    public void testHasFileByPathWhenCommonFilesIsNull() {
        PluginMetadata metadata = new PluginMetadata();
        assertFalse(metadata.hasFile(Path.of("Jenkinsfile")));
    }

    @Test
    public void testHasFileByArchetypeCommonFileWhenCommonFilesIsNull() {
        PluginMetadata metadata = new PluginMetadata();
        assertFalse(metadata.hasFile(ArchetypeCommonFile.JENKINSFILE));
    }

    @Test
    public void testGetFileWhenCommonFilesIsPresent() {
        PluginMetadata metadata = new PluginMetadata();
        metadata.setCommonFiles(List.of(ArchetypeCommonFile.JENKINSFILE));
        assertEquals(ArchetypeCommonFile.JENKINSFILE, metadata.getFile(Path.of("Jenkinsfile")));
        assertNull(metadata.getFile(Path.of("nonexistent")));
    }

    @Test
    public void testHasFileByPathWhenCommonFilesIsPresent() {
        PluginMetadata metadata = new PluginMetadata();
        metadata.setCommonFiles(List.of(ArchetypeCommonFile.JENKINSFILE));
        assertTrue(metadata.hasFile(Path.of("Jenkinsfile")));
        assertFalse(metadata.hasFile(Path.of("nonexistent")));
    }

    @Test
    public void testHasFileByArchetypeCommonFileWhenCommonFilesIsPresent() {
        PluginMetadata metadata = new PluginMetadata();
        metadata.setCommonFiles(List.of(ArchetypeCommonFile.JENKINSFILE));
        assertTrue(metadata.hasFile(ArchetypeCommonFile.JENKINSFILE));
        assertFalse(metadata.hasFile(ArchetypeCommonFile.POM));
    }

    @Test
    public void testSetJdksReplacesPreviousJdks() {
        PluginMetadata metadata = new PluginMetadata();
        metadata.setJdks(Set.of(JDK.JAVA_8));
        metadata.setJdks(Set.of(JDK.JAVA_21));
        assertEquals(Set.of(JDK.JAVA_21), metadata.getJdks());
    }

    @Test
    public void testSetJdksReplacesImplicitPlatforms() {
        PluginMetadata metadata = new PluginMetadata();
        metadata.addPlatform(new PlatformConfig(Platform.LINUX, JDK.JAVA_8, null, true));
        metadata.addPlatform(new PlatformConfig(Platform.WINDOWS, JDK.JAVA_8, null, true));
        metadata.setJdks(Set.of(JDK.JAVA_21));
        assertEquals(Set.of(JDK.JAVA_21), metadata.getJdks());
    }

    @Test
    public void testSetJdksKeepsExplicitPlatforms() {
        PluginMetadata metadata = new PluginMetadata();
        metadata.addPlatform(Platform.LINUX, JDK.JAVA_17, null);
        metadata.setJdks(Set.of(JDK.JAVA_21));
        assertEquals(Set.of(JDK.JAVA_17, JDK.JAVA_21), metadata.getJdks());
    }

    @Test
    public void testSetJdksWithNullKeepsExistingJdks() {
        PluginMetadata metadata = new PluginMetadata();
        metadata.setJdks(Set.of(JDK.JAVA_21));
        metadata.setJdks(null);
        assertEquals(Set.of(JDK.JAVA_21), metadata.getJdks());
    }

    @Test
    public void testSetJdksIgnoresNullElements() {
        PluginMetadata metadata = new PluginMetadata();
        Set<JDK> jdks = new HashSet<>();
        jdks.add(JDK.JAVA_21);
        jdks.add(null);
        metadata.setJdks(jdks);
        assertEquals(Set.of(JDK.JAVA_21), metadata.getJdks());
    }
}
