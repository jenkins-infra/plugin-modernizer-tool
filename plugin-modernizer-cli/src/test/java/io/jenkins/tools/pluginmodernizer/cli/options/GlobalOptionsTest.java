package io.jenkins.tools.pluginmodernizer.cli.options;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.jenkins.tools.pluginmodernizer.core.config.Config;
import io.jenkins.tools.pluginmodernizer.core.config.Settings;
import java.lang.reflect.Field;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import org.junit.platform.commons.util.ReflectionUtils;
import picocli.CommandLine;

// Mutates the GlobalOptions singleton that the commands parsed by concurrent tests share
@Isolated
public class GlobalOptionsTest {

    @BeforeEach
    void resetSingleton() {
        GlobalOptions.reset();
    }

    @Test
    public void testGlobalOptionsWithoutDefault() {
        Config.Builder builder = Config.builder();
        GlobalOptions globalOptions = GlobalOptions.getInstance();
        globalOptions.config(builder);

        // Check defaults
        Config config = builder.build();
        assertFalse(config.isDebug(), "Debug should be false by default");
        assertEquals(Settings.DEFAULT_CACHE_PATH, config.getCachePath(), "Cache path should be the default");
        assertEquals(Settings.DEFAULT_MAVEN_HOME, config.getMavenHome(), "Maven home should be the default");
        assertEquals(
                Settings.DEFAULT_MAVEN_LOCAL_REPO,
                config.getMavenLocalRepo(),
                "Maven local repo should be the default");
        assertEquals(
                Settings.DEFAULT_MAVEN_TIMEOUT_MINUTES,
                config.getMavenTimeoutMinutes(),
                "Maven timeout should be the default");
    }

    @Test
    public void testMavenTimeout() {
        GlobalOptions globalOptions = GlobalOptions.getInstance();
        globalOptions.setMavenTimeoutMinutes(15);
        Config.Builder builder = Config.builder();
        globalOptions.config(builder);
        assertEquals(15, builder.build().getMavenTimeoutMinutes(), "Maven timeout should be custom");

        assertThrows(CommandLine.ParameterException.class, () -> globalOptions.setMavenTimeoutMinutes(-1));
    }

    @Test
    public void testGlobalOptionsWithCustom() throws Exception {
        Config.Builder builder = Config.builder();
        GlobalOptions globalOptions = GlobalOptions.getInstance();

        // Set debug
        Field debugField = ReflectionUtils.findFields(
                        GlobalOptions.class,
                        f -> f.getName().equals("debug"),
                        ReflectionUtils.HierarchyTraversalMode.TOP_DOWN)
                .get(0);
        debugField.setAccessible(true);
        debugField.set(globalOptions, true);

        // Set cache path
        Field cachePathField = ReflectionUtils.findFields(
                        GlobalOptions.class,
                        f -> f.getName().equals("cachePath"),
                        ReflectionUtils.HierarchyTraversalMode.TOP_DOWN)
                .get(0);
        cachePathField.setAccessible(true);
        cachePathField.set(globalOptions, Settings.DEFAULT_CACHE_PATH.resolve("custom-cache"));

        globalOptions.config(builder);

        // Check custom values
        Config config = builder.build();
        assertEquals(true, config.isDebug(), "Debug should be true");
        assertEquals(
                Settings.DEFAULT_CACHE_PATH.resolve("custom-cache").resolve("jenkins-plugin-modernizer-cli"),
                config.getCachePath(),
                "Cache path should be custom");
    }
}
