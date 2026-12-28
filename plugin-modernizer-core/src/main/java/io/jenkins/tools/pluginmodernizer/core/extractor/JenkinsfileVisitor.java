package io.jenkins.tools.pluginmodernizer.core.extractor;

import io.jenkins.tools.pluginmodernizer.core.model.JDK;
import io.jenkins.tools.pluginmodernizer.core.model.Platform;
import io.jenkins.tools.pluginmodernizer.core.model.PlatformConfig;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;
import org.openrewrite.groovy.GroovyIsoVisitor;
import org.openrewrite.groovy.tree.G;
import org.openrewrite.java.tree.Expression;
import org.openrewrite.java.tree.J;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Visitor for a Jenkinsfile to accumulate @see PluginMetadata.
 */
public class JenkinsfileVisitor extends GroovyIsoVisitor<PluginMetadata> {

    /**
     * LOGGER.
     */
    public static final Logger LOG = LoggerFactory.getLogger(JenkinsfileVisitor.class);

    /**
     * Keep track of variables if there are defined on top level and not directly on the method invocation.
     */
    private final Map<String, Object> variableMap = new HashMap<>();

    @Override
    public J.VariableDeclarations visitVariableDeclarations(J.VariableDeclarations v, PluginMetadata pluginMetadata) {
        LOG.debug("Visiting variable declarations {}", v);
        J.VariableDeclarations variableDeclarations = super.visitVariableDeclarations(v, pluginMetadata);

        for (J.VariableDeclarations.NamedVariable variable : variableDeclarations.getVariables()) {
            variableMap.put(variable.getSimpleName(), variable.getInitializer());
        }

        return variableDeclarations;
    }

    @Override
    public J visitMapEntry(G.MapEntry mapEntry, PluginMetadata pluginMetadata) {
        super.visitMapEntry(mapEntry, pluginMetadata);
        J.MethodInvocation method = getCursor().firstEnclosing(J.MethodInvocation.class);
        if (method == null) {
            return mapEntry;
        }
        if (method.getSimpleName().equals("buildPlugin")) {
            if ("useContainerAgent".equals(mapEntry.getKey().toString())) {
                if (mapEntry.getValue() instanceof J.Literal literal) {
                    pluginMetadata.setUseContainerAgent(Boolean.valueOf(literal.getValueSource()));
                } else if (mapEntry.getValue() instanceof J.Identifier) {
                    Expression resolvedArg = resolveIdentifier(mapEntry.getValue());
                    if (resolvedArg instanceof J.Literal literal) {
                        pluginMetadata.setUseContainerAgent(Boolean.valueOf(literal.getValueSource()));
                    }
                }
            }
            if ("forkCount".equals(mapEntry.getKey().toString())) {
                if (mapEntry.getValue() instanceof J.Literal literal) {
                    Object forkCountValue = literal.getValue();
                    if (forkCountValue != null) {
                        pluginMetadata.setForkCount(forkCountValue.toString());
                    }
                } else if (mapEntry.getValue() instanceof J.Identifier) {
                    Expression resolvedArg = resolveIdentifier(mapEntry.getValue());
                    if (resolvedArg instanceof J.Literal literal) {
                        Object forkCountValue = literal.getValue();
                        if (forkCountValue != null) {
                            pluginMetadata.setForkCount(forkCountValue.toString());
                        }
                    }
                }
            }
        }
        return mapEntry;
    }

    @Override
    public J.MethodInvocation visitMethodInvocation(J.MethodInvocation method, PluginMetadata pluginMetadata) {
        LOG.debug("Visiting method invocation {}", method);
        method = super.visitMethodInvocation(method, pluginMetadata);
        if ("buildPlugin".equals(method.getSimpleName())) {
            List<Expression> args = method.getArguments();

            // Empty args means Java 8 in Windows and Linux
            if (args.size() == 1 && args.get(0) instanceof J.Empty) {
                pluginMetadata.addPlatform(new PlatformConfig(Platform.LINUX, JDK.getImplicit(), null, true));
                pluginMetadata.addPlatform(new PlatformConfig(Platform.WINDOWS, JDK.getImplicit(), null, true));
                return method;
            }

            List<PlatformConfig> platforms = new LinkedList<>();
            for (Expression expression : args) {
                platforms.addAll(extractPlatforms(expression, pluginMetadata));
            }
            // Filter platforms (Remove implicit if there is at least one explicit)
            if (platforms.stream().anyMatch(pc -> !pc.implicit())) {
                platforms.removeIf(PlatformConfig::implicit);
            }
            // If all platform are unknown ensure each platform on the list is present with LINUX and WINDOWS
            if (platforms.stream().allMatch(pc -> pc.name() == Platform.UNKNOWN)) {
                List<PlatformConfig> newPlatforms = new LinkedList<>();
                for (PlatformConfig pc : platforms) {
                    newPlatforms.add(new PlatformConfig(Platform.LINUX, pc.jdk(), null, false));
                    newPlatforms.add(new PlatformConfig(Platform.WINDOWS, pc.jdk(), null, false));
                }
                platforms = newPlatforms;
            }
            // If there is a platform without JDK ensure all JDK are using the same platform
            if (platforms.stream().anyMatch(pc -> pc.jdk() == null)) {
                List<PlatformConfig> newPlatforms = new LinkedList<>();
                for (PlatformConfig pc : platforms) {
                    if (!pc.name().equals(Platform.UNKNOWN)) {
                        if (platforms.stream().allMatch(p -> p.jdk() == null)) {
                            newPlatforms.add(new PlatformConfig(pc.name(), JDK.getImplicit(), null, false));
                            continue;
                        }
                        for (PlatformConfig pc2 : platforms) {
                            if (pc2.jdk() != null) {
                                newPlatforms.add(new PlatformConfig(pc.name(), pc2.jdk(), null, false));
                            }
                        }
                    }
                }
                platforms = newPlatforms;
            }

            LOG.info("Platform: {}", platforms);
            pluginMetadata.setPlatforms(platforms);
        }

        return method;
    }

    private List<PlatformConfig> extractPlatforms(Expression arg, PluginMetadata pluginMetadata) {
        if (arg instanceof G.MapEntry) {

            // Get 'configurations' stream
            Stream<G.MapEntry> configurations = Stream.of(arg)
                    .map(G.MapEntry.class::cast)
                    .filter(entry -> "configurations".equals(((J.Literal) entry.getKey()).getValue()));

            // List of platform config from 'configurations' parameter
            List<PlatformConfig> platformFromConfigs = configurations
                    .map(entry -> resolveIdentifier(entry.getValue()))
                    .filter(value -> value instanceof G.ListLiteral)
                    .flatMap(value -> ((G.ListLiteral) value).getElements().stream())
                    .filter(expression -> expression instanceof G.MapLiteral)
                    .map(expression -> (G.MapLiteral) expression)
                    .map(this::toPlatformEntry)
                    .toList();

            // Cannot be combinated
            if (!platformFromConfigs.isEmpty()) {
                return platformFromConfigs;
            }

            // List of JDK versions from 'jdkVersions' parameter
            // An element that cannot be resolved is kept as a null JDK, like an unsupported version
            List<JDK> jdkVersions = Stream.of(arg)
                    .map(G.MapEntry.class::cast)
                    .filter(entry -> "jdkVersions".equals(((J.Literal) entry.getKey()).getValue()))
                    .map(entry -> resolveIdentifier(entry.getValue()))
                    .filter(value -> value instanceof G.ListLiteral)
                    .map(value -> (G.ListLiteral) value)
                    .flatMap(value -> value.getElements().stream())
                    .map(this::resolveJdk)
                    .toList();

            // List of platforms from 'platforms' parameter
            List<String> platforms = Stream.of(arg)
                    .map(G.MapEntry.class::cast)
                    .filter(entry -> "platforms".equals(((J.Literal) entry.getKey()).getValue()))
                    .map(entry -> resolveIdentifier(entry.getValue()))
                    .filter(value -> value instanceof G.ListLiteral)
                    .map(value -> (G.ListLiteral) value)
                    .flatMap(value -> value.getElements().stream())
                    .map(this::resolvePlatform)
                    .toList();

            // Combine all JDK versions with all platforms
            List<PlatformConfig> platformFromJdkVersions = new LinkedList<>();
            for (JDK jdk : jdkVersions) {
                platformFromJdkVersions.add(new PlatformConfig(Platform.UNKNOWN, jdk, null, true));
            }
            for (String platform : platforms) {
                platformFromJdkVersions.add(new PlatformConfig(Platform.fromPlatform(platform), null, null, true));
            }

            return platformFromJdkVersions;

        } else if (arg instanceof J.Identifier) {
            Expression resolvedArg = resolveIdentifier(arg);

            Stream<G.MapEntry> configurations = Stream.of(resolvedArg)
                    .filter(resolved -> resolved instanceof G.MapLiteral)
                    .flatMap(resolved -> ((G.MapLiteral) resolved).getElements().stream())
                    .filter(entry -> "configurations".equals(((J.Literal) entry.getKey()).getValue()));

            List<PlatformConfig> platformFromConfigs = configurations
                    .map(entry -> resolveIdentifier(entry.getValue()))
                    .filter(value -> value instanceof G.ListLiteral)
                    .flatMap(value -> ((G.ListLiteral) value).getElements().stream())
                    .filter(expression -> expression instanceof G.MapLiteral)
                    .map(expression -> (G.MapLiteral) expression)
                    .map(this::toPlatformEntry)
                    .toList();

            // Get useContainerAgent
            Boolean useContainerAgent = Stream.of(resolvedArg)
                    .filter(resolved -> resolved instanceof G.MapLiteral)
                    .flatMap(resolved -> ((G.MapLiteral) resolved).getElements().stream())
                    .filter(entry -> "useContainerAgent".equals(((J.Literal) entry.getKey()).getValue()))
                    .map(entry -> resolveIdentifier(entry.getValue()))
                    .filter(value -> value instanceof J.Literal)
                    .map(value -> Boolean.valueOf(((J.Literal) value).getValue().toString()))
                    .findFirst()
                    .orElse(null);
            if (useContainerAgent != null) {
                pluginMetadata.setUseContainerAgent(useContainerAgent);
            }
            String forkCount = Stream.of(resolvedArg)
                    .filter(resolved -> resolved instanceof G.MapLiteral)
                    .flatMap(resolved -> ((G.MapLiteral) resolved).getElements().stream())
                    .filter(entry -> "forkCount".equals(((J.Literal) entry.getKey()).getValue()))
                    .map(entry -> resolveIdentifier(entry.getValue()))
                    .filter(value -> value instanceof J.Literal)
                    .map(value -> ((J.Literal) value).getValue())
                    .filter(Objects::nonNull)
                    .map(Object::toString)
                    .findFirst()
                    .orElse(null);
            if (forkCount != null) {
                pluginMetadata.setForkCount(forkCount);
            }

            // Cannot be combinated
            if (!platformFromConfigs.isEmpty()) {
                return platformFromConfigs;
            }

            // List of JDK versions from 'jdkVersions' parameter
            // An element that cannot be resolved is kept as a null JDK, like an unsupported version
            List<JDK> jdkVersions = Stream.of(resolvedArg)
                    .filter(resolved -> resolved instanceof G.MapLiteral)
                    .flatMap(resolved -> ((G.MapLiteral) resolved).getElements().stream())
                    .filter(entry -> "jdkVersions".equals(((J.Literal) entry.getKey()).getValue()))
                    .map(entry -> resolveIdentifier(entry.getValue()))
                    .filter(value -> value instanceof G.ListLiteral)
                    .map(value -> (G.ListLiteral) value)
                    .flatMap(value -> value.getElements().stream())
                    .map(this::resolveJdk)
                    .toList();

            // List of platforms from 'platforms' parameter
            List<String> platforms = Stream.of(resolvedArg)
                    .filter(resolved -> resolved instanceof G.MapLiteral)
                    .flatMap(resolved -> ((G.MapLiteral) resolved).getElements().stream())
                    .filter(entry -> "platforms".equals(((J.Literal) entry.getKey()).getValue()))
                    .map(entry -> resolveIdentifier(entry.getValue()))
                    .filter(value -> value instanceof G.ListLiteral)
                    .map(value -> (G.ListLiteral) value)
                    .flatMap(value -> value.getElements().stream())
                    .map(this::resolvePlatform)
                    .toList();

            // Combine all JDK versions with all platforms
            List<PlatformConfig> platformFromJdkVersions = new LinkedList<>();
            for (JDK jdk : jdkVersions) {
                platformFromJdkVersions.add(new PlatformConfig(Platform.UNKNOWN, jdk, null, true));
            }
            for (String platform : platforms) {
                platformFromJdkVersions.add(new PlatformConfig(Platform.fromPlatform(platform), null, null, true));
            }

            return platformFromJdkVersions;
        }
        return Collections.emptyList();
    }

    /**
     * Return if the map entry is a platform entry.
     * @param mapLiteral The map entry
     * @return The platform config
     */
    private PlatformConfig toPlatformEntry(G.MapLiteral mapLiteral) {
        Stream<G.MapEntry> entries = mapLiteral.getElements().stream();
        List<G.MapEntry> list = entries.toList();
        Integer jdk = null;
        String platform = null;
        for (G.MapEntry entry : list) {
            if (entry.getKey() instanceof J.Literal key) {
                if ("jdk".equals(key.getValue())) {
                    jdk = resolveJdkMajor(entry.getValue());
                }
                if ("platform".equals(key.getValue())) {
                    platform = resolvePlatform(entry.getValue());
                }
            }
        }

        return new PlatformConfig(Platform.fromPlatform(platform), jdk != null ? JDK.get(jdk) : null, null, false);
    }

    /**
     * Resolve the platform name of a 'platform' value.
     * @param expression The expression, which can be a literal or a variable
     * @return The platform name or null if it cannot be determined statically
     */
    private String resolvePlatform(Expression expression) {
        Expression resolved = resolveIdentifier(expression);
        if (resolved instanceof J.Literal literal && literal.getValue() != null) {
            return literal.getValue().toString();
        }
        LOG.debug("Cannot resolve platform from {}, leaving it unknown", expression);
        return null;
    }

    /**
     * Resolve the JDK of a 'jdkVersions' element.
     * @param expression The expression, which can be a literal or a variable
     * @return The JDK or null if the version is not supported or cannot be determined statically
     */
    private JDK resolveJdk(Expression expression) {
        Integer major = resolveJdkMajor(expression);
        return major != null ? JDK.get(major) : null;
    }

    /**
     * Resolve the JDK major version of a 'jdk' value or of a 'jdkVersions' element.
     * @param expression The expression, which can be a literal or a variable
     * @return The major version or null if it cannot be determined statically
     */
    private Integer resolveJdkMajor(Expression expression) {
        Expression resolved = resolveIdentifier(expression);
        if (resolved instanceof J.Literal literal && literal.getValue() != null) {
            String value = literal.getValue().toString().trim();
            if (value.matches("\\d{1,9}")) {
                return Integer.parseInt(value);
            }
        }
        LOG.debug("Cannot resolve JDK version from {}, leaving it unknown", expression);
        return null;
    }

    /**
     * Resolve an identifier to its value, following chained variable references.
     * Returns the expression itself if it is already a non-identifier or cannot be resolved further.
     * @param expression The expression
     * @return The resolved expression
     */
    private Expression resolveIdentifier(Expression expression) {
        if (!(expression instanceof J.Identifier)) {
            return expression;
        }
        Set<String> visited = new HashSet<>();
        Expression current = expression;
        while (current instanceof J.Identifier identifier) {
            String name = identifier.getSimpleName();
            if (!visited.add(name)) {
                LOG.debug("Circular variable reference detected while resolving '{}'", name);
                return current;
            }
            if (!variableMap.containsKey(name)) {
                return current;
            }
            Object value = variableMap.get(name);
            if (!(value instanceof Expression next)) {
                return current;
            }
            current = next;
        }
        return current;
    }
}
