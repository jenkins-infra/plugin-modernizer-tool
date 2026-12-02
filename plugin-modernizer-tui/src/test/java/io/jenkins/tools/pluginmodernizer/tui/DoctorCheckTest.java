package io.jenkins.tools.pluginmodernizer.tui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class DoctorCheckTest {

    @Test
    void nullValueIsShownAsNotSet() {
        assertEquals("not set", DoctorCheck.info("Java", "Home", null).value());
    }

    @Test
    void valueIsKept() {
        assertEquals("/opt/java", DoctorCheck.ok("Java", "Home", "/opt/java").value());
    }
}
