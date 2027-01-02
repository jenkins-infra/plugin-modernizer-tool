package io.jenkins.plugins.legacylombok;

import lombok.Getter;

public class Example {
    @Getter
    private String value;

    public String readValue() {
        return getValue();
    }
}
