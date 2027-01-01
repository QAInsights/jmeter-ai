package org.qainsights.jmeter.ai.gui;

import java.awt.Color;
import java.awt.Font;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.swing.BorderFactory;
import javax.swing.JPanel;
import javax.swing.text.BadLocationException;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Renders markdown text into a {@link StyledDocument} for the chat transcript.
 * <p>
 * Supported formatting: fenced code blocks (rendered as embedded panels with a
 * Copy button via {@link CodeBlockRenderer}), headings ({@code #}..{@code ###}),
 * bold, italic, inline code, unordered list bullets ({@code - }/{@code * }),
 * horizontal rules ({@code ---}), and links ({@code [label](url)}) shown as
 * accented underlined labels.
 * <p>
 * Extracted from {@link MessageProcessor} so both classes stay focused and
 * within the project's file line limit.
 */
class MarkdownRenderer {

    private static final Logger log = LoggerFactory.getLogger(
        MarkdownRenderer.class
    );

    static final String LINK_URL_ATTRIBUTE = "featherwand-link-url";

    private static final Pattern CODE_BLOCK_PATTERN = Pattern.compile(
        "```([\\w-]*)\\s*([\\s\\S]*?)```"
    );
    private static final Pattern BULLET_PATTERN = Pattern.compile("^(\\s*)[-*]\\s+.*");
    private static final Pattern HR_PATTERN = Pattern.compile(
        "^\\s*(-{3,}|\\*{3,}|_{3,})\\s*$"
    );
    private static final Pattern LINK_PATTERN = Pattern.compile(
        "\\[([^\\]]+)\\]\\(([^)]+)\\)"
    );
    private final Map<String, String> codeSnippets = new HashMap<>();

    /**
     * Processes a markdown message and applies formatting to the document.
     *
     * @param doc The document to apply formatting to
     * @param message The markdown message to process
     * @throws BadLocationException If there is an error with the document location
     */
    public void process(StyledDocument doc, String message)
        throws BadLocationException {
        log.info("Processing markdown message");

        // Extract code blocks first
        Matcher matcher = CODE_BLOCK_PATTERN.matcher(message);
        StringBuffer sb = new StringBuffer();
        int codeBlockCount = 0;

        while (matcher.find()) {
            codeBlockCount++;
            String language = matcher.group(1).trim();
            String code = matcher.group(2);

            // Store the code snippet for potential reuse
            String snippetKey = "snippet_" + codeBlockCount;
            codeSnippets.put(snippetKey, code);

            // Replace the code block with a placeholder
            // Add extra newlines before and after for better spacing
            String placeholder =
                "\n[CODE_BLOCK:" + snippetKey + ":" + language + "]\n";
            matcher.appendReplacement(
                sb,
                Matcher.quoteReplacement(placeholder)
            );
        }
        matcher.appendTail(sb);

        // Process the text without code blocks
        String processedText = sb.toString();
        processBasicMarkdown(doc, processedText);
    }

    /**
     * Gets the stored code snippets.
     *
     * @return The map of code snippets
     */
    public Map<String, String> getCodeSnippets() {
        return codeSnippets;
    }

    /**
     * Processes basic markdown formatting and code block placeholders.
     */
    private void processBasicMarkdown(StyledDocument doc, String text)
        throws BadLocationException {
        // HTML breaks emitted by some models render as newlines instead of leaking
        text = replaceHtmlBreaksOutsideCode(text);
        // One blank line around a code block comes from the renderer; drop the source's own.
        // Character classes, not repeated groups: a long run of blank lines must not recurse.
        text = text.replaceAll("\\n[ \\t\\n]*\\n(\\[CODE_BLOCK:[^\\]\\n]*\\])", "\n$1")
                .replaceAll("(\\[CODE_BLOCK:[^\\]\\n]*\\])\\n[ \\t\\n]*\\n", "$1\n");
        String[] lines = text.split("\n");

        SimpleAttributeSet normal = new SimpleAttributeSet();
        Font ui = UiTokens.interfaceFont();
        StyleConstants.setFontFamily(normal, ui == null ? Font.DIALOG : ui.getFamily());
        if (ui != null) StyleConstants.setFontSize(normal, ui.getSize());

        SimpleAttributeSet bold = new SimpleAttributeSet(normal);
        StyleConstants.setBold(bold, true);

        SimpleAttributeSet italic = new SimpleAttributeSet(normal);
        StyleConstants.setItalic(italic, true);

        Object baseFontProp = doc.getProperty("featherwand.baseFont");
        int baseFontSize = baseFontProp instanceof Font f ? f.getSize() : 12;
        SimpleAttributeSet heading1 = headingOf(bold, baseFontSize, 6);
        SimpleAttributeSet heading2 = headingOf(bold, baseFontSize, 4);
        SimpleAttributeSet heading3 = headingOf(bold, baseFontSize, 2);

        SimpleAttributeSet codeStyle = new SimpleAttributeSet();
        Font editor = UiTokens.editorFont();
        StyleConstants.setFontFamily(codeStyle, editor == null ? Font.MONOSPACED : editor.getFamily());
        if (editor != null) StyleConstants.setFontSize(codeStyle, editor.getSize());
        StyleConstants.setBackground(codeStyle, ThemeColors.codeBackground());

        SimpleAttributeSet linkStyle = new SimpleAttributeSet(normal);
        StyleConstants.setForeground(linkStyle, ThemeColors.accent());
        StyleConstants.setUnderline(linkStyle, true);

        InlineStyles styles = new InlineStyles(
            normal, bold, italic, codeStyle, linkStyle
        );

        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            // Check for code block placeholder
            if (
                line.trim().startsWith("[CODE_BLOCK:") &&
                line.trim().endsWith("]")
            ) {
                renderPlaceholderCodeBlock(doc, line, normal);
                continue;
            }

            // Markdown table: header line, separator, then body rows
            if (TableBlockRenderer.isTableLine(line) && i + 1 < lines.length
                    && TableBlockRenderer.isTableSeparator(lines[i + 1])) {
                List<String> header = TableBlockRenderer.splitRow(line);
                List<List<String>> rows = new java.util.ArrayList<>();
                i += 2;
                while (i < lines.length && TableBlockRenderer.isTableLine(lines[i])) {
                    rows.add(TableBlockRenderer.splitRow(lines[i]));
                    i++;
                }
                i--; // step back: the for-loop increments past the last row
                TableBlockRenderer.render(doc, header, rows);
                continue;
            }

            if (HR_PATTERN.matcher(line).matches()) {
                renderHorizontalRule(doc);
                continue;
            }

            if (line.startsWith("# ")) {
                doc.insertString(doc.getLength(), line.substring(2) + "\n", heading1);
            } else if (line.startsWith("## ")) {
                doc.insertString(doc.getLength(), line.substring(3) + "\n", heading2);
            } else if (line.startsWith("### ")) {
                doc.insertString(doc.getLength(), line.substring(4) + "\n", heading3);
            } else if (line.startsWith("#### ")) {
                doc.insertString(doc.getLength(), line.substring(5) + "\n", bold);
            } else if (line.startsWith("> ")) {
                SimpleAttributeSet quoteStyle = new SimpleAttributeSet(italic);
                StyleConstants.setForeground(quoteStyle, ThemeColors.secondaryText());
                doc.insertString(doc.getLength(), "\u2502\u00A0", quoteStyle);
                processInline(doc, line.substring(2), styles, false);
            } else if (BULLET_PATTERN.matcher(line).matches()) {
                // Unordered list item (including nested): normalized bullet + inline formatting
                int markerIdx = 0;
                while (markerIdx < line.length() && Character.isWhitespace(line.charAt(markerIdx))) {
                    markerIdx++;
                }
                String indent = line.substring(0, markerIdx).replace(' ', '\u00A0');
                doc.insertString(doc.getLength(), indent + "\u2022\u00A0", bold);
                processInline(doc, line.substring(markerIdx + 1).stripLeading(), styles, false);
            } else {
                processInline(doc, line, styles, true);
            }
        }
    }

    /**
     * Replaces {@code <br>} variants with newlines, but only outside inline
     * code spans - a literal `` `<br>` `` example in backticks must survive.
     */
    static String replaceHtmlBreaksOutsideCode(String text) {
        Pattern br = Pattern.compile("(?i)<br\\s*/?>");
        java.util.List<int[]> codeSpans = new java.util.ArrayList<>();
        int open = -1;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '`') {
                if (open < 0) {
                    open = i;
                } else {
                    codeSpans.add(new int[]{open, i + 1});
                    open = -1;
                }
            }
        }
        Matcher matcher = br.matcher(text);
        StringBuffer sb = new StringBuffer();
        while (matcher.find()) {
            boolean inCode = false;
            for (int[] span : codeSpans) {
                if (matcher.start() >= span[0] && matcher.start() < span[1]) {
                    inCode = true;
                    break;
                }
            }
            matcher.appendReplacement(sb,
                    Matcher.quoteReplacement(inCode ? matcher.group() : "\n"));
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    private static SimpleAttributeSet headingOf(SimpleAttributeSet base, int baseSize, int plus) {
        SimpleAttributeSet heading = new SimpleAttributeSet(base);
        StyleConstants.setFontSize(heading, baseSize + plus);
        return heading;
    }

    /** Renders a stored code block referenced by a placeholder line. */
    private void renderPlaceholderCodeBlock(
        StyledDocument doc,
        String line,
        SimpleAttributeSet normal
    ) throws BadLocationException {
        String[] parts = line
            .trim()
            .substring(12, line.trim().length() - 1)
            .split(":");
        String snippetKey = parts[0];
        String language = parts.length > 1 ? parts[1] : "";

        String code = codeSnippets.get(snippetKey);
        if (code != null) {
            // Add extra spacing before the code block
            doc.insertString(doc.getLength(), "\n", normal);
            CodeBlockRenderer.render(doc, code, language);
            // Add extra spacing after the code block
            doc.insertString(doc.getLength(), "\n", normal);
        }
    }

    /** Renders a horizontal rule as a thin embedded divider component. */
    private void renderHorizontalRule(StyledDocument doc)
        throws BadLocationException {
        JPanel rule = new JPanel();
        rule.setBorder(
            BorderFactory.createMatteBorder(1, 0, 0, 0, ThemeColors.border())
        );
        rule.setPreferredSize(new java.awt.Dimension(1, 6));
        rule.setOpaque(false);

        SimpleAttributeSet componentStyle = new SimpleAttributeSet();
        StyleConstants.setComponent(componentStyle, rule);
        doc.insertString(doc.getLength(), " ", componentStyle);
        doc.insertString(doc.getLength(), "\n", null);
    }

    /**
     * Writes one line with inline formatting (bold, italic, inline code,
     * links) applied.
     *
     * @param appendNewline true to terminate the line with a newline
     */
    private void processInline(
        StyledDocument doc,
        String line,
        InlineStyles styles,
        boolean appendNewline
    ) throws BadLocationException {
        StringBuilder currentText = new StringBuilder();
        SimpleAttributeSet currentStyle = styles.normal;
        SimpleAttributeSet outsideCodeStyle = styles.normal;

        int i = 0;
        while (i < line.length()) {
            char c = line.charAt(i);

            // Links: [label](url) - label shown accented/underlined, url preserved as attribute
            if (currentStyle != styles.code && c == '[') {
                Matcher m = LINK_PATTERN.matcher(line.substring(i));
                if (m.lookingAt() && m.start() == 0) {
                    flushRun(doc, currentText, currentStyle);
                    insertLink(doc, m.group(1), m.group(2).trim(), styles.link);
                    i += m.end();
                    continue;
                }
            }

            String emphasis = currentStyle == styles.bold ? "**" : currentStyle == styles.italic ? "*" : "";
            String rawUrl = currentStyle == styles.code || (c != 'h' && c != 'H')
                    ? null : bareUrlAt(line, i, emphasis);
            if (rawUrl != null) {
                flushRun(doc, currentText, currentStyle);
                insertLink(doc, rawUrl, rawUrl, styles.link);
                i += rawUrl.length();
                continue;
            }

            // Check for bold (**text**)
            if (currentStyle != styles.code && c == '*' && i + 1 < line.length() && line.charAt(i + 1) == '*'
                    && (currentStyle == styles.bold || line.indexOf("**", i + 2) >= 0)) {
                flushRun(doc, currentText, currentStyle);
                currentStyle = currentStyle == styles.bold ? styles.normal : styles.bold;
                i += 2;
            } else if (currentStyle != styles.code && c == '*'
                    && (i + 1 == line.length() || line.charAt(i + 1) != '*')
                    && (i == 0 || line.charAt(i - 1) != '*')
                    && (currentStyle == styles.italic || line.indexOf('*', i + 1) >= 0)) {
                // Check for italic (*text*) only when a closing '*' exists on this line
                flushRun(doc, currentText, currentStyle);
                currentStyle = currentStyle == styles.italic ? styles.normal : styles.italic;
                i++;
            } else if (c == '`') {
                // Inline code (`text`): if the entire span is a single web URL, make it clickable
                if (currentStyle != styles.code) {
                    int closing = line.indexOf('`', i + 1);
                    if (closing > i + 1) {
                        String span = line.substring(i + 1, closing);
                        if (isSingleWebUrl(span)) {
                            flushRun(doc, currentText, currentStyle);
                            SimpleAttributeSet codeLink = new SimpleAttributeSet(styles.code);
                            StyleConstants.setForeground(codeLink, ThemeColors.accent());
                            StyleConstants.setUnderline(codeLink, true);
                            insertLink(doc, span, span.trim(), codeLink);
                            i = closing + 1;
                            continue;
                        }
                    }
                }
                flushRun(doc, currentText, currentStyle);
                if (currentStyle == styles.code) {
                    currentStyle = outsideCodeStyle;
                } else {
                    outsideCodeStyle = currentStyle;
                    currentStyle = styles.code;
                }
                i++;
            } else {
                currentText.append(c);
                i++;
            }
        }

        String tail = keepEdgeSpaces(currentText.toString());
        if (appendNewline) {
            doc.insertString(doc.getLength(), tail.isEmpty() ? "\n" : tail + "\n", currentStyle);
        } else {
            if (!tail.isEmpty()) {
                doc.insertString(doc.getLength(), tail, currentStyle);
            }
            doc.insertString(doc.getLength(), "\n", styles.normal);
        }
    }

    /**
     * Writes the buffered run. Spaces at either end become no-break spaces:
     * Swing gives a normal space on the edge of a styled run no width, so
     * "rating. Each" paints as "rating.Each" where bold meets regular text.
     */
    private static void flushRun(StyledDocument doc, StringBuilder currentText, SimpleAttributeSet style)
            throws BadLocationException {
        if (currentText.isEmpty()) {
            return;
        }
        doc.insertString(doc.getLength(), keepEdgeSpaces(currentText.toString()), style);
        currentText.setLength(0);
    }

    private static String keepEdgeSpaces(String text) {
        int start = 0;
        int end = text.length();
        while (start < end && text.charAt(start) == ' ') {
            start++;
        }
        while (end > start && text.charAt(end - 1) == ' ') {
            end--;
        }
        if (start == 0 && end == text.length()) {
            return text;
        }
        return "\u00A0".repeat(start) + text.substring(start, end) + "\u00A0".repeat(text.length() - end);
    }

    private static String bareUrlAt(String line, int start, String emphasis) {
        if (start > 0) {
            int previous = line.codePointBefore(start);
            if (Character.isLetterOrDigit(previous) || previous == '_' || previous == '@') {
                return null;
            }
        }
        int schemeLength = line.regionMatches(true, start, "https://", 0, 8) ? 8
                : line.regionMatches(true, start, "http://", 0, 7) ? 7 : 0;
        if (schemeLength == 0) {
            return null;
        }
        Deque<Integer> opens = new ArrayDeque<>();
        int end = start + schemeLength;
        for (; end < line.length(); end++) {
            char c = line.charAt(end);
            if (Character.isWhitespace(c) || "<>\"'`".indexOf(c) >= 0
                    || closesBareUrlEmphasis(line, end, emphasis)) {
                break;
            }
            if (c == '(' || c == '[') {
                opens.push(end);
            } else if (c == ')' || c == ']') {
                if (opens.isEmpty() || line.charAt(opens.peek()) != (c == ')' ? '(' : '[')) {
                    break;
                }
                opens.pop();
            }
        }
        if (!opens.isEmpty()) {
            end = opens.getLast();
        }
        String url = trimTrailingUrlPunctuation(line.substring(start, end));
        return url.length() > schemeLength ? url : null;
    }

    private static boolean closesBareUrlEmphasis(String line, int start, String emphasis) {
        if (emphasis.isEmpty() || !line.startsWith(emphasis, start)) {
            return false;
        }
        int after = start + emphasis.length();
        return after == line.length() || Character.isWhitespace(line.charAt(after))
                || ".,;:!?)]<>\"'`".indexOf(line.charAt(after)) >= 0;
    }

    private static void insertLink(StyledDocument doc, String label, String url, SimpleAttributeSet baseStyle)
            throws BadLocationException {
        SimpleAttributeSet attrs = new SimpleAttributeSet(baseStyle);
        attrs.addAttribute(LINK_URL_ATTRIBUTE, url);
        doc.insertString(doc.getLength(), label, attrs);
    }

    private static boolean isSingleWebUrl(String text) {
        if (text == null) {
            return false;
        }
        String trimmed = text.trim();
        return MarkdownLinkSupport.isWebUrl(trimmed) && !trimmed.matches(".*\\s.*");
    }

    private static String trimTrailingUrlPunctuation(String url) {
        int end = url.length();
        while (end > 0) {
            char last = url.charAt(end - 1);
            if (last == '.' || last == ',' || last == ';' || last == ':' || last == '!' || last == '?') {
                end--;
            } else {
                break;
            }
        }
        return url.substring(0, end);
    }

    /** Named bundle of the inline styles used while scanning a line. */
    private static final class InlineStyles {
        final SimpleAttributeSet normal;
        final SimpleAttributeSet bold;
        final SimpleAttributeSet italic;
        final SimpleAttributeSet code;
        final SimpleAttributeSet link;

        InlineStyles(
            SimpleAttributeSet normal,
            SimpleAttributeSet bold,
            SimpleAttributeSet italic,
            SimpleAttributeSet code,
            SimpleAttributeSet link
        ) {
            this.normal = normal;
            this.bold = bold;
            this.italic = italic;
            this.code = code;
            this.link = link;
        }
    }
}
