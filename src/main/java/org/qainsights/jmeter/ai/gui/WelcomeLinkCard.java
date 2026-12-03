package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.Icon;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import javax.swing.plaf.basic.BasicHTML;
import javax.swing.text.View;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

final class WelcomeLinkCard extends JPanel {

    private final JLabel title;
    private final JLabel description;
    private final QuietButton link;
    private final JPanel copy = new JPanel();
    private final JLabel icon;

    WelcomeLinkCard(Icon badge, String titleText, String descriptionText,
                    String linkText, Runnable open) {
        super(new BorderLayout(UiTokens.SPACE_3, 0));
        title = new JLabel("<html>" + WelcomeCardSpec.escapeHtml(titleText) + "</html>");
        description = new JLabel("<html>" + WelcomeCardSpec.escapeHtml(descriptionText) + "</html>");
        link = new QuietButton("");
        link.putClientProperty("html.disable", Boolean.TRUE);
        link.setText(linkText);
        icon = new JLabel(badge, SwingConstants.CENTER) {
            @Override
            protected void paintComponent(Graphics graphics) {
                paintSurface(graphics, getWidth(), getHeight(), true);
                super.paintComponent(graphics);
            }
        };
        setOpaque(false);
        setAlignmentX(Component.LEFT_ALIGNMENT);
        setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_4, UiTokens.SPACE_4, UiTokens.SPACE_3, UiTokens.SPACE_4));

        JPanel badgeColumn = new JPanel(new BorderLayout());
        badgeColumn.setOpaque(false);
        icon.setPreferredSize(new Dimension(UiTokens.ICON_BUTTON_SIZE, UiTokens.ICON_BUTTON_SIZE));
        badgeColumn.add(icon, BorderLayout.NORTH);
        add(badgeColumn, BorderLayout.WEST);

        copy.setLayout(new BoxLayout(copy, BoxLayout.Y_AXIS));
        copy.setOpaque(false);
        title.setAlignmentX(Component.LEFT_ALIGNMENT);
        description.setAlignmentX(Component.LEFT_ALIGNMENT);
        link.setAlignmentX(Component.LEFT_ALIGNMENT);
        copy.add(title);
        copy.add(Box.createVerticalStrut(UiTokens.SPACE_2));
        copy.add(description);
        copy.add(Box.createVerticalStrut(UiTokens.SPACE_1));
        link.setHorizontalTextPosition(SwingConstants.LEADING);
        link.setIcon(ActionIcons.externalLink(10));
        link.addActionListener(event -> open.run());
        copy.add(link);
        add(copy, BorderLayout.CENTER);
        applyTheme();
    }

    void applyFont(Font font) {
        title.setFont(UiTokens.heading(font));
        description.setFont(UiTokens.body(font));
        sizeLink();
    }

    void applyTheme() {
        title.setForeground(ThemeColors.foreground());
        description.setForeground(ThemeColors.secondaryText(cardBackground()));
        icon.setForeground(ThemeColors.info());
        link.setForeground(ThemeColors.info());
        link.setBorder(BorderFactory.createEmptyBorder(0, 1, 0, UiTokens.SPACE_1));
        sizeLink();
        repaint();
    }

    private void sizeLink() {
        link.setFont(UiTokens.label(description.getFont()));
        Dimension size = link.getPreferredSize();
        link.setMinimumSize(new Dimension(0, size.height));
        link.setMaximumSize(size);
    }

    void updateContentWidth(int width) {
        int copyWidth = Math.max(1, width - getInsets().left - getInsets().right
                - UiTokens.ICON_BUTTON_SIZE - UiTokens.SPACE_3);
        wrap(title, copyWidth);
        wrap(description, copyWidth);
        // BoxLayout caches child measurements even before the card is displayable.
        ((BoxLayout) copy.getLayout()).invalidateLayout(copy);
    }

    private static void wrap(JLabel label, int width) {
        View view = (View) label.getClientProperty(BasicHTML.propertyKey);
        view.setSize(width, 0);
        int height = (int) Math.ceil(view.getPreferredSpan(View.Y_AXIS));
        label.setPreferredSize(new Dimension(width, height));
        label.setMinimumSize(new Dimension(0, height));
        label.setMaximumSize(new Dimension(Integer.MAX_VALUE, height));
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        paintSurface(graphics, getWidth(), getHeight(), false);
    }

    private static Color cardBackground() {
        return ThemeColors.blend(ThemeColors.accent(), ThemeColors.canvas(), 0.04f);
    }

    private static void paintSurface(Graphics graphics, int width, int height, boolean badge) {
        Graphics2D g2 = (Graphics2D) graphics.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int arc = UiTokens.RADIUS_SMALL * 2;
            g2.setColor(badge ? ThemeColors.accentSoft() : cardBackground());
            g2.fillRoundRect(0, 0, width, height, arc, arc);
            if (!badge) {
                g2.setColor(ThemeColors.separator());
                g2.drawRoundRect(0, 0, width - 1, height - 1, arc, arc);
            }
        } finally {
            g2.dispose();
        }
    }
}
