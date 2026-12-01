package org.qainsights.jmeter.ai.intellisense;

/** A live JMeter test-plan element offered by the composer mention picker. */
public record ElementMention(String name, String type, String path) {

    public String description() {
        if (path == null || path.isBlank()) {
            return type;
        }
        return type + " · " + path;
    }
}
