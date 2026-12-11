package org.qainsights.jmeter.ai.gui.ds;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.LayoutManager;
import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.UIManager;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiElevation;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/**
 * Shared card and section surface for Feather Wand panels, dialogs, and transcript cards.
 * <p>
 * Uses {@link UiElevation#paintSurface} for crisp 1px HiDPI borders without
 * nested boxes, and re-applies colors and fonts dynamically on {@link #updateUI()}.
 */
public class DsCard extends JPanel {

    public enum Variant {
        FLAT,
        SUBTLE,
        ELEVATED,
        INFO,
        SUCCESS,
        WARNING,
        ERROR
    }

    private Variant variant;
    private int radius = UiTokens.RADIUS_MEDIUM;
    private final JPanel header = new JPanel(new BorderLayout(UiTokens.SPACE_2, 0));
    private final JLabel titleLabel = new JLabel();
    private final JLabel captionLabel = new JLabel();
    private final JPanel body = new JPanel(new BorderLayout());
    private final JPanel footer = new JPanel(new BorderLayout());
    private Component headerTrailing;

    public DsCard() {
        this(Variant.SUBTLE, null, null);
    }

    public DsCard(Variant variant) {
        this(variant, null, null);
    }

    public DsCard(String title) {
        this(Variant.SUBTLE, title, null);
    }

    public DsCard(Variant variant, String title, String caption) {
        super(new BorderLayout(0, UiTokens.SPACE_2));
        this.variant = variant == null ? Variant.SUBTLE : variant;
        setOpaque(false);
        setAlignmentX(Component.LEFT_ALIGNMENT);
        setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_3, UiTokens.SPACE_4, UiTokens.SPACE_3, UiTokens.SPACE_4));

        header.setOpaque(false);
        header.add(titleLabel, BorderLayout.WEST);
        captionLabel.setHorizontalAlignment(JLabel.RIGHT);
        header.add(captionLabel, BorderLayout.CENTER);

        body.setOpaque(false);
        footer.setOpaque(false);
        footer.setVisible(false);

        add(header, BorderLayout.NORTH);
        add(body, BorderLayout.CENTER);
        add(footer, BorderLayout.SOUTH);

        setTitle(title);
        setCaption(caption);
        refreshTheme();
    }

    public Variant variant() {
        return variant;
    }

    public DsCard setVariant(Variant variant) {
        this.variant = variant == null ? Variant.SUBTLE : variant;
        refreshTheme();
        repaint();
        return this;
    }

    public DsCard setRadius(int radius) {
        this.radius = Math.max(0, radius);
        repaint();
        return this;
    }

    public JPanel body() {
        return body;
    }

    public JPanel footer() {
        footer.setVisible(true);
        return footer;
    }

    public JLabel titleLabel() {
        return titleLabel;
    }

    public void setTitle(String title) {
        titleLabel.setText(title == null ? "" : title);
        updateHeaderVisibility();
    }

    public void setCaption(String caption) {
        captionLabel.setText(caption == null ? "" : caption);
        captionLabel.setVisible(caption != null && !caption.isBlank());
        updateHeaderVisibility();
    }

    public void setHeaderTrailing(Component trailing) {
        if (headerTrailing != null) {
            header.remove(headerTrailing);
        }
        headerTrailing = trailing;
        if (trailing != null) {
            header.remove(captionLabel);
            header.add(trailing, BorderLayout.EAST);
        } else {
            header.add(captionLabel, BorderLayout.CENTER);
        }
        updateHeaderVisibility();
        revalidate();
        repaint();
    }

    public void setBodyLayout(LayoutManager layout) {
        body.setLayout(layout);
    }

    public void refreshTheme() {
        Font base = UIManager.getFont("Label.font");
        titleLabel.setFont(UiTokens.button(base));
        titleLabel.setForeground(titleColor());
        captionLabel.setFont(UiTokens.caption(base));
        captionLabel.setForeground(ThemeColors.secondaryText());
    }

    @Override
    public void updateUI() {
        super.updateUI();
        if (titleLabel != null && variant != null) {
            refreshTheme();
        }
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        if (variant == Variant.FLAT) {
            return;
        }
        UiElevation.paintSurface(
                (Graphics2D) graphics, getWidth(), getHeight(), radius, fillColor(), borderColor());
    }

    private void updateHeaderVisibility() {
        boolean hasTitle = titleLabel.getText() != null && !titleLabel.getText().isBlank();
        boolean hasCaption = captionLabel.isVisible() && headerTrailing == null;
        header.setVisible(hasTitle || hasCaption || headerTrailing != null);
    }

    private Color fillColor() {
        return switch (variant) {
            case FLAT -> null;
            case SUBTLE -> ThemeColors.surface();
            case ELEVATED -> ThemeColors.elevatedSurface();
            case INFO -> ThemeColors.infoSoft();
            case SUCCESS -> ThemeColors.successSoft();
            case WARNING -> ThemeColors.warningSoft();
            case ERROR -> ThemeColors.errorSoft();
        };
    }

    private Color borderColor() {
        return switch (variant) {
            case FLAT -> null;
            case SUBTLE -> ThemeColors.separator();
            case ELEVATED -> ThemeColors.border();
            case INFO -> ThemeColors.blend(ThemeColors.info(), ThemeColors.separator(), 0.35f);
            case SUCCESS -> ThemeColors.blend(ThemeColors.success(), ThemeColors.separator(), 0.35f);
            case WARNING -> ThemeColors.blend(ThemeColors.warning(), ThemeColors.separator(), 0.35f);
            case ERROR -> ThemeColors.blend(ThemeColors.error(), ThemeColors.separator(), 0.35f);
        };
    }

    private Color titleColor() {
        return switch (variant) {
            case INFO -> ThemeColors.info();
            case SUCCESS -> ThemeColors.success();
            case WARNING -> ThemeColors.warning();
            case ERROR -> ThemeColors.error();
            default -> ThemeColors.foreground();
        };
    }
}
