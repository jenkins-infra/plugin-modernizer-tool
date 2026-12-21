package io.jenkins.tools.pluginmodernizer.core.recipes;

import org.openrewrite.ExecutionContext;
import org.openrewrite.FindSourceFiles;
import org.openrewrite.Preconditions;
import org.openrewrite.Recipe;
import org.openrewrite.TreeVisitor;
import org.openrewrite.text.PlainText;
import org.openrewrite.text.PlainTextVisitor;

/**
 * Add {@code <?jelly escape-by-default='true'?>} to Jelly files that do not have it.
 * The Jelly check of {@code InjectedTest} in recent jenkins-test-harness versions fails without it.
 * The line goes after the XML declaration when there is one, and the rest of the file is kept as is.
 */
public class EnsureJellyEscapeByDefault extends Recipe {

    /**
     * The processing instruction to add.
     */
    static final String DECLARATION = "<?jelly escape-by-default='true'?>";

    @Override
    public String getDisplayName() {
        return "Add `escape-by-default` to Jelly files";
    }

    @Override
    public String getDescription() {
        return "Add `<?jelly escape-by-default='true'?>` to Jelly files that do not have it, after the XML "
                + "declaration if there is one. Recent jenkins-test-harness versions fail `InjectedTest` without it.";
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return Preconditions.check(new FindSourceFiles("**/*.jelly"), new PlainTextVisitor<>() {
            @Override
            public PlainText visitText(PlainText text, ExecutionContext ctx) {
                String content = text.getText();
                String updated = addDeclaration(content);
                return updated.equals(content) ? text : text.withText(updated);
            }
        });
    }

    /**
     * Add the declaration to the content of a Jelly file.
     * @param content The content of the file
     * @return The new content, or the same content if nothing needs to change
     */
    static String addDeclaration(String content) {
        int start = content.startsWith("\uFEFF") ? 1 : 0;
        if (content.substring(start).isBlank()) {
            return content;
        }
        int xmlDeclarationEnd = -1;
        int index = start;
        // Walk the prolog: processing instructions, comments and a doctype before the root element
        while (true) {
            while (index < content.length() && Character.isWhitespace(content.charAt(index))) {
                index++;
            }
            if (content.startsWith("<?", index)) {
                int end = content.indexOf("?>", index + 2);
                if (end < 0) {
                    return content;
                }
                String instruction = content.substring(index + 2, end);
                if (instruction.startsWith("xml") && (instruction.length() == 3 || isSpace(instruction.charAt(3)))) {
                    xmlDeclarationEnd = end + 2;
                } else if (instruction.contains("escape-by-default")) {
                    // Same test as the Jelly check of the test harness
                    return content;
                }
                index = end + 2;
            } else if (content.startsWith("<!--", index)) {
                int end = content.indexOf("-->", index + 4);
                if (end < 0) {
                    return content;
                }
                index = end + 3;
            } else if (content.startsWith("<!DOCTYPE", index)) {
                int bracket = content.indexOf('[', index);
                int close = content.indexOf('>', index);
                int end = bracket >= 0 && bracket < close ? content.indexOf("]>", bracket) : close;
                if (end < 0) {
                    return content;
                }
                index = content.indexOf('>', end) + 1;
            } else {
                break;
            }
        }
        String newline = content.contains("\r\n") ? "\r\n" : "\n";
        if (xmlDeclarationEnd >= 0) {
            return content.substring(0, xmlDeclarationEnd)
                    + newline
                    + DECLARATION
                    + content.substring(xmlDeclarationEnd);
        }
        return content.substring(0, start) + DECLARATION + newline + content.substring(start);
    }

    private static boolean isSpace(char c) {
        return c == ' ' || c == '\t' || c == '\r' || c == '\n';
    }
}
