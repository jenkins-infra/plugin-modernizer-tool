package io.jenkins.tools.pluginmodernizer.core.extractor;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class MetadataFlagTest {

    @Test
    void skipsLicensesWithoutNames() {
        MetadataXmlTag unnamed = tag("license", tag("url", "https://example.org"));
        MetadataXmlTag licenses = tag("licenses", unnamed);
        assertFalse(MetadataFlag.LICENSE_SET.isApplicable(licenses));

        licenses.setChildren(List.of(unnamed, tag("license", tag("name", "MIT"))));
        assertTrue(MetadataFlag.LICENSE_SET.isApplicable(licenses));
    }

    @Test
    void skipsDevelopersWithoutIds() {
        MetadataXmlTag unnamed = tag("developer", tag("name", "Example"));
        MetadataXmlTag developers = tag("developers", unnamed);
        assertFalse(MetadataFlag.DEVELOPER_SET.isApplicable(developers));

        developers.setChildren(List.of(unnamed, tag("developer", tag("id", "example"))));
        assertTrue(MetadataFlag.DEVELOPER_SET.isApplicable(developers));
    }

    private static MetadataXmlTag tag(String name, MetadataXmlTag... children) {
        MetadataXmlTag tag = new MetadataXmlTag();
        tag.setName(name);
        tag.setChildren(List.of(children));
        return tag;
    }

    private static MetadataXmlTag tag(String name, String value) {
        MetadataXmlTag tag = tag(name);
        tag.setValue(Optional.of(value));
        return tag;
    }
}
