package io.jenkins.tools.pluginmodernizer.core.recipes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.openrewrite.test.SourceSpecs.text;

import io.jenkins.tools.pluginmodernizer.core.visitors.JellyEscapeByDefaultVisitor;
import java.io.StringReader;
import javax.xml.parsers.SAXParserFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;
import org.xml.sax.InputSource;
import org.xml.sax.helpers.DefaultHandler;

/**
 * Test for {@link EnsureJellyEscapeByDefault} and {@link JellyEscapeByDefaultVisitor}.
 */
@Execution(ExecutionMode.CONCURRENT)
class EnsureJellyEscapeByDefaultTest implements RewriteTest {

    private static final String JELLY_PATH = "src/main/resources/hudson/plugins/Column/columnHeader.jelly";

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new EnsureJellyEscapeByDefault());
    }

    @Test
    void addsDeclarationAtTheTopAndKeepsTrailingNewline() {
        rewriteRun(text("""
                <j:jelly xmlns:j="jelly:core">
                  <th>Node</th>
                </j:jelly>
                """, """
                <?jelly escape-by-default='true'?>
                <j:jelly xmlns:j="jelly:core">
                  <th>Node</th>
                </j:jelly>
                """, s -> s.path(JELLY_PATH).noTrim()));
    }

    @Test
    void keepsAMissingTrailingNewline() {
        rewriteRun(text(
                "<j:jelly xmlns:j=\"jelly:core\"/>",
                "<?jelly escape-by-default='true'?>\n<j:jelly xmlns:j=\"jelly:core\"/>",
                s -> s.path(JELLY_PATH).noTrim()));
    }

    @Test
    void addsDeclarationAfterTheXmlDeclaration() {
        rewriteRun(text("""
                <?xml version="1.0" encoding="UTF-8"?>
                <!-- License -->
                <j:jelly xmlns:j="jelly:core"/>
                """, """
                <?xml version="1.0" encoding="UTF-8"?>
                <?jelly escape-by-default='true'?>
                <!-- License -->
                <j:jelly xmlns:j="jelly:core"/>
                """, s -> s.path(JELLY_PATH).noTrim()));
    }

    @Test
    void keepsCrlfLineEndings() {
        rewriteRun(text(
                "<?xml version=\"1.0\"?>\r\n<j:jelly xmlns:j=\"jelly:core\"/>\r\n",
                "<?xml version=\"1.0\"?>\r\n<?jelly escape-by-default='true'?>\r\n<j:jelly xmlns:j=\"jelly:core\"/>\r\n",
                s -> s.path(JELLY_PATH).noTrim()));
    }

    @Test
    void keepsLeadingBlankLines() {
        rewriteRun(text(
                "\n\n<j:jelly xmlns:j=\"jelly:core\"/>\n",
                "<?jelly escape-by-default='true'?>\n\n\n<j:jelly xmlns:j=\"jelly:core\"/>\n",
                s -> s.path(JELLY_PATH).noTrim()));
    }

    @Test
    void keepsAnExistingDeclarationAfterTheXmlDeclarationAndAComment() {
        // The layout used by Jenkins core views
        rewriteRun(text("""
                <?xml version="1.0" encoding="UTF-8"?>
                <!--
                The MIT License
                -->
                <?jelly escape-by-default='true'?>
                <j:jelly xmlns:j="jelly:core"/>
                """, s -> s.path(JELLY_PATH).noTrim()));
    }

    @Test
    void keepsAnExistingDeclarationWithOtherQuotesOrValue() {
        rewriteRun(
                text(
                        "<?jelly escape-by-default=\"true\"?>\n<j:jelly xmlns:j=\"jelly:core\"/>\n",
                        s -> s.path("src/main/resources/a/config.jelly").noTrim()),
                text(
                        "<!-- note -->\n<?jelly escape-by-default='false'?>\n<j:jelly xmlns:j=\"jelly:core\"/>\n",
                        s -> s.path("src/main/resources/a/raw.jelly").noTrim()));
    }

    @Test
    void addsDeclarationNextToAnotherJellyInstruction() {
        rewriteRun(text(
                "<?jelly trim='false'?>\n<j:jelly xmlns:j=\"jelly:core\"/>\n",
                "<?jelly escape-by-default='true'?>\n<?jelly trim='false'?>\n<j:jelly xmlns:j=\"jelly:core\"/>\n",
                s -> s.path(JELLY_PATH).noTrim()));
    }

    @Test
    void onlyTheFirstJellyInstructionCounts() {
        // The test harness only checks the first jelly instruction
        rewriteRun(text(
                "<?jelly trim='false'?>\n<?jelly escape-by-default='true'?>\n<j:jelly xmlns:j=\"jelly:core\"/>\n",
                "<?jelly escape-by-default='true'?>\n<?jelly trim='false'?>\n<?jelly escape-by-default='true'?>\n"
                        + "<j:jelly xmlns:j=\"jelly:core\"/>\n",
                s -> s.path(JELLY_PATH).noTrim()));
    }

    @Test
    void leavesTextThatIsNotXmlAlone() {
        // For example a UTF-16 file read with a one byte charset
        assertEquals("\u00FE\u00FF\u0000<", JellyEscapeByDefaultVisitor.addDeclaration("\u00FE\u00FF\u0000<"));
    }

    @Test
    void skipsEmptyFiles() {
        rewriteRun(
                text("", s -> s.path("src/main/resources/a/empty.jelly").noTrim()),
                text("  \n\n", s -> s.path("src/main/resources/a/blank.jelly").noTrim()));
    }

    @Test
    void leavesOtherFilesAlone() {
        rewriteRun(
                text("<div>Help</div>", s -> s.path("src/main/resources/hudson/plugins/Column/help.html")
                        .noTrim()),
                text("<project/>", s -> s.path("pom.xml").noTrim()));
    }

    @Test
    void isIdempotent() {
        String once = JellyEscapeByDefaultVisitor.addDeclaration("<?xml version=\"1.0\"?>\n<j:jelly/>\n");
        assertEquals(once, JellyEscapeByDefaultVisitor.addDeclaration(once));
        String top = JellyEscapeByDefaultVisitor.addDeclaration("<j:jelly/>");
        assertEquals(top, JellyEscapeByDefaultVisitor.addDeclaration(top));
    }

    @Test
    void outputIsWellFormedXml() throws Exception {
        String[] inputs = {
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<!-- License -->\n<j:jelly xmlns:j=\"jelly:core\"/>\n",
            "<?xml version=\"1.0\"?><j:jelly xmlns:j=\"jelly:core\"/>",
            "<?xml version=\"1.0\"?>\r\n<j:jelly xmlns:j=\"jelly:core\"/>\r\n",
            "<!-- License -->\n<j:jelly xmlns:j=\"jelly:core\"/>\n",
            "\uFEFF<j:jelly xmlns:j=\"jelly:core\"/>\n",
            "<?xml version=\"1.0\"?>\n<!DOCTYPE j:jelly [ <!ENTITY a \"]>\"> ] >\n<j:jelly xmlns:j=\"jelly:core\"/>\n",
            "<?xml version=\"1.0\"?>\r<j:jelly xmlns:j=\"jelly:core\"/>\r",
        };
        SAXParserFactory factory = SAXParserFactory.newInstance();
        factory.setNamespaceAware(true);
        for (String input : inputs) {
            String output = JellyEscapeByDefaultVisitor.addDeclaration(input);
            factory.newSAXParser()
                    .parse(new InputSource(new StringReader(output.replace("\uFEFF", ""))), new DefaultHandler());
            assertEquals(
                    true, output.contains(JellyEscapeByDefaultVisitor.DECLARATION), "Declaration missing in " + output);
        }
    }

    @Test
    void addsDeclarationWhenTheFirstInstructionOnlyHasASimilarName() {
        rewriteRun(text(
                "<?jelly escape-by-defaulted='false'?>\n<j:jelly xmlns:j=\"jelly:core\"/>\n",
                "<?jelly escape-by-default='true'?>\n<?jelly escape-by-defaulted='false'?>\n"
                        + "<j:jelly xmlns:j=\"jelly:core\"/>\n",
                s -> s.path(JELLY_PATH).noTrim()));
    }

    @Test
    void addsDeclarationWhenTheAttributeIsOnlyInsideAnotherValue() {
        assertEquals(
                "<?jelly escape-by-default='true'?>\n<?jelly note=\" escape-by-default='false'\"?>\n<j:jelly/>\n",
                JellyEscapeByDefaultVisitor.addDeclaration(
                        "<?jelly note=\" escape-by-default='false'\"?>\n<j:jelly/>\n"));
    }

    @Test
    void keepsADeclarationThatComesAfterAnotherAttribute() {
        String content = "<?jelly trim = 'false'  escape-by-default = \"true\"?>\n<j:jelly/>\n";
        assertEquals(content, JellyEscapeByDefaultVisitor.addDeclaration(content));
    }

    @Test
    void addsDeclarationAfterADoctypeWithABracketInItsSystemId() {
        assertEquals(
                "<?jelly escape-by-default='true'?>\n<!DOCTYPE j:jelly SYSTEM \"foo[bar.dtd\">\n<j:jelly/>\n",
                JellyEscapeByDefaultVisitor.addDeclaration("<!DOCTYPE j:jelly SYSTEM \"foo[bar.dtd\">\n<j:jelly/>\n"));
    }

    @Test
    void addsDeclarationAfterAnInternalSubsetClosedWithSpace() {
        assertEquals(
                "<?xml version=\"1.0\"?>\n<?jelly escape-by-default='true'?>\n"
                        + "<!DOCTYPE j:jelly [ <!ENTITY a \"]>\"> <!-- ] > --> ] >\n<j:jelly/>\n",
                JellyEscapeByDefaultVisitor.addDeclaration(
                        "<?xml version=\"1.0\"?>\n<!DOCTYPE j:jelly [ <!ENTITY a \"]>\"> <!-- ] > --> ] >\n<j:jelly/>\n"));
    }

    @Test
    void keepsCrOnlyLineEndings() {
        assertEquals(
                "<?xml version=\"1.0\"?>\r<?jelly escape-by-default='true'?>\r<j:jelly/>\r",
                JellyEscapeByDefaultVisitor.addDeclaration("<?xml version=\"1.0\"?>\r<j:jelly/>\r"));
    }

    @Test
    void keepsAByteOrderMarkFirst() {
        assertEquals(
                "\uFEFF<?jelly escape-by-default='true'?>\n<j:jelly/>\n",
                JellyEscapeByDefaultVisitor.addDeclaration("\uFEFF<j:jelly/>\n"));
    }
}
