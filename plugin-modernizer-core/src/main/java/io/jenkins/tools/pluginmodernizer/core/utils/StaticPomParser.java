package io.jenkins.tools.pluginmodernizer.core.utils;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import io.jenkins.tools.pluginmodernizer.core.model.ModernizerException;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPath;
import javax.xml.xpath.XPathFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Document;

/**
 * Utility class for parsing a pom.xml
 */
public class StaticPomParser {

    private static final Logger LOG = LoggerFactory.getLogger(StaticPomParser.class);
    private final Document document;

    /**
     * Constructor for StaticPomParser.
     *
     * @param pomFilePath the path to the POM file
     */
    @SuppressFBWarnings("PATH_TRAVERSAL_IN")
    public StaticPomParser(String pomFilePath) {
        try {
            // Validate the file path
            Path path = Paths.get(pomFilePath).normalize().toAbsolutePath();
            if (!Files.exists(path) || !Files.isRegularFile(path)) {
                throw new ModernizerException("Invalid file path: " + path);
            }

            File pomFile = path.toFile();
            DocumentBuilderFactory dbFactory = DocumentBuilderFactory.newInstance();
            dbFactory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            dbFactory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            dbFactory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            dbFactory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
            dbFactory.setXIncludeAware(false);
            dbFactory.setExpandEntityReferences(false);
            // Ignore whitespace
            dbFactory.setIgnoringElementContentWhitespace(true);
            DocumentBuilder dBuilder = dbFactory.newDocumentBuilder();
            document = dBuilder.parse(pomFile);
            document.getDocumentElement().normalize();
        } catch (Exception e) {
            throw new ModernizerException("Error parsing POM file: " + e.getMessage(), e);
        }
    }

    /**
     * Evaluate an XPath expression against the POM document.
     *
     * @param expression the XPath expression to evaluate
     * @param elementName the element name for error logging
     * @return the evaluated value, or null if missing, blank, or an error occurs
     */
    private String evaluateXPath(String expression, String elementName) {
        XPath xPath = XPathFactory.newInstance().newXPath();
        try {
            String value = xPath.compile(expression).evaluate(document);
            return value == null || value.isBlank() ? null : value;
        } catch (Exception e) {
            LOG.warn("Error getting {}: {}", elementName, e.getMessage());
            return null;
        }
    }

    /**
     * Return the packaging type of the POM file.
     * @return the packaging type or null if not found
     */
    public String getPackaging() {
        return evaluateXPath("/project/packaging", "packaging");
    }

    /**
     * Return the Jenkins version of the POM file.
     * @return the Jenkins version or null if not found
     */
    public String getJenkinsVersion() {
        return evaluateXPath("/project/properties/jenkins.version", "jenkins.version");
    }

    /**
     * Return the Jenkins baseline of the POM file.
     * @return the Jenkins baseline or null if not found
     */
    public String getBaseline() {
        return evaluateXPath("/project/properties/jenkins.baseline", "baseline");
    }

    /**
     * Return gitHubRepo property of the POM file or null if not found.
     * @return the gitHubRepo property or null if not found
     */
    public String getGithubRepoProperty() {
        return evaluateXPath("/project/properties/gitHubRepo", "github.repo");
    }

    /**
     * Return scm connection property of the POM file or null if not found.
     * @return the scm connection property or null if not found
     */
    public String getScmConnectionProperty() {
        return evaluateXPath("/project/scm/connection", "scm connection");
    }

    /**
     * Return the groupId of the POM file.
     * @return the groupId or null if not found
     */
    public String getArtifactId() {
        return evaluateXPath("/project/artifactId", "artifactId");
    }

    /**
     * Return if the POM inherits from org.jenkins-ci.plugins:plugin 1.x or 2.x.
     * These parents default java.level to 7 or lower, which recent JDKs cannot compile.
     * @return true if the parent is a 1.x or 2.x plugin parent
     */
    public boolean hasPluginParentBelow3() {
        XPath xPath = XPathFactory.newInstance().newXPath();
        try {
            String groupId = xPath.compile("/project/parent/groupId").evaluate(document);
            String artifactId = xPath.compile("/project/parent/artifactId").evaluate(document);
            String version = xPath.compile("/project/parent/version").evaluate(document);
            return "org.jenkins-ci.plugins".equals(groupId)
                    && "plugin".equals(artifactId)
                    && (version.startsWith("1.") || version.startsWith("2."));
        } catch (Exception e) {
            LOG.warn("Error getting parent: {}", e.getMessage());
            return false;
        }
    }

    /**
     * Return the plugin Java major version from module pom properties when present.
     * Compiler release/source/target are checked before java.version because a stale
     * java.version can remain after a parent upgrade while compiler settings reflect the build.
     * @return the Java major version or null if not found or not parseable
     */
    public Integer getPluginJavaMajor() {
        String[] properties = {
            "/project/properties/maven.compiler.release",
            "/project/properties/maven.compiler.source",
            "/project/properties/maven.compiler.target",
            "/project/properties/java.version",
            "/project/properties/java.level"
        };
        for (String property : properties) {
            String value = evaluateXPath(property, "java property");
            if (value == null) {
                continue;
            }
            Integer major = parseJavaMajor(value.trim());
            if (major != null) {
                return major;
            }
        }
        return null;
    }

    private static Integer parseJavaMajor(String value) {
        if (value.startsWith("1.")) {
            try {
                return Integer.parseInt(value.substring(2));
            } catch (NumberFormatException e) {
                return null;
            }
        }
        try {
            String digits = value.split("[^0-9]", 2)[0];
            if (digits.isEmpty()) {
                return null;
            }
            return Integer.parseInt(digits);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
