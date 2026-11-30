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
        String iconText) {

    public enum Kind {
        LINK,
        ELEMENT
    }

    /** User-facing plaintext when copying a visual token into another editor. */
    public String copyText() {
        return kind == Kind.ELEMENT ? "@" + label : serialized;
    }

    public static ComposerToken link(String url, String label, String provider) {
        return new ComposerToken(
                Kind.LINK,
                label,
                url,
                url,
                "GitLab".equalsIgnoreCase(provider) ? "GL" : "GH");
    }

    public static ComposerToken element(ElementMention mention) {
        String path = mention.path() == null || mention.path().isBlank()
                ? "Test plan root"
                : mention.path();
        return new ComposerToken(
                Kind.ELEMENT,
                mention.name(),
                "@[" + clean(mention.name()) + " | " + clean(mention.type()) + " | " + clean(path) + "]",
                mention.type() + " · " + path,
                "@");
    }

    private static String clean(String value) {
        if (value == null) {
            return "";
        }
        return value.replace('\n', ' ').replace('\r', ' ').trim();
    }
}
