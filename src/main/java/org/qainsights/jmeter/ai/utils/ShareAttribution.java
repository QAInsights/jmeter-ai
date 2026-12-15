package org.qainsights.jmeter.ai.utils;

import org.commonmark.node.FencedCodeBlock;
import org.commonmark.parser.Parser;

public final class ShareAttribution {
    public static final String SITE_URL = "https://jmeter.ai";
    private static final String LABEL = "Generated with Feather Wand — ";
    private static final String MARKDOWN_FOOTER = "\n" + LABEL + "[jmeter.ai](" + SITE_URL + ")\n";
    private static final Parser MARKDOWN_PARSER = Parser.builder().build();

    private ShareAttribution() {
    }

    public static String forMarkdown(String content) {
        if (!AiConfig.isShareAttributionEnabled() || content.isBlank()) {
            return content;
        }
        String lineBreak = content.endsWith("\n") ? "" : "\n";
        String closingFence = "";
        if (MARKDOWN_PARSER.parse(content).getLastChild() instanceof FencedCodeBlock fence
                && fence.getClosingFenceLength() == null) {
            closingFence = fence.getFenceCharacter().repeat(fence.getOpeningFenceLength()) + "\n";
        }
        return content + lineBreak + closingFence + MARKDOWN_FOOTER;
    }

    public static String refreshMarkdown(String content) {
        if (content.endsWith(MARKDOWN_FOOTER)) {
            content = content.substring(0, content.length() - MARKDOWN_FOOTER.length());
        }
        return forMarkdown(content);
    }

    public static String htmlFooter() {
        return AiConfig.isShareAttributionEnabled()
                ? "<footer class=\"attribution\">" + LABEL + "<a href=\"" + SITE_URL + "\">jmeter.ai</a></footer>\n"
                : "";
    }
}
