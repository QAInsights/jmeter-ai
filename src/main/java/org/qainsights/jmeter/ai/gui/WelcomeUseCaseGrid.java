package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.RenderingHints;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/**
 * Centered 2x2 grid of primary use-case cards shown in the empty state so new
 * users see immediate product value before anything else.
 */
final class WelcomeUseCaseGrid extends JPanel {

    record UseCase(String id, String iconName, String title, String description, String prompt) {
    }

    static final List<UseCase> DEFAULT_USE_CASES = List.of(
            new UseCase(
                    "build_url", "globe",
                    "Build a load test from a URL",
                    "Generate a ready-to-run plan from any endpoint",
                    "Build a JMeter load test for https://example.com with 20 users and assertions"),
            new UseCase(
                    "record_flow", "workflow",
                    "Record a browser flow",
                    "Capture a real user journey into HTTP samplers",
                    "Help me record a browser flow into a JMeter test plan"),
            new UseCase(
                    "review_plan", "circlecheck",
                    "Review my plan",
                    "Find bottlenecks, missing assertions, and issues",
                    "@testplan Review my test plan and highlight the top issues to fix"),
            new UseCase(
                    "design_workload", "chartcolumn",
                    "Design a workload",
                    "Calculate threads, ramp-up, and pacing for an SLA",
                    "@load 100 rps for 10 minutes with 2 min ramp-up"));

    private final List<UseCaseCard> cards = new ArrayList<>();

    WelcomeUseCaseGrid(Font font, Consumer<UseCase> onSelect) {
        this(DEFAULT_USE_CASES, font, onSelect);
    }

    WelcomeUseCaseGrid(List<UseCase> useCases, Font font, Consumer<UseCase> onSelect) {
        super(new GridLayout(0, 2, UiTokens.SPACE_2, UiTokens.SPACE_2));
        setOpaque(false);
        setAlignmentX(Component.LEFT_ALIGNMENT);
        for (UseCase useCase : useCases) {
            UseCaseCard card = new UseCaseCard(useCase, font, onSelect);
            cards.add(card);
            add(card);
        }
    }

    void applyFont(Font font) {
        for (UseCaseCard card : cards) {
            card.applyFont(font);
        }
        revalidate();
    }

    void applyTheme() {
        for (UseCaseCard card : cards) {
            card.applyTheme();
        }
        repaint();
    }

    List<UseCaseCard> cards() {
        return List.copyOf(cards);
    }

    static final class UseCaseCard extends JPanel {
        private final UseCase useCase;
        private final JLabel iconLabel;
        private final JLabel titleLabel;
        private final JLabel descLabel;
        private boolean hovered;

        UseCaseCard(UseCase useCase, Font font, Consumer<UseCase> onSelect) {
            super(new BorderLayout(UiTokens.SPACE_2, 0));
            this.useCase = useCase;
            setOpaque(false);
            setFocusable(true);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setBorder(BorderFactory.createEmptyBorder(
                    UiTokens.SPACE_3, UiTokens.SPACE_3, UiTokens.SPACE_3, UiTokens.SPACE_3));

            iconLabel = new JLabel(
                    BrandLogo.actionIcon(useCase.iconName(), 16, ThemeColors.foreground()),
                    SwingConstants.CENTER);
            iconLabel.setPreferredSize(new Dimension(28, 28));
            JPanel iconSlot = new JPanel(new BorderLayout());
            iconSlot.setOpaque(false);
            iconSlot.add(iconLabel, BorderLayout.NORTH);
            add(iconSlot, BorderLayout.WEST);

            JPanel copy = new JPanel();
            copy.setLayout(new BoxLayout(copy, BoxLayout.Y_AXIS));
            copy.setOpaque(false);
            titleLabel = new JLabel("<html>" + WelcomeCardSpec.escapeHtml(useCase.title()) + "</html>");
            titleLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
            descLabel = new JLabel("<html>" + WelcomeCardSpec.escapeHtml(useCase.description()) + "</html>");
            descLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
            copy.add(titleLabel);
            copy.add(Box.createVerticalStrut(UiTokens.SPACE_1));
            copy.add(descLabel);
            add(copy, BorderLayout.CENTER);

            getAccessibleContext().setAccessibleName(useCase.title());
            getAccessibleContext().setAccessibleDescription(useCase.description());

            Runnable activate = () -> {
                if (onSelect != null) {
                    onSelect.accept(useCase);
                }
            };
            installMouseHandlers(this, activate);
            addKeyListener(new KeyAdapter() {
                @Override
                public void keyPressed(KeyEvent event) {
                    if (event.getKeyCode() == KeyEvent.VK_ENTER || event.getKeyCode() == KeyEvent.VK_SPACE) {
                        activate.run();
                    }
                }
            });
            addFocusListener(new java.awt.event.FocusAdapter() {
                @Override
                public void focusGained(java.awt.event.FocusEvent e) {
                    repaint();
                }

                @Override
                public void focusLost(java.awt.event.FocusEvent e) {
                    repaint();
                }
            });
            applyFont(font);
            applyTheme();
        }

        UseCase useCase() {
            return useCase;
        }

        void applyFont(Font font) {
            if (font != null) {
                titleLabel.setFont(UiTokens.label(font));
                descLabel.setFont(UiTokens.caption(font));
            }
        }

        void applyTheme() {
            iconLabel.setIcon(BrandLogo.actionIcon(useCase.iconName(), 16, ThemeColors.foreground()));
            titleLabel.setForeground(ThemeColors.foreground());
            descLabel.setForeground(ThemeColors.secondaryText(cardBg()));
            repaint();
        }

        private Color cardBg() {
            return hovered ? ThemeColors.hoverBackground() : ThemeColors.surface();
        }

        private void installMouseHandlers(Component target, Runnable activate) {
            MouseAdapter listener = new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent e) {
                    hovered = true;
                    repaint();
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    java.awt.Point pt = SwingUtilities.convertPoint(e.getComponent(), e.getPoint(), UseCaseCard.this);
                    hovered = contains(pt);
                    repaint();
                }

                @Override
                public void mouseClicked(MouseEvent e) {
                    if (SwingUtilities.isLeftMouseButton(e)) {
                        activate.run();
                    }
                }
            };
            target.addMouseListener(listener);
            if (target instanceof java.awt.Container container) {
                for (Component child : container.getComponents()) {
                    installMouseHandlers(child, activate);
                }
            }
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g2 = (Graphics2D) graphics.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                int arc = UiTokens.RADIUS_MEDIUM * 2;
                g2.setColor(cardBg());
                g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
                g2.setColor(isFocusOwner() ? ThemeColors.focusRing() : ThemeColors.separator());
                g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
            } finally {
                g2.dispose();
            }
            super.paintComponent(graphics);
        }
    }
}
