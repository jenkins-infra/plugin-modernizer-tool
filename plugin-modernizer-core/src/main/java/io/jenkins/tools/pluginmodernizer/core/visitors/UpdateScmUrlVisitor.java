package io.jenkins.tools.pluginmodernizer.core.visitors;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.openrewrite.ExecutionContext;
import org.openrewrite.maven.MavenIsoVisitor;
import org.openrewrite.xml.tree.Content;
import org.openrewrite.xml.tree.Xml;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class UpdateScmUrlVisitor extends MavenIsoVisitor<ExecutionContext> {

    private static final Logger Log = LoggerFactory.getLogger(UpdateScmUrlVisitor.class);

    /**
     * A GitHub repository over the git or SSH protocol, including the short form {@code git@github.com:owner/repo.git}.
     * The user and the port must be left out of the HTTPS URL.
     */
    private static final Pattern GITHUB_CONNECTION = Pattern.compile(
            "scm:git:(?:(?:git|ssh)://(?:git@)?github\\.com(?::\\d+/|[:/]+)|git@github\\.com[:/]+)(.+)",
            Pattern.CASE_INSENSITIVE);

    @Override
    public Xml.Tag visitTag(Xml.Tag tag, ExecutionContext ctx) {
        tag = super.visitTag(tag, ctx);

        if (!"scm".equals(tag.getName())) {
            return tag;
        }

        boolean changed = false;
        List<Content> contents = tag.getContent() != null ? new ArrayList<>(tag.getContent()) : new ArrayList<>();

        for (int i = 0; i < contents.size(); i++) {
            if (!(contents.get(i) instanceof Xml.Tag)) {
                continue;
            }

            Xml.Tag childTag = (Xml.Tag) contents.get(i);
            String updatedValue = null;

            if (childTag.getValue().isPresent()) {
                String value = childTag.getValue().get();
                if ("connection".equals(childTag.getName())) {
                    updatedValue = toHttps(value);
                }
            }

            if (updatedValue != null) {
                contents.set(i, childTag.withValue(updatedValue));
                changed = true;
            }
        }

        return changed ? tag.withContent(contents) : tag;
    }

    /**
     * @param connection the SCM connection
     * @return the connection over HTTPS, or null if it doesn't need to change
     */
    private static String toHttps(String connection) {
        Matcher github = GITHUB_CONNECTION.matcher(connection.trim());
        if (github.matches()) {
            Log.info("Updating SCM connection to GitHub to 'scm:git:https:'");
            return "scm:git:https://github.com/" + github.group(1);
        }
        if (connection.startsWith("scm:git:git://")) {
            Log.info("Updating SCM connection from 'scm:git:git:' to 'scm:git:https:'");
            return connection.replace("scm:git:git://", "scm:git:https://");
        }
        if (connection.startsWith("scm:git:ssh://")) {
            Log.info("Updating SCM connection from 'scm:git:ssh:' to 'scm:git:https:'");
            return connection.replace("scm:git:ssh://", "scm:git:https://");
        }
        return null;
    }
}
