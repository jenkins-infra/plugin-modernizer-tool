package io.jenkins.tools.pluginmodernizer.core.model;

import io.jenkins.tools.pluginmodernizer.core.config.Settings;
import io.jenkins.tools.pluginmodernizer.core.extractor.ArchetypeCommonFile;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.xml.xpath.XPath;
import javax.xml.xpath.XPathConstants;
import org.apache.maven.artifact.versioning.ComparableVersion;
import org.w3c.dom.Document;
import org.w3c.dom.NodeList;

/**
 * Enum to represent the precondition errors preventing any modernization process
 * Generally, these are the errors that need to be fixed before applying any modernization (very old plugin)
 * We can provide in future version a way to fix these errors automatically (without OpenRewrite) by adding a fix function
 * on this enum
 */
public enum PreconditionError {

    /**
     * No pom file found
     */
    NO_POM(
            (plugin, document, xpath) -> document == null,
            plugin -> false, // No remediation function available if pom is missing
            "No pom file found"),

    /**
     * If the plugin is using an older java level bellow 8
     */
    OLDER_JAVA_LEVEL(
            (plugin, document, xpath) -> {
                if (document == null) {
                    return false;
                }
                try {
                    String javaLevel = (String) xpath.evaluate(
                            "//*[local-name()='project']/*[local-name()='properties']/*[local-name()='java.level']",
                            document,
                            XPathConstants.STRING);
                    if (javaLevel == null) {
                        return false;
                    }
                    // Change to 8
                    if (javaLevel.equals("5") || javaLevel.equals("6") || javaLevel.equals("7")) {
                        return true;
                    }
                    return false;
                } catch (Exception e) {
                    return false;
                }
            },
            plugin -> {
                try {
                    String content =
                            Files.readString(plugin.getLocalRepository().resolve("pom.xml"));
                    String newContent =
                            content.replaceAll("<java.level>(.*)</java.level>", "<java.level>8</java.level>");
                    if (!content.equals(newContent)) {
                        Files.writeString(plugin.getLocalRepository().resolve("pom.xml"), newContent);
                        return true;
                    }
                    return false;
                } catch (IOException e) {
                    plugin.addError("Error fixing java level: " + e.getMessage());
                    return false;
                }
            },
            "Found java level below 8 in pom file preventing modernization"),

    /**
     * Parent with 1.x doesn't work because of unfixed versionRange
     */
    PARENT_POM_1X(
            (plugin, document, xpath) -> {
                if (document == null) {
                    return false;
                }
                try {
                    Double parentVersion = (Double) xpath.evaluate(
                            "count(//*[local-name()='project']/*[local-name()='parent']/*[local-name()='version' and starts-with(., '1.')])",
                            document,
                            XPathConstants.NUMBER);
                    return parentVersion != null && !parentVersion.equals(0.0);
                } catch (Exception e) {
                    return false;
                }
            },
            plugin -> {
                try {
                    String content =
                            Files.readString(plugin.getLocalRepository().resolve("pom.xml"));

                    // Define regex to match the version in the <parent> tag
                    String regex = "(<parent>.*?<version>)(.*?)(</version>.*?</parent>)";
                    Pattern pattern = Pattern.compile(regex, Pattern.DOTALL);
                    Matcher matcher = pattern.matcher(content);

                    String newContent = matcher.replaceAll("$1" + Settings.REMEDIATION_PLUGIN_PARENT_VERSION + "$3");

                    // Parent 1.x plugins often omit relativePath, which blocks remote parent resolution.
                    if (!newContent.matches("(?s).*<parent>.*<relativePath[\\s/>].*</parent>.*")) {
                        newContent = newContent.replaceFirst(
                                "(?s)(<parent>\\s*<groupId>[^<]*</groupId>\\s*<artifactId>[^<]*</artifactId>\\s*<version>[^<]*</version>)",
                                "$1\n    <relativePath />");
                    }

                    // Parent 1.x builds against the core of the same version, so these poms often have no
                    // jenkins.version property. Recipes such as AddPluginsBom need it, so declare it explicitly.
                    Matcher parentVersion = Pattern.compile("(?s)<parent>.*?<version>(.*?)</version>.*?</parent>")
                            .matcher(content);
                    if (parentVersion.find()) {
                        newContent = addJenkinsVersionProperty(
                                newContent, jenkinsVersionForParent1x(parentVersion.group(1)));
                    }

                    if (!content.equals(newContent)) {
                        Files.writeString(plugin.getLocalRepository().resolve("pom.xml"), newContent);
                        return true;
                    }
                    return false;
                } catch (IOException e) {
                    plugin.addError("Error fixing parent version: " + e.getMessage());
                    return false;
                }
            },
            "Found parent version starting with 1. in pom file preventing modernization"),

    /**
     * If the plugin has HTTP repositories preventing modernization
     */
    MAVEN_REPOSITORIES_HTTP(
            (plugin, document, xpath) -> {
                if (document == null) {
                    return false;
                }
                try {
                    NodeList repositoryUrls = (NodeList) xpath.evaluate(
                            "//*[local-name()='project']/*[local-name()='repositories' or local-name()='pluginRepositories']"
                                    + "/*[local-name()='repository' or local-name()='pluginRepository']"
                                    + "/*[local-name()='url']",
                            document,
                            XPathConstants.NODESET);

                    int nonHttpsCount = 0;
                    for (int i = 0; i < repositoryUrls.getLength(); i++) {
                        String url = repositoryUrls.item(i).getTextContent().trim();
                        if (!url.startsWith("https") && !url.startsWith("${") && !url.startsWith("file://")) {
                            nonHttpsCount++;
                        }
                    }
                    return nonHttpsCount > 0;
                } catch (Exception e) {
                    return false;
                }
            },
            plugin -> {
                try {
                    String content =
                            Files.readString(plugin.getLocalRepository().resolve("pom.xml"));
                    String newContent = content.replaceAll("<url>http://(.*)</url>", "<url>https://$1</url>");
                    if (!content.equals(newContent)) {
                        Files.writeString(plugin.getLocalRepository().resolve("pom.xml"), newContent);
                        return true;
                    }
                    return false;
                } catch (Exception e) {
                    plugin.addError("Error fixing HTTP repositories: " + e.getMessage());
                    return false;
                }
            },
            "Found non-https repository URL in pom file preventing maven older than 3.8.1"),

    /**
     * Without its own .mvn directory, Maven searches parent directories for one and applies an unrelated
     * jvm.config or maven.config (for example ~/.mvn) to the plugin build
     */
    MISSING_MAVEN_CONFIG(
            (plugin, document, xpath) -> document != null
                    && !Files.isRegularFile(
                            plugin.getLocalRepository().resolve(ArchetypeCommonFile.MAVEN_CONFIG.getPath())),
            plugin -> {
                try {
                    Path mavenConfig = plugin.getLocalRepository().resolve(ArchetypeCommonFile.MAVEN_CONFIG.getPath());
                    Files.createDirectories(mavenConfig.getParent());
                    Files.createFile(mavenConfig);
                    return true;
                } catch (IOException e) {
                    plugin.addError("Error creating .mvn/maven.config: " + e.getMessage());
                    return false;
                }
            },
            "No .mvn/maven.config found. Maven could use a .mvn directory from a parent directory");

    /**
     * Jenkins version to declare for a pom moving from plugin parent 1.x to the remediation parent.
     * A 1.x parent version is the core version the plugin builds against. Parent 2.37 defaults to core 1.625.3,
     * which the remediated build already used for older 1.x parents, so declaring it changes nothing for them.
     * Newer 1.x parents (for example 1.651.3) keep their own version instead of being silently lowered.
     *
     * @param parentVersion the plugin parent 1.x version
     * @return the jenkins.version to declare
     */
    static String jenkinsVersionForParent1x(String parentVersion) {
        String version = parentVersion.trim();
        return new ComparableVersion(version).compareTo(new ComparableVersion(Settings.REMEDIATION_JENKINS_VERSION)) > 0
                ? version
                : Settings.REMEDIATION_JENKINS_VERSION;
    }

    /**
     * Add a jenkins.version property to the project properties of a pom, unless /project/properties already
     * declares one. Only direct children of the project element count, so comments, profiles and plugin
     * configurations are ignored. An empty project properties element is expanded, and a project properties
     * section is created after the parent when there is none. The inserted lines follow the line endings and
     * indentation of the pom.
     * This runs in the CLI, which does not ship OpenRewrite, so the pom is scanned as text.
     *
     * @param content the pom content
     * @param jenkinsVersion the Jenkins version to declare
     * @return the updated pom content
     */
    static String addJenkinsVersionProperty(String content, String jenkinsVersion) {
        PomLayout layout = PomLayout.scan(content);
        if (layout.hasJenkinsVersion()) {
            return content;
        }
        String property = "<jenkins.version>" + jenkinsVersion + "</jenkins.version>";
        String newline = content.contains("\r\n") ? "\r\n" : "\n";
        String unit = layout.firstProjectChild() >= 0 ? indentOf(content, layout.firstProjectChild()) : "  ";
        if (unit.isEmpty()) {
            unit = "  ";
        }
        if (layout.propertiesStart() >= 0) {
            String indent = indentOf(content, layout.propertiesStart());
            if (layout.propertiesSelfClosing()) {
                return content.substring(0, layout.propertiesStart())
                        + "<properties>" + newline + indent + unit + property + newline + indent + "</properties>"
                        + content.substring(layout.propertiesTagEnd());
            }
            String childIndent = layout.firstPropertiesChild() >= 0
                    ? indentOf(content, layout.firstPropertiesChild())
                    : indent + unit;
            int insertAt = layout.propertiesTagEnd();
            return content.substring(0, insertAt) + newline + childIndent + property + content.substring(insertAt);
        }
        if (layout.parentEnd() < 0) {
            return content;
        }
        int insertAt = layout.parentEnd();
        return content.substring(0, insertAt)
                + newline + newline + unit + "<properties>"
                + newline + unit + unit + property
                + newline + unit + "</properties>"
                + content.substring(insertAt);
    }

    /**
     * Spaces and tabs between the start of the line and the given index, or an empty string if the line
     * has other text before it.
     */
    private static String indentOf(String content, int index) {
        int lineStart = index;
        while (lineStart > 0 && (content.charAt(lineStart - 1) == ' ' || content.charAt(lineStart - 1) == '\t')) {
            lineStart--;
        }
        if (lineStart > 0 && content.charAt(lineStart - 1) != '\n') {
            return "";
        }
        return content.substring(lineStart, index);
    }

    /**
     * Positions of the project level elements of a pom needed to add jenkins.version.
     *
     * @param parentEnd index just after the project parent end tag, or -1
     * @param firstProjectChild index of the first element directly under the project, or -1
     * @param propertiesStart index of the project properties start tag, or -1
     * @param propertiesTagEnd index just after the project properties start tag, or -1
     * @param propertiesSelfClosing whether the project properties element is empty, like {@code <properties/>}
     * @param firstPropertiesChild index of the first element under the project properties, or -1
     * @param hasJenkinsVersion whether /project/properties/jenkins.version exists
     */
    record PomLayout(
            int parentEnd,
            int firstProjectChild,
            int propertiesStart,
            int propertiesTagEnd,
            boolean propertiesSelfClosing,
            int firstPropertiesChild,
            boolean hasJenkinsVersion) {

        /**
         * Scan the tags of a pom, skipping comments, CDATA, processing instructions and declarations,
         * and record the project level elements by their depth. A '>' inside a quoted attribute value
         * does not end a tag.
         *
         * @param content the pom content
         * @return the layout
         */
        static PomLayout scan(String content) {
            Deque<String> path = new ArrayDeque<>();
            int parentEnd = -1;
            int firstProjectChild = -1;
            int propertiesStart = -1;
            int propertiesTagEnd = -1;
            boolean propertiesSelfClosing = false;
            int firstPropertiesChild = -1;
            boolean hasJenkinsVersion = false;
            int i = content.indexOf('<');
            while (i >= 0) {
                int next;
                if (content.startsWith("<!--", i)) {
                    next = endOf(content, "-->", i);
                } else if (content.startsWith("<![CDATA[", i)) {
                    next = endOf(content, "]]>", i);
                } else if (content.startsWith("<?", i) || content.startsWith("<!", i)) {
                    next = endOf(content, ">", i);
                } else {
                    int close = tagEnd(content, i);
                    if (close < 0) {
                        break;
                    }
                    next = close + 1;
                    String tag = content.substring(i + 1, close).trim();
                    if (tag.startsWith("/")) {
                        if (path.size() == 2
                                && tag.substring(1).trim().equals("parent")
                                && "project".equals(path.peekLast())) {
                            parentEnd = next;
                        }
                        path.pollFirst();
                    } else {
                        boolean selfClosing = tag.endsWith("/");
                        String name = tag.split("[\\s/]", 2)[0];
                        boolean inProject = "project".equals(path.peekLast());
                        if (inProject && path.size() == 1) {
                            if (firstProjectChild < 0) {
                                firstProjectChild = i;
                            }
                            if (name.equals("properties") && propertiesStart < 0) {
                                propertiesStart = i;
                                propertiesTagEnd = next;
                                propertiesSelfClosing = selfClosing;
                            }
                        }
                        if (inProject && path.size() == 2 && "properties".equals(path.peekFirst())) {
                            if (firstPropertiesChild < 0) {
                                firstPropertiesChild = i;
                            }
                            if (name.equals("jenkins.version")) {
                                hasJenkinsVersion = true;
                            }
                        }
                        if (!selfClosing) {
                            path.push(name);
                        }
                    }
                }
                if (next < 0) {
                    break;
                }
                i = content.indexOf('<', next);
            }
            return new PomLayout(
                    parentEnd,
                    firstProjectChild,
                    propertiesStart,
                    propertiesTagEnd,
                    propertiesSelfClosing,
                    firstPropertiesChild,
                    hasJenkinsVersion);
        }

        /**
         * Index of the '>' that ends the tag starting at the given index, skipping quoted attribute values.
         */
        private static int tagEnd(String content, int from) {
            char quote = 0;
            for (int j = from; j < content.length(); j++) {
                char c = content.charAt(j);
                if (quote != 0) {
                    if (c == quote) {
                        quote = 0;
                    }
                } else if (c == '"' || c == '\'') {
                    quote = c;
                } else if (c == '>') {
                    return j;
                }
            }
            return -1;
        }

        private static int endOf(String content, String terminator, int from) {
            int end = content.indexOf(terminator, from);
            return end < 0 ? -1 : end + terminator.length();
        }
    }

    /**
     * Check if a precondition error applies to a plugin
     */
    @FunctionalInterface
    private interface Applicability {
        boolean test(Plugin plugin, Document document, XPath xpath);
    }

    /**
     * Predicate to check if the flag is applicable for the given plugin, Document and XPath
     */
    private final Applicability isApplicable;

    /**
     * Remediation function to fix the error transforming plugin before OpenRewrite
     * This function should return true if the remediation was successful, false otherwise
     */
    private final Function<Plugin, Boolean> remediation;

    /**
     * Error message
     */
    private final String error;

    /**
     * Constructor
     *
     * @param isApplicable Predicate to check if the flag is applicable for the given plugin and XML document
     */
    PreconditionError(Applicability isApplicable, Function<Plugin, Boolean> remediation, String error) {
        this.isApplicable = isApplicable;
        this.remediation = remediation;
        this.error = error;
    }

    /**
     * Check if the flag is applicable for the given plugin, Document and XPath
     *
     * @param plugin   the plugin
     * @param document the XML document
     * @param xpath    the XPath object
     * @return true if the flag is applicable, false otherwise
     */
    public boolean isApplicable(Plugin plugin, Document document, XPath xpath) {
        return isApplicable.test(plugin, document, xpath);
    }

    /**
     * Remediate the error for the given plugin
     *
     * @param plugin the plugin to remediate
     */
    public boolean remediate(Plugin plugin) {
        return remediation.apply(plugin);
    }

    /**
     * Get the error message
     *
     * @return the error message
     */
    public String getError() {
        return error;
    }
}
