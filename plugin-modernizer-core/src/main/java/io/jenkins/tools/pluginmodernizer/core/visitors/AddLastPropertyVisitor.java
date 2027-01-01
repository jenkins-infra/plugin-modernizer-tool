package io.jenkins.tools.pluginmodernizer.core.visitors;

import java.util.ArrayList;
import java.util.List;
import org.openrewrite.ExecutionContext;
import org.openrewrite.Tree;
import org.openrewrite.marker.Markers;
import org.openrewrite.maven.MavenIsoVisitor;
import org.openrewrite.xml.XPathMatcher;
import org.openrewrite.xml.tree.Content;
import org.openrewrite.xml.tree.Xml;

/**
 * A visitor that add a maven property at the end of the project properties section
 */
public class AddLastPropertyVisitor extends MavenIsoVisitor<ExecutionContext> {

    /**
     * Matches the project properties only, not the ones of a profile.
     */
    private static final XPathMatcher PROJECT_PROPERTIES = new XPathMatcher("/project/properties");

    /**
     * The property name to add.
     */
    private final String propertyName;

    /**
     * The property value to add.
     */
    private final String propertyValue;

    /**
     * Constructor of the visitor.
     * @param propertyName The property name to add.
     * @param propertyValue The property value to add.
     */
    public AddLastPropertyVisitor(String propertyName, String propertyValue) {
        this.propertyName = propertyName;
        this.propertyValue = propertyValue;
    }

    @Override
    public Xml.Tag visitTag(Xml.Tag tag, ExecutionContext executionContext) {
        tag = super.visitTag(tag, executionContext);
        if (PROJECT_PROPERTIES.matches(getCursor())) {

            // Ensure value if exists
            Xml.Tag existingPropertyTag = tag.getChild(propertyName).orElse(null);
            if (existingPropertyTag != null
                    && existingPropertyTag.getValue().isPresent()
                    && existingPropertyTag.getValue().get().equals(propertyValue)) {
                return tag;
            }

            // Ensure previous
            String prefix;
            if (tag.getChildren().isEmpty()) {
                prefix = tag.getPrefix().contains("\n") ? tag.getPrefix() + "    " : "\n    ";
            } else {
                prefix = tag.getChildren().getFirst().getPrefix();
            }

            final Xml.Tag newPropertyTag = Xml.Tag.build(
                            "<" + propertyName + ">" + propertyValue + "</" + propertyName + ">")
                    .withPrefix(prefix);

            List<Content> contents = new ArrayList<>();
            if (tag.getContent() != null) {
                contents.addAll(tag.getContent());
            }
            if (existingPropertyTag != null) {
                // Property exists with a wrong or empty value: replace it in place
                contents.replaceAll(
                        c -> c == existingPropertyTag ? newPropertyTag.withPrefix(existingPropertyTag.getPrefix()) : c);
            } else {
                // Add new property at the end
                contents.add(newPropertyTag);
            }

            String closingPrefix = tag.getPrefix().contains("\n") ? tag.getPrefix() : "\n";
            if (tag.getClosing() == null) {
                tag = tag.withClosing(
                        new Xml.Tag.Closing(Tree.randomId(), closingPrefix, Markers.EMPTY, tag.getName(), ""));
            } else if (!tag.getClosing().getPrefix().contains("\n")) {
                tag = tag.withClosing(tag.getClosing().withPrefix(closingPrefix));
            }

            tag = tag.withContent(contents);
        }

        return tag;
    }
}
