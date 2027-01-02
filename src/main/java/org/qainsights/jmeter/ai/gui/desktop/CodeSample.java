package org.qainsights.jmeter.ai.gui.desktop;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import javax.swing.BorderFactory;
import javax.swing.JPanel;
import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.fife.ui.rsyntaxtextarea.SyntaxConstants;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiElevation;

import static org.qainsights.jmeter.ai.gui.theme.UiTokens.*;

/**
 * A short JSR223 script in the editor font. It is a real code editor styled by {@link NativeEditors},
 * so the font, size, zoom and syntax colors match what a JSR223 element shows.
 */
final class CodeSample extends JPanel {
    /** Short lines that fit at the largest size. The comment holds the characters that fonts make look alike. */
    static final String GROOVY = """
            // Look-alikes: 0O 1lI
            def id = vars.get("orderId")
            if (id == null) {
                log.warn("No order ID")
            }""";
    private static final int LONGEST_LINE = GROOVY.lines().mapToInt(String::length).max().orElseThrow();

    private final RSyntaxTextArea code = new RSyntaxTextArea(GROOVY) {
        /** Display only. The mouse passes through, so there is no text cursor, selection or edit menu. */
        @Override public boolean contains(int x, int y) {
            return false;
        }
    };

    CodeSample() {
        super(new BorderLayout());
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(SPACE_2, SPACE_3, SPACE_2, SPACE_3));
        code.setSyntaxEditingStyle(SyntaxConstants.SYNTAX_STYLE_GROOVY);
        code.setEditable(false);
        code.setFocusable(false);
        code.setHighlightCurrentLine(false);
        // Off the closing brace, so no bracket is highlighted. Leave bracket matching on: turning it
        // off keeps the editor's highlight timer from stopping, even after the dialog closes.
        code.setCaretPosition(0);
        code.setOpaque(false);
        // Not null, or each look and feel change adds a margin.
        code.setBorder(BorderFactory.createEmptyBorder());
        code.getAccessibleContext().setAccessibleName("Editor font preview");
        add(code);
    }

    void preview(Appearance style) {
        NativeEditors.styleCode(code, style);
        code.getAccessibleContext().setAccessibleDescription(
                "Groovy sample in " + style.editorFamily() + ", size " + style.editorSize());
        // Reserve the width of the largest size, so the dialog doesn't move under the size arrows.
        var largest = style.codeFont().deriveFont((float) style.scale(Appearance.MAX_EDITOR_SIZE));
        int width = code.getFontMetrics(largest).charWidth('m') * LONGEST_LINE;
        showLines(width, code.getLineCount());
        repaint();
    }

    /** Drop whole lines from the end until the sample is at least this much shorter. {@link #preview} brings them back. */
    void shorten(int pixels) {
        Dimension size = code.getPreferredSize();
        int lines = Math.max(0, size.height - pixels) / code.getLineHeight();
        showLines(size.width, lines);
    }

    private void showLines(int width, int lines) {
        var size = new Dimension(width, lines * code.getLineHeight());
        code.setPreferredSize(size);
        // A text area's own minimum is its whole text, which would keep the dropped lines.
        code.setMinimumSize(size);
        setVisible(lines > 0);
        revalidate();
    }

    @Override protected void paintComponent(Graphics graphics) {
        UiElevation.paintSurface((Graphics2D) graphics, getWidth(), getHeight(), RADIUS_SMALL,
                ThemeColors.codeBackground(), ThemeColors.border());
    }
}
