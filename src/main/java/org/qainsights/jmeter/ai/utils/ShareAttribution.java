package org.qainsights.jmeter.ai.utils;

public final class ShareAttribution {
    public static final String SITE_URL = "https://jmeter.ai";
    private static final String LABEL = "Generated with Feather Wand — ";
    private static final String MARKDOWN_FOOTER = "\n" + LABEL + "[jmeter.ai](" + SITE_URL + ")\n";

    private ShareAttribution() {
    }

    public static String forMarkdown(String content) {
        if (!AiConfig.isShareAttributionEnabled() || content.isBlank()) {
            return content;
        }
        return content + (content.endsWith("\n") ? "" : "\n") + MARKDOWN_FOOTER;
    }

    public static String refreshMarkdown(String content) {
        if (content.endsWith(MARKDOWN_FOOTER)) {
            return AiConfig.isShareAttributionEnabled()
                    ? content : content.substring(0, content.length() - MARKDOWN_FOOTER.length());
        }
        return forMarkdown(content);
    }

    public static String htmlFooter() {
        return AiConfig.isShareAttributionEnabled()
                ? "<footer class=\"attribution\">" + LABEL + "<a href=\"" + SITE_URL + "\">jmeter.ai</a></footer>\n"
                : "";
    }
}
