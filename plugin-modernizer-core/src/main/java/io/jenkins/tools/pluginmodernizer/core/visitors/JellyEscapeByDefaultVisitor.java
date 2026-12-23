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

    /**
     * The attribute that turns on escaping.
     */
    private static final String ESCAPE_BY_DEFAULT = "escape-by-default";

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
                    if (hasAttribute(instruction, "jelly", ESCAPE_BY_DEFAULT)) {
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
                int end = doctypeEnd(content, index);
                if (end < 0) {
                    return content;
                }
                index = end;
            } else {
                break;
            }
        }
        // Empty files, and files not read as XML text (for example UTF-16), are left alone
        if (!content.startsWith("<", index)) {
            return content;
        }
        String newline = content.contains("\r\n") ? "\r\n" : content.contains("\r") ? "\r" : "\n";
        if (xmlDeclarationEnd >= 0) {
            return content.substring(0, xmlDeclarationEnd)
                    + newline
                    + DECLARATION
                    + content.substring(xmlDeclarationEnd);
        }
        return content.substring(0, start) + DECLARATION + newline + content.substring(start);
    }

    /**
     * Find the end of a doctype declaration, skipping quoted literals, comments and the internal subset.
     * @param content The content of the file
     * @param index The index of {@code <!DOCTYPE}
     * @return The index after the closing {@code >}, or -1 if there is none
     */
    private static int doctypeEnd(String content, int index) {
        char quote = 0;
        boolean subset = false;
        for (int i = index + "<!DOCTYPE".length(); i < content.length(); i++) {
            char c = content.charAt(i);
            if (quote != 0) {
                if (c == quote) {
                    quote = 0;
                }
            } else if (subset && content.startsWith("<!--", i)) {
                int end = content.indexOf("-->", i + 4);
                if (end < 0) {
                    return -1;
                }
                i = end + 2;
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '[') {
                subset = true;
            } else if (c == ']') {
                subset = false;
            } else if (c == '>' && !subset) {
                return i + 1;
            }
        }
        return -1;
    }

    /**
     * Check whether an instruction has an attribute, reading its pseudo attributes one by one so text inside a
     * quoted value never counts.
     * @param instruction The text between {@code <?} and {@code ?>}
     * @param target The target of the instruction
     * @param attribute The attribute name
     * @return true if the attribute is set, false if not or if the attributes cannot be read
     */
    private static boolean hasAttribute(String instruction, String target, String attribute) {
        int length = instruction.length();
        int i = target.length();
        while (true) {
            i = skipWhitespace(instruction, i);
            int nameStart = i;
            while (i < length && !Character.isWhitespace(instruction.charAt(i)) && instruction.charAt(i) != '=') {
                i++;
            }
            if (i == nameStart) {
                return false;
            }
            String name = instruction.substring(nameStart, i);
            i = skipWhitespace(instruction, i);
            if (i >= length || instruction.charAt(i) != '=') {
                return false;
            }
            i = skipWhitespace(instruction, i + 1);
            if (i >= length || (instruction.charAt(i) != '\'' && instruction.charAt(i) != '"')) {
                return false;
            }
            int valueEnd = instruction.indexOf(instruction.charAt(i), i + 1);
            if (valueEnd < 0) {
                return false;
            }
            if (name.equals(attribute)) {
                return true;
            }
            i = valueEnd + 1;
        }
    }

    private static int skipWhitespace(String text, int index) {
        while (index < text.length() && Character.isWhitespace(text.charAt(index))) {
            index++;
        }
        return index;
    }

    private static boolean hasTarget(String instruction, String target) {
        return instruction.startsWith(target)
                && (instruction.length() == target.length()
                        || Character.isWhitespace(instruction.charAt(target.length())));
    }
}
