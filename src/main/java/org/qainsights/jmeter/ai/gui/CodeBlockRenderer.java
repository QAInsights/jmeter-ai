package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Font;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.Timer;
import javax.swing.UIManager;
import javax.swing.text.BadLocationException;
import javax.swing.text.Caret;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/**
 * Renders a fenced code block as an embedded panel inside the chat transcript:
 * a slim header bar (language label + Copy button) above the monospaced code,
 * wrapped in a subtle theme-aware rounded border.
 * <p>
 * Extracted from {@link MessageProcessor} to keep both classes focused (and
 * within the project's file line limit). The component hierarchy
 * (codePanel > headerPanel > "Copy" JButton) is intentionally preserved - the
 * existing copy-behavior tests navigate it directly.
 */
final class CodeBlockRenderer {

    private CodeBlockRenderer() {
    }

    /**
     * Inserts a styled code block panel at the end of the document.
     *
     * @param doc      the transcript document
     * @param code     the code to render (leading/trailing blank lines trimmed)
     * @param language the fence language label, may be empty
     */
    static void render(StyledDocument doc, String code, String language)
        throws BadLocationException {
        Color codeBg = ThemeColors.codeBackground();

        JPanel codePanel = new JPanel(new BorderLayout()) {
            @Override
            protected void paintComponent(java.awt.Graphics g) {
                java.awt.Graphics2D g2 = (java.awt.Graphics2D) g.create();
                try {
                    g2.setRenderingHint(
                            java.awt.RenderingHints.KEY_ANTIALIASING,
                            java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
                    int arc = UiTokens.RADIUS_MEDIUM * 2;
                    int w = getWidth() - 1;
                    int h = getHeight() - 1;
                    if (w > 0 && h > 0) {
                        g2.setColor(getBackground());
                        g2.fillRoundRect(0, 0, w, h, arc, arc);
                        g2.setColor(ThemeColors.separator());
                        g2.drawRoundRect(0, 0, w, h, arc, arc);
                    }
                } finally {
                    g2.dispose();
                }
                super.paintComponent(g);
            }
        };
        codePanel.setOpaque(false);
        codePanel.setBackground(codeBg);
        codePanel.setBorder(BorderFactory.createEmptyBorder(1, 1, 1, 1));

        codePanel.add(createHeader(code, language, codeBg), BorderLayout.NORTH);
        codePanel.add(createCodeArea(doc, code, codeBg), BorderLayout.CENTER);

        // Insert the code panel into the document
        SimpleAttributeSet panelStyle = new SimpleAttributeSet();
        StyleConstants.setComponent(panelStyle, codePanel);
        doc.insertString(doc.getLength(), " ", panelStyle);

        // Add extra spacing after the code block
        SimpleAttributeSet spacer = new SimpleAttributeSet();
        StyleConstants.setFontFamily(spacer, "Monospaced");
        doc.insertString(doc.getLength(), "\n", spacer);
    }

    /** Header bar: language label on the left, Copy button on the right. */
    private static JPanel createHeader(String code, String language, Color codeBg) {
        JPanel headerPanel = new JPanel(new BorderLayout());
        headerPanel.setOpaque(false);
        headerPanel.setBackground(codeBg);
        headerPanel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, ThemeColors.separator()),
                BorderFactory.createEmptyBorder(
                        UiTokens.SPACE_1, UiTokens.SPACE_3,
                        UiTokens.SPACE_1, UiTokens.SPACE_2)));

        JLabel languageLabel = new JLabel(
            language.isEmpty() ? "code" : language.toLowerCase()
        );
        languageLabel.setFont(UiTokens.caption(languageLabel.getFont()));
        languageLabel.setForeground(ThemeColors.secondaryText(codeBg));
        headerPanel.add(languageLabel, BorderLayout.WEST);

        JButton copyButton = new QuietButton("Copy").compact();
        copyButton.setIcon(ActionIcons.copy(12));
        copyButton.setIconTextGap(UiTokens.SPACE_1);
        copyButton.setToolTipText("Copy code to clipboard");
        copyButton.setFont(UiTokens.caption(copyButton.getFont()));
        copyButton.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        copyButton.setText("Copied \u2713");
        java.awt.Dimension copiedSize = copyButton.getPreferredSize();
        copyButton.setText("Copy");
        copyButton.setPreferredSize(new java.awt.Dimension(
                Math.max(copyButton.getPreferredSize().width, copiedSize.width),
                Math.max(copyButton.getPreferredSize().height, copiedSize.height)));
        Timer resetTimer = new Timer(2000, event -> copyButton.setText("Copy"));
        resetTimer.setRepeats(false);
        copyButton.addActionListener(
            new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    // Copy code to clipboard
                    java.awt.Toolkit.getDefaultToolkit()
                        .getSystemClipboard()
                        .setContents(
                            new java.awt.datatransfer.StringSelection(code),
                            null
                        );

                    // Provide visual feedback
                    copyButton.setText("Copied \u2713");
                    resetTimer.restart();
                }
            }
        );

        headerPanel.add(copyButton, BorderLayout.EAST);
        return headerPanel;
    }

    /** Read-only monospaced code body sized to the current UI font. */
    private static Component createCodeArea(StyledDocument doc, String code, Color codeBg) {
        JTextArea codeArea = new CodeTextArea(code.trim()); // Trim to remove extra lines
        Object baseProp = doc.getProperty("featherwand.baseFont");
        Font base = baseProp instanceof Font f ? f : UIManager.getFont("TextField.font");
        float size = base != null ? Math.max(10f, base.getSize2D() - (baseProp instanceof Font ? 1f : 0f)) : 12f;
        codeArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, Math.round(size)));
        codeArea.setEditable(false);
        codeArea.setLineWrap(true);
        codeArea.setWrapStyleWord(false);
        codeArea.setOpaque(false);
        codeArea.setCaretColor(new Color(0, 0, 0, 0));
        codeArea.setBackground(codeBg);
        codeArea.setForeground(ThemeColors.themeColor("TextArea.foreground", ThemeColors.foreground()));
        codeArea.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_2, UiTokens.SPACE_3,
                UiTokens.SPACE_2, UiTokens.SPACE_3));
        var scroll = new HorizontalBlockScrollPane(codeArea);
        scroll.setHorizontalScrollBarPolicy(javax.swing.ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.setBackground(codeBg);
        scroll.getViewport().setBackground(codeBg);
        return scroll;
    }

    private static final class CodeTextArea extends JTextArea {
        private CodeTextArea(String code) {
            super(code);
        }

        @Override
        public void updateUI() {
            Caret caret = getCaret();
            int dot = caret == null ? 0 : caret.getDot();
            int mark = caret == null ? 0 : caret.getMark();
            boolean selectionVisible = caret != null && caret.isSelectionVisible();
            super.updateUI();
            if (caret != null && getCaret() != null) {
                getCaret().setDot(mark);
                getCaret().moveDot(dot);
                getCaret().setSelectionVisible(selectionVisible);
            }
        }
    }
}
