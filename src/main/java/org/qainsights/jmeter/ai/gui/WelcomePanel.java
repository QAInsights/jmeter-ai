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
import org.qainsights.jmeter.ai.gui.ds.DsMessage;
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
    private final FirstRunWizardCard wizardCard;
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
        this(markdown, font, connect, cardSpecs, onCardClick, onUseCaseClick, null);
    }

    WelcomePanel(String markdown, Font font, Runnable connect,
                 List<WelcomeCardSpec> cardSpecs, Consumer<WelcomeCardSpec> onCardClick,
                 Consumer<WelcomeUseCaseGrid.UseCase> onUseCaseClick,
                 FirstRunWizardCard wizardCard) {
        super(new GridBagLayout());
        this.markdown = markdown == null ? "" : markdown;
        this.wizardCard = wizardCard;
        compactSetup = connect != null || wizardCard != null;
        if (cardSpecs != null && onCardClick != null) {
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
        heading = (!cards.isEmpty() || onUseCaseClick != null || wizardCard != null) && firstLine.startsWith("# ")
                ? new JLabel("<html>" + WelcomeCardSpec.escapeHtml(firstLine.substring(2)) + "</html>")
                : null;
        String contentMarkdown = computeContentMarkdown(firstLine);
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
        if (font != null) {
            content.setFont(font);
            content.getStyledDocument().putProperty("featherwand.baseFont", font);
        }
        render(contentMarkdown);

        if (wizardCard != null) {
            wizardCard.setAlignmentX(Component.LEFT_ALIGNMENT);
            body.add(wizardCard);
            if (!contentMarkdown.isBlank()) {
                body.add(Box.createVerticalStrut(UiTokens.SPACE_3));
                body.add(content);
            }
            connectButton = null;
            actionRow = null;
            useCaseGrid = null;
        } else {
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
                    howFreeWorks.addActionListener(event -> DsMessage.show(
                            this, "How Feather Wand Free works", WelcomeMessages.freeDetails()));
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
            } else {
                useCaseGrid = null;
            }
        }
        for (int i = 0; i < cards.size(); i++) {
            body.add(Box.createVerticalStrut(i == 0 ? UiTokens.SPACE_4 : UiTokens.SPACE_2));
            body.add(cards.get(i));
        }

        GridBagConstraints constraints = new GridBagConstraints();
        constraints.gridx = 0;
        constraints.gridy = 0;
        constraints.weightx = 1;
        constraints.fill = GridBagConstraints.HORIZONTAL;
        constraints.anchor = GridBagConstraints.NORTHWEST;
        constraints.insets = new Insets(0, 0, 0, 0);
        add(body, constraints);
        applyFont(font);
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

    FirstRunWizardCard wizardCard() {
        return wizardCard;
    }

    List<WelcomeLinkCard> linkCards() {
        return List.copyOf(cards);
    }

    void applyFont(Font font) {
        if (font != null) {
            Font previousBase = (Font) content.getStyledDocument().getProperty("featherwand.baseFont");
            // A detached welcome pane can still have Darklaf's old text delegate
            // after a live switch. Refresh it before sending font changes.
            if (content.getUI() != null && !content.getUI().getClass().getName().equals(
                    javax.swing.UIManager.get(content.getUIClassID()))) {
                content.updateUI();
            }
            content.setFont(font);
            content.getStyledDocument().putProperty("featherwand.baseFont", font);
            if (heading != null) {
                heading.setFont(UiTokens.title(font));
            }
            if (actionRow != null) {
                for (Component child : actionRow.getComponents()) {
                    if (child == connectButton) {
                        child.setFont(UiTokens.label(font));
                    } else if (child instanceof javax.swing.JButton button) {
                        button.setFont(UiTokens.caption(font));
                    }
                }
            }
            if (wizardCard != null) {
                wizardCard.applyFont(font);
            }
            if (useCaseGrid != null) {
                useCaseGrid.applyFont(font);
            }
            for (WelcomeLinkCard card : cards) {
                card.applyFont(font);
            }
            if (!font.equals(previousBase) && content.getStyledDocument().getLength() > 0) {
                render(contentMarkdown());
            }
            revalidate();
        }
    }

    private String contentMarkdown() {
        String firstLine = this.markdown.lines().findFirst().orElse("");
        return computeContentMarkdown(firstLine);
    }

    private String computeContentMarkdown(String firstLine) {
        if (wizardCard != null) {
            return WelcomeMessages.freeWelcome().equals(this.markdown)
                    ? org.qainsights.jmeter.ai.service.StarterAiService.PRIVACY_NOTICE
                    : "";
        }
        return heading == null ? this.markdown
                : this.markdown.substring(firstLine.length()).stripLeading();
    }

    void applyTheme() {
        content.setForeground(ThemeColors.foreground());
        if (heading != null) {
            heading.setForeground(ThemeColors.foreground());
        }
        if (wizardCard != null) {
            wizardCard.applyTheme();
        }
        if (useCaseGrid != null) {
            useCaseGrid.applyTheme();
        }
        StyledDocument document = content.getStyledDocument();
        Style style = document.getStyle("default");
        if (style != null) {
            StyleConstants.setForeground(style, ThemeColors.foreground());
        }
        render(contentMarkdown());
        for (WelcomeLinkCard card : cards) {
            card.applyTheme();
        }
        repaint();
    }

    private void updateContentSize(int width) {
        int resolvedWidth = Math.max(UiTokens.WELCOME_MIN_WIDTH, width);
        if (heading != null) {
            Object view = heading.getClientProperty(javax.swing.plaf.basic.BasicHTML.propertyKey);
            if (view instanceof javax.swing.text.View htmlView) {
                htmlView.setSize(resolvedWidth, Short.MAX_VALUE);
                int headingHeight = (int) Math.ceil(htmlView.getPreferredSpan(javax.swing.text.View.Y_AXIS));
                heading.setPreferredSize(new Dimension(resolvedWidth, headingHeight));
                heading.setMaximumSize(new Dimension(resolvedWidth, headingHeight));
            }
        }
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
        int height = compactSetup || !cards.isEmpty() || useCaseGrid != null || wizardCard != null
                ? Math.max(1, measuredContentHeight)
                : Math.max(UiTokens.WELCOME_MIN_HEIGHT, measuredContentHeight + UiTokens.SPACE_8);
        content.setPreferredSize(new Dimension(resolvedWidth, height));
        content.setMinimumSize(new Dimension(0, height));
        content.setMaximumSize(new Dimension(Integer.MAX_VALUE, height));
        for (WelcomeLinkCard card : cards) {
            card.updateContentWidth(resolvedWidth);
        }
        if (wizardCard != null) {
            wizardCard.updateContentWidth(resolvedWidth);
        }
        if (useCaseGrid != null) {
            useCaseGrid.updateContentWidth(resolvedWidth);
        }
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
            document.remove(0, document.getLength());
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
