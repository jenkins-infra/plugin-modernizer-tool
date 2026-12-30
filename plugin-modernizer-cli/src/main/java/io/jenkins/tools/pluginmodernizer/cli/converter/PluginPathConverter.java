package io.jenkins.tools.pluginmodernizer.cli.converter;

import io.jenkins.tools.pluginmodernizer.core.model.Plugin;
import io.jenkins.tools.pluginmodernizer.core.utils.StaticPomParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import picocli.CommandLine;

/**
 * Custom converter to get a list of plugin from a local folder
 */
public class PluginPathConverter implements CommandLine.ITypeConverter<Plugin> {

    private static final Logger LOG = LoggerFactory.getLogger(PluginPathConverter.class);

    @Override
    public Plugin convert(String value) throws Exception {
        Path path = Path.of(value);
        if (!Files.isDirectory(path)) {
            throw new IllegalArgumentException("Path is not a directory: " + path);
        }

        Path pom = path.resolve("pom.xml");
        if (!Files.exists(pom)) {
            throw new IllegalArgumentException("Path does not contain a pom.xml: " + path);
        }

        StaticPomParser rootPomParser = new StaticPomParser(pom.toString());
        String packaging = rootPomParser.getPackaging();

        // Check if this is a single-module Jenkins plugin
        if ("hpi".equals(packaging)) {
            String artifactId = rootPomParser.getArtifactId();
            if (artifactId == null || artifactId.isBlank()) {
                throw new IllegalArgumentException("Path does not contain a valid Jenkins plugin: " + path);
            }
            LOG.info("Found single-module plugin '{}' at root level", artifactId);
            return Plugin.build(artifactId, path);
        }

        // Check if this is a multi-module project (packaging = pom)
        if ("pom".equals(packaging) || packaging == null || packaging.isEmpty()) {
            LOG.info("Detected multi-module project, searching for Jenkins plugin module...");
            Path pluginPath = findJenkinsPluginModule(path);
            if (pluginPath != null) {
                StaticPomParser pluginPomParser =
                        new StaticPomParser(pluginPath.resolve("pom.xml").toString());
                String artifactId = pluginPomParser.getArtifactId();
                if (artifactId == null || artifactId.isBlank()) {
                    throw new IllegalArgumentException(
                            "Plugin module does not contain valid artifactId: " + pluginPath);
                }
                LOG.info("Found Jenkins plugin module '{}' at: {}", artifactId, pluginPath);
                return Plugin.build(artifactId, pluginPath);
            }
            throw new IllegalArgumentException(
                    "Multi-module project detected but no module with packaging 'hpi' found" + path);
        }

        throw new IllegalArgumentException(
                "Path does not contain a Jenkins plugin (packaging must be 'hpi' or a multi-module project with an hpi module): "
                        + path);
    }

    /**
     * Find the Jenkins plugin module in a multi-module project.
     * Searches the modules declared by the root POM and nested aggregators.
     *
     * @param rootPath The root path of the multi-module project
     * @return The path to the plugin module, or null if not found
     * @throws IOException if an I/O error occurs
     */
    private Path findJenkinsPluginModule(Path rootPath) throws IOException {
        var pending = new ArrayDeque<Path>();
        Set<Path> visited = new HashSet<>();
        pending.add(rootPath);
        while (!pending.isEmpty()) {
            Path dir = pending.remove().normalize();
            if (!visited.add(dir.toAbsolutePath().normalize())) {
                continue;
            }
            Path pom = dir.resolve("pom.xml");
            if (!Files.isRegularFile(pom)) {
                continue;
            }
            try {
                StaticPomParser parser = new StaticPomParser(pom.toString());
                if (!dir.equals(rootPath.normalize()) && "hpi".equals(parser.getPackaging())) {
                    return dir;
                }
                for (String module : parser.getModules()) {
                    pending.add(dir.resolve(module));
                }
            } catch (Exception e) {
                LOG.debug("Failed to parse pom.xml in {}: {}", dir, e.getMessage());
            }
        }
        return null;
    }
}
