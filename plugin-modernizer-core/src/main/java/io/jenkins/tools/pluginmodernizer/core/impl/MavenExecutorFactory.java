package io.jenkins.tools.pluginmodernizer.core.impl;

import java.nio.file.Path;
import org.apache.maven.executor.Executor;

/**
 * Creates the executor for a given Maven installation
 */
@FunctionalInterface
public interface MavenExecutorFactory {

    /**
     * Create an executor. The caller is responsible for closing it.
     * @param mavenHome The Maven installation directory
     * @return The executor
     */
    Executor create(Path mavenHome);
}
