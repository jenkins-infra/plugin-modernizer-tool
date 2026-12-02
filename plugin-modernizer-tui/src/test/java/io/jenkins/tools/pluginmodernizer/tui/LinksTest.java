package io.jenkins.tools.pluginmodernizer.tui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class LinksTest {

    @Test
    void findsLinkAndItsColumns() {
        String line = "Pull request created: https://github.com/jenkinsci/icescrum-plugin/pull/42";
        List<Links.Link> links = Links.find(line);
        assertEquals(1, links.size());
        Links.Link link = links.getFirst();
        assertEquals("https://github.com/jenkinsci/icescrum-plugin/pull/42", link.url());
        assertEquals(line.indexOf("https"), link.start());
        assertEquals(line.length(), link.end());
        assertTrue(link.contains(link.start()));
    }

    @Test
    void dropsTrailingPunctuation() {
        assertEquals(
                "https://github.com/org/repo",
                Links.find("See (https://github.com/org/repo).").getFirst().url());
    }

    @Test
    void keepsQueryString() {
        assertEquals(
                "https://example.com/a?b=1&c=2",
                Links.find("at https://example.com/a?b=1&c=2").getFirst().url());
    }

    @Test
    void ignoresOtherSchemes() {
        assertTrue(Links.find("file:///etc/passwd and ftp://host").isEmpty());
    }

    @Test
    void lastLinkIsTheMostRecent() {
        assertEquals(
                "https://b.example", Links.last(List.of("https://a.example", "no link", "https://b.example", "done")));
        assertNull(Links.last(List.of("no link")));
    }
}
