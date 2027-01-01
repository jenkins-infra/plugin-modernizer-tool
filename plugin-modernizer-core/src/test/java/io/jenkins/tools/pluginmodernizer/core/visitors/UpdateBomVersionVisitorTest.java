package io.jenkins.tools.pluginmodernizer.core.visitors;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import org.openrewrite.xml.tree.Xml;

/**
 * Tests for {@link UpdateBomVersionVisitor}.
 */
public class UpdateBomVersionVisitorTest {

    @Test
    void resolvesNestedProperties() {
        Xml.Tag properties = Xml.Tag.build("""
                <properties>
                  <jenkins.baseline>2.479</jenkins.baseline>
                  <bom>${jenkins.baseline}.x</bom>
                </properties>
                """);
        assertEquals("bom-2.479.x", UpdateBomVersionVisitor.resolveProperties("bom-${bom}", properties));
    }

    @Test
    void keepsUnknownPropertyUnresolved() {
        Xml.Tag properties = Xml.Tag.build("""
                <properties>
                  <bom>${missing}.x</bom>
                </properties>
                """);
        assertEquals("bom-${missing}.x", UpdateBomVersionVisitor.resolveProperties("bom-${bom}", properties));
    }

    @Test
    void stopsOnPropertyCycle() {
        Xml.Tag properties = Xml.Tag.build("""
                <properties>
                  <a>${b}</a>
                  <b>x${a}</b>
                </properties>
                """);
        assertEquals("bom-x${a}", UpdateBomVersionVisitor.resolveProperties("bom-${a}", properties));
    }
}
