package io.jenkins.tools.pluginmodernizer.core.visitors;

import org.openrewrite.ExecutionContext;
import org.openrewrite.text.PlainText;
import org.openrewrite.text.PlainTextVisitor;

/**
 * Add {@code <?jelly escape-by-default='true'?>} to a Jelly file whose first {@code <?jelly?>} instruction does not
 * set {@code escape-by-default}, which is what the Jelly check of the test harness looks at.
 * The line goes after the XML declaration when there is one, so the file stays valid XML.
 */
public class JellyEscapeByDefaultVisitor extends PlainTextVisitor<ExecutionContext> {

    /**
     * The processing instruction to add.
     */
    public static final String DECLARATION = "<?jelly escape-by-default='true'?>";

    @Override
    public PlainText visitText(PlainText text, ExecutionContext ctx) {
        String content = text.getText();
        String updated = addDeclaration(content);
        return updated.equals(content) ? text : text.withText(updated);
    }

    /**
     * Add the declaration to the content of a Jelly file.
     * @param content The content of the file
     * @return The new content, or the same content if nothing needs to change
     */
    public static String addDeclaration(String content) {
        int start = content.startsWith("\uFEFF") ? 1 : 0;
        int index = start;
        int xmlDeclarationEnd = -1;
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
                if (hasTarget(instruction, "xml")) {
                    xmlDeclarationEnd = end + 2;
                } else if (hasTarget(instruction, "jelly")) {
                    // Only the first jelly instruction counts, as in the test harness
                    if (instruction.contains("escape-by-default")) {
                        return content;
                    }
                    break;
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
        // Empty files, and files not read as XML text (for example UTF-16), are left alone
        if (!content.startsWith("<", index)) {
            return content;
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

    private static boolean hasTarget(String instruction, String target) {
        return instruction.startsWith(target)
                && (instruction.length() == target.length()
                        || Character.isWhitespace(instruction.charAt(target.length())));
    }
}
