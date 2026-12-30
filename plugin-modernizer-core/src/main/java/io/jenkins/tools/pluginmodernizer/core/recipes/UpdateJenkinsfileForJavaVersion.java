package io.jenkins.tools.pluginmodernizer.core.recipes;

import io.jenkins.tools.pluginmodernizer.core.model.JDK;
import io.jenkins.tools.pluginmodernizer.core.model.Platform;
import io.jenkins.tools.pluginmodernizer.core.model.PlatformConfig;
import io.jenkins.tools.pluginmodernizer.core.visitors.UpdateJenkinsFileVisitor;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.openrewrite.ExecutionContext;
import org.openrewrite.Option;
import org.openrewrite.Recipe;
import org.openrewrite.TreeVisitor;
import org.openrewrite.groovy.GroovyVisitor;
import org.openrewrite.groovy.tree.G;
import org.openrewrite.java.tree.Expression;
import org.openrewrite.java.tree.J;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class UpdateJenkinsfileForJavaVersion extends Recipe {

    private static final Logger LOG = LoggerFactory.getLogger(UpdateJenkinsfileForJavaVersion.class);

    /**
     * The default total JDK correspond to the maximum Java version supported at a given time.
     */
    public static final Integer DEFAULT_TOTAL_JDK = 3;

    /**
     * The java version.
     */
    @Option(displayName = "Version", description = "Java version.", example = "25")
    Integer javaVersion;

    /**
     * The maximum number of JDK to add. Default to 3
     */
    @Option(
            displayName = "Total JDK",
            description = "The maximum number of JDK to add on the Jenkinsfile",
            example = "2",
            required = false)
    Integer totalJdk;

    /**
     * The list of JDKs version to remove.
     */
    @Option(
            displayName = "JDKs to remove",
            description = "The list of JDKs version to remove from the Jenkinsfile",
            example = "[11, 17]",
            required = false)
    List<Integer> jdksToRemove;

    /**
     * No-arg constructor required for Jackson deserialization.
     */
    public UpdateJenkinsfileForJavaVersion() {}

    /**
     * Constructor.
     * @param javaVersion The java version.
     */
    public UpdateJenkinsfileForJavaVersion(Integer javaVersion) {
        this(javaVersion, DEFAULT_TOTAL_JDK);
    }

    /**
     * Constructor.
     * @param javaVersion The java version.
     */
    public UpdateJenkinsfileForJavaVersion(Integer javaVersion, Integer totalJdkVersions) {
        this.javaVersion = javaVersion;
        this.totalJdk = totalJdkVersions;
    }

    /**
     * Constructor.
     * @param jdksToRemove The list of JDKs version to remove.
     */
    public UpdateJenkinsfileForJavaVersion(Integer javaVersion, List<Integer> jdksToRemove) {
        this.javaVersion = javaVersion;
        this.jdksToRemove = jdksToRemove;
        this.totalJdk = DEFAULT_TOTAL_JDK;
    }

    @Override
    public String getDisplayName() {
        return "Update Jenkinsfile for specified Java Version";
    }

    @Override
    public String getDescription() {
        return "Adds Java version to the buildPlugin configurations in Jenkinsfile for runtime testing on ci.jenkins.io.";
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return new GroovyVisitor<>() {

            @Override
            public J visitMethodInvocation(J.MethodInvocation method, ExecutionContext ctx) {
                if (!method.getSimpleName().equals("buildPlugin")) {
                    return super.visitMethodInvocation(method, ctx);
                }

                JDK jdkVersion = JDK.get(javaVersion);
                if (jdkVersion == null) {
                    LOG.warn("Unsupported Java version: {}, probably not an LTS. No update will be made.", javaVersion);
                    return method;
                }

                // extract all existing arguments into a simple data model.
                JenkinsfileModel model = new JenkinsfileModel(method);

                if (model.containsUnsupportedJdk) {
                    LOG.warn("Unsupported existing JDK found. No update will be made to the Jenkinsfile.");
                    return method;
                }

                // The configurations are rewritten from the model, so anything the model cannot hold would be lost
                if (model.containsUnreadableConfiguration) {
                    LOG.warn("Configurations that cannot be read found. No update will be made to the Jenkinsfile.");
                    return method;
                }

                // see if java version is already present
                boolean hasJavaVersion = model.platformConfigs.stream()
                        .anyMatch(p -> "linux".equalsIgnoreCase(p.name().toString())
                                && p.jdk().getMajor() == javaVersion);

                // see if windows platform is already present
                boolean hasWindows = model.platformConfigs.stream()
                        .anyMatch(p -> "windows".equalsIgnoreCase(p.name().toString()));

                if (hasJavaVersion && (jdksToRemove == null || jdksToRemove.isEmpty())) {
                    LOG.info("Java {} configuration already exists. No update needed.", javaVersion);
                    return method;
                }

                // add the java version configuration to the model if not present
                if (!hasJavaVersion) {
                    LOG.info("Adding Java {} configuration to Jenkinsfile.", javaVersion);
                    model.platformConfigs.add(PlatformConfig.build(Platform.LINUX, jdkVersion));
                }

                // If we limit the number of JDK to save build resources
                if (totalJdk != null && totalJdk < DEFAULT_TOTAL_JDK) {

                    model.platformConfigs = model.platformConfigs.stream()
                            .sorted((a, b) ->
                                    Integer.compare(a.jdk().getMajor(), b.jdk().getMajor()))
                            .collect(Collectors.toList());
                    if (model.platformConfigs.size() > totalJdk) {
                        model.platformConfigs = model.platformConfigs.subList(
                                model.platformConfigs.size() - totalJdk, model.platformConfigs.size());
                    }

                    PlatformConfig lowest = model.platformConfigs.get(0);
                    if (lowest.jdk().getMajor() != javaVersion) {
                        model.platformConfigs.set(
                                0, PlatformConfig.build(Platform.WINDOWS, lowest.jdk(), lowest.jenkins()));
                    }
                }

                // Remove JDKs if specified on jdksToRemove
                if (jdksToRemove != null && !jdksToRemove.isEmpty()) {
                    Set<Integer> jdksToRemoveSet = new HashSet<>(jdksToRemove);
                    model.platformConfigs = model.platformConfigs.stream()
                            .filter(p -> !jdksToRemoveSet.contains(p.jdk().getMajor()))
                            .collect(Collectors.toList());

                    // If windows and more that one platform we need to ensure the lowest JDK is on windows platform
                    if (hasWindows && model.platformConfigs.size() > 1) {
                        PlatformConfig lowest = model.platformConfigs.stream()
                                .min(Comparator.comparingInt(a -> a.jdk().getMajor()))
                                .orElse(null);
                        boolean hasWindowsOnLowestJdk = model.platformConfigs.stream()
                                .anyMatch(p -> p.name() == Platform.WINDOWS && p.jdk() == lowest.jdk());
                        if (!hasWindowsOnLowestJdk) {
                            model.platformConfigs.remove(lowest);
                            model.platformConfigs.add(
                                    PlatformConfig.build(Platform.WINDOWS, lowest.jdk(), lowest.jenkins()));
                        }
                    }
                }

                // Reorder by higher JDK first
                model.platformConfigs = model.platformConfigs.stream()
                        .sorted((a, b) ->
                                Integer.compare(b.jdk().getMajor(), a.jdk().getMajor()))
                        .collect(Collectors.toList());

                // We pass it the complete, updated configuration, and it will overwrite the old method call.
                // in future at some point remove jdk 17 from the configurations
                doAfterVisit(
                        new UpdateJenkinsFileVisitor(model.useContainerAgent, model.forkCount, model.platformConfigs));

                return method;
            }
        };
    }

    /**
     * A simple data model to hold the state of the Jenkinsfile's buildPlugin method.
     */
    private static class JenkinsfileModel {
        List<PlatformConfig> platformConfigs = new ArrayList<>();
        boolean containsUnsupportedJdk = false;
        boolean containsUnreadableConfiguration = false;
        Boolean useContainerAgent = null;
        String forkCount = null;

        JenkinsfileModel(J.MethodInvocation method) {
            // Temporary lists to hold legacy format values
            List<String> platforms = new ArrayList<>();
            List<Integer> jdks = new ArrayList<>();
            boolean hasPlatforms = false;
            boolean hasJdkVersions = false;

            for (Expression arg : method.getArguments()) {
                if (arg instanceof G.MapEntry) {
                    G.MapEntry entry = (G.MapEntry) arg;
                    String key = "";
                    if (entry.getKey() instanceof J.Identifier) {
                        key = ((J.Identifier) entry.getKey()).getSimpleName();
                    } else if (entry.getKey() instanceof J.Literal) {
                        Object keyValue = ((J.Literal) entry.getKey()).getValue();
                        if (keyValue != null) {
                            key = keyValue.toString();
                        }
                    }
                    switch (key) {
                        case "configurations":
                            if (entry.getValue() instanceof G.ListLiteral) {
                                this.platformConfigs = extractPlatformConfigs((G.ListLiteral) entry.getValue());
                            } else {
                                // For example a variable defined earlier in the Jenkinsfile
                                this.containsUnreadableConfiguration = true;
                            }
                            break;
                        case "platforms": // Legacy format
                            hasPlatforms = true;
                            if (entry.getValue() instanceof G.ListLiteral) {
                                platforms = extractStringList((G.ListLiteral) entry.getValue());
                            } else {
                                this.containsUnreadableConfiguration = true;
                            }
                            break;
                        case "jdkVersions": // Legacy format
                            hasJdkVersions = true;
                            if (entry.getValue() instanceof G.ListLiteral) {
                                jdks = extractIntegerList((G.ListLiteral) entry.getValue());
                            } else {
                                this.containsUnreadableConfiguration = true;
                            }
                            break;
                        case "jenkinsVersions": // Legacy format, not kept by the configurations we write
                            this.containsUnreadableConfiguration = true;
                            break;
                        case "useContainerAgent":
                            if (entry.getValue() instanceof J.Literal) {
                                Object value = ((J.Literal) entry.getValue()).getValue();
                                if (value instanceof Boolean) {
                                    this.useContainerAgent = (Boolean) value;
                                }
                            }
                            break;
                        case "forkCount":
                            if (entry.getValue() instanceof J.Literal) {
                                Object value = ((J.Literal) entry.getValue()).getValue();
                                if (value != null) {
                                    this.forkCount = value.toString();
                                }
                            }
                            break;
                        default:
                            LOG.warn("Unknown argument in buildPlugin: {}", key);
                            break;
                    }
                }
            }
            // buildPlugin runs on linux and windows with JDK 8 when one of the legacy lists is left out
            if (hasPlatforms && !hasJdkVersions) {
                jdks = List.of(JDK.getImplicit().getMajor());
            } else if (hasJdkVersions && !hasPlatforms) {
                platforms = List.of("linux", "windows");
            }
            // If the modern 'configurations' block was not found, but legacy lists were,
            // build the configurations from the Cartesian product.
            if (this.platformConfigs.isEmpty() && !platforms.isEmpty() && !jdks.isEmpty()) {
                for (String platform : platforms) {
                    Platform legacyPlatform = Platform.fromPlatform(platform);
                    if (legacyPlatform == Platform.UNKNOWN) {
                        this.containsUnreadableConfiguration = true;
                        continue;
                    }
                    for (Integer jdk : jdks) {
                        JDK jdkVersion = JDK.get(jdk);
                        if (jdkVersion == null) {
                            this.containsUnsupportedJdk = true;
                        } else {
                            this.platformConfigs.add(PlatformConfig.build(legacyPlatform, jdkVersion));
                        }
                    }
                }
            }
        }

        /**
         * Extracts platform configurations
         * @param list The G.ListLiteral containing platform configurations.
         * @return A list of PlatformConfig objects.
         */
        private List<PlatformConfig> extractPlatformConfigs(G.ListLiteral list) {
            List<PlatformConfig> configs = new ArrayList<>();
            for (Expression configExpr : list.getElements()) {
                if (configExpr instanceof J.Empty) {
                    continue; // Empty list
                }
                if (!(configExpr instanceof G.MapLiteral configMap)) {
                    this.containsUnreadableConfiguration = true;
                    continue;
                }
                String platform = null;
                Integer jdk = null;
                String jenkins = null;
                for (G.MapEntry entry : configMap.getElements()) {
                    String key = "";
                    if (entry.getKey() instanceof J.Identifier) {
                        key = ((J.Identifier) entry.getKey()).getSimpleName();
                    } else if (entry.getKey() instanceof J.Literal) {
                        Object keyValue = ((J.Literal) entry.getKey()).getValue();
                        if (keyValue != null) {
                            key = keyValue.toString();
                        }
                    }
                    // Only literal values can be written back. A variable or an interpolated string cannot.
                    Object value = entry.getValue() instanceof J.Literal literal ? literal.getValue() : null;
                    switch (key) {
                        case "platform" -> platform = value instanceof String s ? s : null;
                        case "jdk" -> jdk = toJdkMajor(value);
                        case "jenkins" -> {
                            jenkins = value instanceof String s ? s : null;
                            if (jenkins == null) {
                                this.containsUnreadableConfiguration = true;
                            }
                        }
                        default -> this.containsUnreadableConfiguration = true;
                    }
                }
                if (platform == null || jdk == null || Platform.fromPlatform(platform) == Platform.UNKNOWN) {
                    this.containsUnreadableConfiguration = true;
                    continue;
                }
                JDK jdkVersion = JDK.get(jdk);
                if (jdkVersion == null) {
                    this.containsUnsupportedJdk = true;
                } else {
                    configs.add(PlatformConfig.build(Platform.fromPlatform(platform), jdkVersion, jenkins));
                }
            }
            return configs;
        }

        /**
         * Read a JDK major version written as a number (jdk: 21) or as a string (jdk: '21')
         * @param value The literal value
         * @return The major version or null if it cannot be read
         */
        private Integer toJdkMajor(Object value) {
            if (value instanceof Number number) {
                return number.intValue();
            }
            if (value instanceof String string) {
                try {
                    return Integer.parseInt(string.trim());
                } catch (NumberFormatException e) {
                    return null;
                }
            }
            return null;
        }

        /**
         * Extracts a list of strings from a G.ListLiteral.
         * @param list The G.ListLiteral to extract from.
         * @return A list of strings.
         */
        private List<String> extractStringList(G.ListLiteral list) {
            List<String> values = new ArrayList<>();
            for (Expression element : list.getElements()) {
                if (element instanceof J.Literal literal && literal.getValue() != null) {
                    values.add(literal.getValue().toString());
                } else if (!(element instanceof J.Empty)) {
                    this.containsUnreadableConfiguration = true;
                }
            }
            return values;
        }

        /**
         * Extracts a list of integers from a G.ListLiteral.
         * @param list The G.ListLiteral to extract from.
         * @return A list of integers.
         */
        private List<Integer> extractIntegerList(G.ListLiteral list) {
            List<Integer> values = new ArrayList<>();
            for (Expression element : list.getElements()) {
                Integer value = element instanceof J.Literal literal ? toJdkMajor(literal.getValue()) : null;
                if (value != null) {
                    values.add(value);
                } else if (!(element instanceof J.Empty)) {
                    this.containsUnreadableConfiguration = true;
                }
            }
            return values;
        }
    }
}
