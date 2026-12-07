package org.qainsights.jmeter.ai.gui;

import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextPane;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultCaret;
import javax.swing.text.Position;
import javax.swing.text.Style;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

final class WelcomePanel extends JPanel {

    private final String markdown;
    private final JPanel body = new JPanel();
    private final JTextPane content;
    private final JLabel heading;
    private final QuietButton connectButton;
    private final JPanel actionRow;
    private final WelcomeUseCaseGrid useCaseGrid;
    private final JPanel promoFooter;
    private final List<WelcomeLinkCard> cards = new ArrayList<>();
    private final boolean compactSetup;

    WelcomePanel(String markdown, Font font) {
        this(markdown, font, null, List.of(), null);
    }

    WelcomePanel(String markdown, Font font, Runnable connect) {
        this(markdown, font, connect, List.of(), null);
    }

    WelcomePanel(String markdown, Font font, Runnable connect, Runnable openBenchmark) {
        this(markdown, font, connect, openBenchmark, null);
    }

    WelcomePanel(String markdown, Font font, Runnable connect, Runnable openBenchmark,
                 Runnable openFeedback) {
        this(markdown, font, connect, legacySpecs(openBenchmark, openFeedback),
                card -> {
                    if ("p95_bench".equals(card.id()) && openBenchmark != null) {
                        openBenchmark.run();
                    } else if ("feedback".equals(card.id()) && openFeedback != null) {
                        openFeedback.run();
                    }
                });
    }

    WelcomePanel(String markdown, Font font, Runnable connect,
                 List<WelcomeCardSpec> cardSpecs, Consumer<WelcomeCardSpec> onCardClick) {
        this(markdown, font, connect, cardSpecs, onCardClick, null);
    }

    WelcomePanel(String markdown, Font font, Runnable connect,
                 List<WelcomeCardSpec> cardSpecs, Consumer<WelcomeCardSpec> onCardClick,
                 Consumer<WelcomeUseCaseGrid.UseCase> onUseCaseClick) {
        super(new GridBagLayout());
        this.markdown = markdown == null ? "" : markdown;
        compactSetup = connect != null;
        boolean hasPromos = cardSpecs != null && !cardSpecs.isEmpty() && onCardClick != null;
        if (hasPromos && onUseCaseClick == null) {
            for (WelcomeCardSpec spec : cardSpecs) {
                cards.add(new WelcomeLinkCard(
                        ActionIcons.welcomeIcon(spec.icon(), 18),
                        spec.title(), spec.description(), spec.action().label(),
                        () -> onCardClick.accept(spec)));
            }
        }
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_6, UiTokens.SPACE_4, UiTokens.SPACE_6, UiTokens.SPACE_4));

        body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
        body.setOpaque(false);

        String firstLine = this.markdown.lines().findFirst().orElse("");
        heading = (!cards.isEmpty() || onUseCaseClick != null) && firstLine.startsWith("# ")
                ? new JLabel(firstLine.substring(2)) : null;
        String contentMarkdown = heading == null ? this.markdown
                : this.markdown.substring(firstLine.length()).stripLeading();
        if (heading != null) {
            heading.setForeground(ThemeColors.foreground());
            heading.setAlignmentX(Component.LEFT_ALIGNMENT);
            body.add(heading);
            body.add(Box.createVerticalStrut(UiTokens.SPACE_3));
        }

        content = MarkdownLinkSupport.createPane();
        content.setEditable(false);
        content.setOpaque(false);
        content.setCaretColor(new Color(0, 0, 0, 0));
        if (content.getCaret() instanceof DefaultCaret caret) {
            caret.setUpdatePolicy(DefaultCaret.NEVER_UPDATE);
        }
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
        render(contentMarkdown);
        body.add(content);
        if (connect != null) {
            body.add(Box.createVerticalStrut(UiTokens.SPACE_3));
            actionRow = new JPanel(new WrapLayout(
                    java.awt.FlowLayout.LEFT, UiTokens.SPACE_2, 0));
            actionRow.setOpaque(false);
            actionRow.setAlignmentX(Component.LEFT_ALIGNMENT);
            connectButton = new QuietButton("Connect a provider", QuietButton.Kind.PRIMARY);
            connectButton.addActionListener(event -> connect.run());
            actionRow.add(connectButton);
            if (WelcomeMessages.freeWelcome().equals(this.markdown)) {
                QuietButton howFreeWorks = new QuietButton("How Free works", QuietButton.Kind.GHOST).compact();
                howFreeWorks.addActionListener(event -> javax.swing.JOptionPane.showMessageDialog(
                        this, WelcomeMessages.freeDetails(),
                        "How Feather Wand Free works",
                        javax.swing.JOptionPane.INFORMATION_MESSAGE));
                actionRow.add(howFreeWorks);
            }
            body.add(actionRow);
        } else {
            connectButton = null;
            actionRow = null;
        }
        if (onUseCaseClick != null) {
            body.add(Box.createVerticalStrut(UiTokens.SPACE_4));
            useCaseGrid = new WelcomeUseCaseGrid(font, onUseCaseClick);
            body.add(useCaseGrid);
            if (hasPromos) {
                body.add(Box.createVerticalStrut(UiTokens.SPACE_5));
                promoFooter = buildPromoFooter(cardSpecs, onCardClick, font);
                body.add(promoFooter);
            } else {
                promoFooter = null;
            }
        } else {
            useCaseGrid = null;
            promoFooter = null;
            for (int i = 0; i < cards.size(); i++) {
                body.add(Box.createVerticalStrut(i == 0 ? UiTokens.SPACE_5 : UiTokens.SPACE_3));
                body.add(cards.get(i));
            }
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

    WelcomeUseCaseGrid useCaseGrid() {
        return useCaseGrid;
    }

    JPanel promoFooter() {
        return promoFooter;
    }

    private static JPanel buildPromoFooter(
            List<WelcomeCardSpec> cardSpecs, Consumer<WelcomeCardSpec> onCardClick, Font font) {
        JPanel footer = new JPanel(new WrapLayout(java.awt.FlowLayout.LEFT, UiTokens.SPACE_2, UiTokens.SPACE_2));
        footer.setOpaque(false);
        footer.setAlignmentX(Component.LEFT_ALIGNMENT);
        footer.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, ThemeColors.separator()),
                BorderFactory.createEmptyBorder(UiTokens.SPACE_3, 0, 0, 0)));
        for (WelcomeCardSpec spec : cardSpecs) {
            QuietButton card = new QuietButton("", QuietButton.Kind.OUTLINED).compact();
            card.putClientProperty("html.disable", Boolean.TRUE);
            card.setText(spec.title() + " \u00B7 " + spec.action().label());
            card.setIcon(ActionIcons.welcomeIcon(spec.icon(), 14));
            card.setIconTextGap(UiTokens.SPACE_2);
            card.setToolTipText("<html>"
                    + WelcomeCardSpec.escapeHtml(spec.title() + " \u2014 " + spec.description())
                    + "</html>");
            if (font != null) {
                card.setFont(UiTokens.caption(font));
            }
            card.setForeground(ThemeColors.foreground());
            card.addActionListener(event -> onCardClick.accept(spec));
            footer.add(card);
        }
        return footer;
    }

    void applyFont(Font font) {
        if (font != null) {
            content.setFont(font);
            if (heading != null) {
                heading.setFont(UiTokens.title(font));
            }
            if (useCaseGrid != null) {
                useCaseGrid.applyFont(font);
            }
            if (promoFooter != null) {
                Font caption = UiTokens.caption(font);
                for (Component c : promoFooter.getComponents()) {
                    c.setFont(caption);
                }
            }
            for (WelcomeLinkCard card : cards) {
                card.applyFont(font);
            }
            revalidate();
        }
    }

    void applyTheme() {
        content.setForeground(ThemeColors.foreground());
        if (heading != null) {
            heading.setForeground(ThemeColors.foreground());
        }
        if (useCaseGrid != null) {
            useCaseGrid.applyTheme();
        }
        if (promoFooter != null) {
            promoFooter.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(1, 0, 0, 0, ThemeColors.separator()),
                    BorderFactory.createEmptyBorder(UiTokens.SPACE_3, 0, 0, 0)));
            for (Component c : promoFooter.getComponents()) {
                c.setForeground(ThemeColors.foreground());
            }
        }
        StyledDocument document = content.getStyledDocument();
        Style style = document.getStyle("default");
        if (style != null) {
            StyleConstants.setForeground(style, ThemeColors.foreground());
        }
        for (WelcomeLinkCard card : cards) {
            card.applyTheme();
        }
        repaint();
    }

    private void updateContentSize(int width) {
        int resolvedWidth = Math.max(UiTokens.WELCOME_MIN_WIDTH, width);
        updateActionRowSize(Math.max(1, width));
        Insets contentInsets = content.getInsets();
        javax.swing.text.View rootView = content.getUI().getRootView(content);
        int textWidth = Math.max(1, resolvedWidth - contentInsets.left - contentInsets.right);
        rootView.setSize(textWidth, Integer.MAX_VALUE);
        int measuredHeight = (int) Math.ceil(rootView.getPreferredSpan(javax.swing.text.View.Y_AXIS));
        try {
            javax.swing.text.Document document = content.getDocument();
            String text = document.getText(0, document.getLength());
            int lastTextOffset = text.length() - 1;
            while (lastTextOffset >= 0 && Character.isWhitespace(text.charAt(lastTextOffset))) {
                lastTextOffset--;
            }
            if (lastTextOffset >= 0) {
                var lastTextShape = rootView.modelToView(lastTextOffset,
                        new Rectangle(0, 0, textWidth, measuredHeight), Position.Bias.Forward);
                Rectangle2D lastTextBounds = lastTextShape == null ? null : lastTextShape.getBounds2D();
                if (lastTextBounds != null) {
                    measuredHeight = (int) Math.ceil(lastTextBounds.getMaxY());
                }
            }
        } catch (BadLocationException e) {
            measuredHeight = (int) Math.ceil(
                    rootView.getPreferredSpan(javax.swing.text.View.Y_AXIS));
        }
        int measuredContentHeight = measuredHeight + contentInsets.top + contentInsets.bottom;
        int height = compactSetup || !cards.isEmpty() || useCaseGrid != null
                ? Math.max(1, measuredContentHeight)
                : Math.max(UiTokens.WELCOME_MIN_HEIGHT, measuredContentHeight + UiTokens.SPACE_8);
        content.setPreferredSize(new Dimension(resolvedWidth, height));
        content.setMinimumSize(new Dimension(0, height));
        content.setMaximumSize(new Dimension(Integer.MAX_VALUE, height));
        for (WelcomeLinkCard card : cards) {
            card.updateContentWidth(resolvedWidth);
        }
        if (useCaseGrid != null) {
            useCaseGrid.updateContentWidth(resolvedWidth);
        }
        updateWrapPanelSize(promoFooter, Math.max(1, width));
        ((BoxLayout) body.getLayout()).invalidateLayout(body);
    }

    private void updateActionRowSize(int width) {
        updateWrapPanelSize(actionRow, width);
    }

    private static void updateWrapPanelSize(JPanel panel, int width) {
        if (panel == null || !(panel.getLayout() instanceof WrapLayout layout)) {
            return;
        }
        Dimension preferred = layout.preferredLayoutSizeForWidth(panel, width);
        Dimension minimum = layout.minimumLayoutSize(panel);
        minimum.height = preferred.height;
        panel.setPreferredSize(preferred);
        panel.setMinimumSize(minimum);
        panel.setMaximumSize(new Dimension(Integer.MAX_VALUE, preferred.height));
    }

    private static List<WelcomeCardSpec> legacySpecs(Runnable openBenchmark, Runnable openFeedback) {
        List<WelcomeCardSpec> defaults = WelcomeCardSpec.defaults();
        List<WelcomeCardSpec> selected = new ArrayList<>();
        if (openBenchmark != null && !defaults.isEmpty()) {
            selected.add(defaults.get(0));
        }
        if (openFeedback != null && defaults.size() > 1) {
            selected.add(defaults.get(1));
        }
        return selected;
    }

    private void render(String contentMarkdown) {
        try {
            StyledDocument document = content.getStyledDocument();
            Style style = document.getStyle("default");
            if (style != null) {
                StyleConstants.setForeground(style, ThemeColors.foreground());
            }
            new MessageProcessor().appendMessage(document, contentMarkdown, null, true);
        } catch (BadLocationException e) {
            content.setText(contentMarkdown);
        }
    }
}
