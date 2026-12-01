package org.qainsights.jmeter.ai.gui;

import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.geom.Rectangle2D;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JPanel;
import javax.swing.JTextPane;
import javax.swing.text.BadLocationException;
import javax.swing.text.Style;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

final class WelcomePanel extends JPanel {

    private final String markdown;
    private final JPanel body = new JPanel();
    private final JTextPane content;
    private final QuietButton connectButton;
    private final WelcomeBenchmarkCard benchmarkCard;
    private final boolean compactSetup;

    WelcomePanel(String markdown, Font font) {
        this(markdown, font, null);
    }

    WelcomePanel(String markdown, Font font, Runnable connect) {
        this(markdown, font, connect, null);
    }

    WelcomePanel(String markdown, Font font, Runnable connect, Runnable openBenchmark) {
        super(new GridBagLayout());
        this.markdown = markdown == null ? "" : markdown;
        compactSetup = connect != null;
        benchmarkCard = openBenchmark == null ? null : new WelcomeBenchmarkCard(openBenchmark);
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_6, UiTokens.SPACE_4, UiTokens.SPACE_6, UiTokens.SPACE_4));

        body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
        body.setOpaque(false);

        content = new JTextPane();
        content.setEditable(false);
        content.setOpaque(false);
        content.setCaretColor(new Color(0, 0, 0, 0));
        content.setBorder(BorderFactory.createEmptyBorder());
        content.setAlignmentX(Component.LEFT_ALIGNMENT);
        content.putClientProperty("html.disable", Boolean.TRUE);
        content.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent event) {
                if (content.isDisplayable()) {
                    updateContentSize(content.getWidth());
                }
            }
        });
        applyFont(font);
        render();
        body.add(content);
        if (connect != null) {
            body.add(Box.createVerticalStrut(UiTokens.SPACE_3));
            connectButton = new QuietButton("Connect a provider", QuietButton.Kind.PRIMARY);
            connectButton.setAlignmentX(Component.LEFT_ALIGNMENT);
            connectButton.addActionListener(event -> connect.run());
            body.add(connectButton);
        } else {
            connectButton = null;
        }
        if (benchmarkCard != null) {
            body.add(Box.createVerticalStrut(UiTokens.SPACE_5));
            body.add(benchmarkCard);
        }

        GridBagConstraints constraints = new GridBagConstraints();
        constraints.gridx = 0;
        constraints.gridy = 0;
        constraints.weightx = 1;
        constraints.fill = GridBagConstraints.HORIZONTAL;
        constraints.anchor = GridBagConstraints.NORTHWEST;
        constraints.insets = new Insets(0, 0, 0, 0);
        add(body, constraints);
        updateContentSize(UiTokens.WELCOME_DEFAULT_WIDTH);
    }

    @Override
    public Dimension getPreferredSize() {
        int availableWidth = UiTokens.WELCOME_DEFAULT_WIDTH;
        if (getParent() != null && getParent().getWidth() > 0) {
            Insets parentInsets = getParent().getInsets();
            availableWidth = getParent().getWidth()
                    - getInsets().left - getInsets().right - parentInsets.left - parentInsets.right;
        }
        updateContentSize(availableWidth);
        return super.getPreferredSize();
    }

    @Override
    public Dimension getMaximumSize() {
        return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
    }

    String getMarkdown() {
        return markdown;
    }

    QuietButton connectButton() {
        return connectButton;
    }

    void applyFont(Font font) {
        if (font != null) {
            content.setFont(font);
            if (benchmarkCard != null) {
                benchmarkCard.applyFont(font);
            }
            revalidate();
        }
    }

    void applyTheme() {
        content.setForeground(ThemeColors.foreground());
        StyledDocument document = content.getStyledDocument();
        Style style = document.getStyle("default");
        if (style != null) {
            StyleConstants.setForeground(style, ThemeColors.foreground());
        }
        if (benchmarkCard != null) {
            benchmarkCard.applyTheme();
        }
        repaint();
    }

    private void updateContentSize(int width) {
        int resolvedWidth = Math.max(UiTokens.WELCOME_MIN_WIDTH, width);
        Insets contentInsets = content.getInsets();
        javax.swing.text.View rootView = content.getUI().getRootView(content);
        rootView.setSize(Math.max(1,
                resolvedWidth - contentInsets.left - contentInsets.right), Integer.MAX_VALUE);
        int measuredHeight = (int) Math.ceil(rootView.getPreferredSpan(javax.swing.text.View.Y_AXIS));
        try {
            javax.swing.text.Document document = content.getDocument();
            String text = document.getText(0, document.getLength());
            int lastTextOffset = text.length() - 1;
            while (lastTextOffset >= 0 && Character.isWhitespace(text.charAt(lastTextOffset))) {
                lastTextOffset--;
            }
            if (lastTextOffset >= 0) {
                Rectangle2D lastTextBounds = content.modelToView2D(lastTextOffset);
                if (lastTextBounds != null) {
                    measuredHeight = (int) Math.ceil(lastTextBounds.getMaxY() - contentInsets.top);
                }
            }
        } catch (BadLocationException e) {
            measuredHeight = (int) Math.ceil(
                    rootView.getPreferredSpan(javax.swing.text.View.Y_AXIS));
        }
        int measuredContentHeight = measuredHeight + contentInsets.top + contentInsets.bottom;
        int height = compactSetup || benchmarkCard != null
                ? Math.max(1, measuredContentHeight)
                : Math.max(UiTokens.WELCOME_MIN_HEIGHT, measuredContentHeight + UiTokens.SPACE_8);
        content.setPreferredSize(new Dimension(resolvedWidth, height));
        content.setMinimumSize(new Dimension(0, height));
        content.setMaximumSize(new Dimension(Integer.MAX_VALUE, height));
        if (benchmarkCard != null) {
            benchmarkCard.updateContentWidth(resolvedWidth);
        }
        ((BoxLayout) body.getLayout()).invalidateLayout(body);
    }

    private void render() {
        try {
            StyledDocument document = content.getStyledDocument();
            Style style = document.getStyle("default");
            if (style != null) {
                StyleConstants.setForeground(style, ThemeColors.foreground());
            }
            new MessageProcessor().appendMessage(document, markdown, null, true);
        } catch (BadLocationException e) {
            content.setText(markdown);
        }
    }
}
