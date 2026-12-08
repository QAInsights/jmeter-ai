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
import javax.accessibility.AccessibleAction;
import javax.accessibility.AccessibleContext;
import javax.accessibility.AccessibleRole;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.plaf.basic.BasicHTML;
import javax.swing.text.View;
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

    static final int SINGLE_COLUMN_THRESHOLD = 360;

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

    void updateContentWidth(int totalWidth) {
        int columns = totalWidth < SINGLE_COLUMN_THRESHOLD ? 1 : 2;
        if (getLayout() instanceof GridLayout grid && grid.getColumns() != columns) {
            grid.setColumns(columns);
        }
        int cardWidth = columns == 1
                ? Math.max(120, totalWidth)
                : Math.max(80, (totalWidth - UiTokens.SPACE_2) / 2);
        for (UseCaseCard card : cards) {
            card.updateContentWidth(cardWidth);
        }
        revalidate();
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
        private final JPanel copy;
        private final Runnable activate;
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

            copy = new JPanel();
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

            this.activate = () -> {
                if (onSelect != null) {
                    onSelect.accept(useCase);
                }
            };
            installMouseHandlers(this, this.activate);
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

        void updateContentWidth(int cardWidth) {
            int copyWidth = Math.max(40, cardWidth - getInsets().left - getInsets().right
                    - iconLabel.getPreferredSize().width - UiTokens.SPACE_2);
            wrap(titleLabel, copyWidth);
            wrap(descLabel, copyWidth);
            ((BoxLayout) copy.getLayout()).invalidateLayout(copy);
        }

        private static void wrap(JLabel label, int width) {
            View view = (View) label.getClientProperty(BasicHTML.propertyKey);
            if (view == null) {
                return;
            }
            view.setSize(width, 0);
            int height = (int) Math.ceil(view.getPreferredSpan(View.Y_AXIS));
            label.setPreferredSize(new Dimension(width, height));
            label.setMinimumSize(new Dimension(0, height));
            label.setMaximumSize(new Dimension(Integer.MAX_VALUE, height));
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
            updateDescriptionColor();
            repaint();
        }

        private void updateDescriptionColor() {
            descLabel.setForeground(ThemeColors.secondaryText(cardBg()));
        }

        private Color cardBg() {
            return hovered ? ThemeColors.hoverBackground() : ThemeColors.surface();
        }

        private void setHovered(boolean next) {
            if (hovered != next) {
                hovered = next;
                updateDescriptionColor();
                repaint();
            }
        }

        private void installMouseHandlers(Component target, Runnable activate) {
            MouseAdapter listener = new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent e) {
                    setHovered(true);
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    java.awt.Point pt = SwingUtilities.convertPoint(e.getComponent(), e.getPoint(), UseCaseCard.this);
                    setHovered(contains(pt));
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

        @Override
        public AccessibleContext getAccessibleContext() {
            if (accessibleContext == null) {
                accessibleContext = new AccessibleUseCaseCard();
            }
            return accessibleContext;
        }

        private final class AccessibleUseCaseCard extends AccessibleJPanel implements AccessibleAction {
            @Override
            public AccessibleRole getAccessibleRole() {
                return AccessibleRole.PUSH_BUTTON;
            }

            @Override
            public AccessibleAction getAccessibleAction() {
                return this;
            }

            @Override
            public int getAccessibleActionCount() {
                return 1;
            }

            @Override
            public String getAccessibleActionDescription(int i) {
                return i == 0 ? "Activate " + useCase.title() : null;
            }

            @Override
            public boolean doAccessibleAction(int i) {
                if (i == 0) {
                    activate.run();
                    return true;
                }
                return false;
            }
        }
    }
}
