package org.qainsights.jmeter.ai.gui.composer;

import org.qainsights.jmeter.ai.intellisense.ElementMention;

/**
 * Model-facing representation behind one inline composer pill. The pill label
 * is optimized for reading; the serialized value is what is submitted to the
 * model, so visual rendering never loses the user's original context.
 */
public record ComposerToken(
        Kind kind,
        String label,
        String serialized,
        String tooltip,
        String iconText,
        ElementMention element) {

    public enum Kind {
        LINK,
        ELEMENT
    }

    /** User-facing plaintext when copying a visual token into another editor. */
    public String copyText() {
        return kind == Kind.ELEMENT ? "@" + label : serialized;
    }

    public static ComposerToken link(String url, String label, String provider) {
        return link(url, label, provider, url);
    }

    public static ComposerToken link(String url, String label, String provider, String tooltip) {
        return new ComposerToken(
                Kind.LINK,
                label,
                url,
                tooltip == null || tooltip.isBlank() ? url : tooltip,
                "GitLab".equalsIgnoreCase(provider) ? "GL" : "GH",
                null);
    }

    public static ComposerToken element(ElementMention mention) {
        String path = mention.path() == null || mention.path().isBlank()
                ? "Test plan root"
                : mention.path();
        String tooltip = mention.name() + "\n" + mention.type() + " · " + path
                + "\nClick to select in Test Plan";
        return new ComposerToken(
                Kind.ELEMENT,
                mention.name(),
                "@[" + clean(mention.name()) + " | " + clean(mention.type()) + " | " + clean(path) + "]",
                tooltip,
                iconForType(mention.type()),
                mention);
    }

    static String iconForType(String type) {
        String normalized = type == null ? "" : type.toLowerCase(java.util.Locale.ROOT);
        if (normalized.contains("jsr223") || normalized.contains("processor")) {
            return "code";
        }
        if (normalized.contains("http") || normalized.contains("graphql")) {
            return "globe";
        }
        if (normalized.contains("thread group")) {
            return "users";
        }
        if (normalized.contains("controller")) {
            return "workflow";
        }
        if (normalized.contains("assertion")) {
            return "circlecheck";
        }
        if (normalized.contains("csv") || normalized.contains("data set")) {
            return "sheet";
        }
        if (normalized.contains("config")) {
            return "database";
        }
        if (normalized.contains("timer")) {
            return "timer";
        }
        if (normalized.contains("listener") || normalized.contains("report")
                || normalized.contains("results") || normalized.contains("graph")) {
            return "chartcolumn";
        }
        if (normalized.contains("test plan")) {
            return "clipboardlist";
        }
        return "atsign";
    }

    private static String clean(String value) {
        if (value == null) {
            return "";
        }
        return value.replace('\n', ' ').replace('\r', ' ').trim();
    }
}
