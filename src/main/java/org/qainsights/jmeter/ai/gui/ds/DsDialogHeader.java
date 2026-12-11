package org.qainsights.jmeter.ai.gui.ds;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsConfiguration;
import java.awt.Insets;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import org.apache.jorphan.gui.JMeterUIDefaults;
import org.qainsights.jmeter.ai.gui.BrandLogo;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/**
 * Custom single-bar dialog header replacing duplicate OS title bars across
 * Feather Wand dialogs.
 * <p>
 * Leads with the Feather Wand mark by default, followed by a title, optional
 * subtitle, optional trailing actions, optional maximize/restore button for
 * resizable dialogs, vector close button, drag-to-move with screen-insets
 * clamping, and double-click maximize.
 */
public class DsDialogHeader extends JPanel {

    private final JLabel iconLabel = new JLabel();
    private final JLabel titleLabel = new JLabel();
    private final JLabel subtitleLabel = new JLabel();
    private final JPanel trailingSlot = new JPanel(new FlowLayout(FlowLayout.RIGHT, UiTokens.SPACE_1, 0));
    private final DsButton maximizeButton;
    private final DsButton closeButton;
    private Runnable onClose;
    private Runnable onToggleMaximize;
    private Point dragOriginScreen;
    private Point windowOriginOnDrag;

    public DsDialogHeader(String title, String subtitle, Icon icon, boolean resizable, Runnable onClose) {
        super(new BorderLayout(UiTokens.SPACE_3, 0));
        this.onClose = onClose;
        setOpaque(true);
        setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_2 + 2, UiTokens.SPACE_4, UiTokens.SPACE_2 + 2, UiTokens.SPACE_3));

        JPanel left = new JPanel(new BorderLayout(UiTokens.SPACE_2 + 2, 0));
        left.setOpaque(false);

        Icon leadingIcon = icon == null
                ? BrandLogo.featherWand(Math.round(
                        UiTokens.DIALOG_HEADER_ICON_SIZE * JMeterUIDefaults.INSTANCE.getScale()))
                : icon;
        iconLabel.setVisible(leadingIcon != null);
        iconLabel.setIcon(leadingIcon);
        left.add(iconLabel, BorderLayout.WEST);

        JPanel textColumn = new JPanel(new BorderLayout(0, 2));
        textColumn.setOpaque(false);
        titleLabel.setText(title == null ? "" : title);
        subtitleLabel.setText(subtitle == null ? "" : subtitle);
        subtitleLabel.setVisible(subtitle != null && !subtitle.isBlank());
        textColumn.add(titleLabel, BorderLayout.NORTH);
        textColumn.add(subtitleLabel, BorderLayout.SOUTH);
        left.add(textColumn, BorderLayout.CENTER);
        add(left, BorderLayout.CENTER);

        trailingSlot.setOpaque(false);

        maximizeButton = new DsButton(maximizeIcon(12), "Maximize or restore dialog").iconOnly(28);
        maximizeButton.setVisible(resizable);
        maximizeButton.addActionListener(e -> {
            if (onToggleMaximize != null) {
                onToggleMaximize.run();
            }
        });

        closeButton = new DsButton(closeIcon(12), "Close dialog").iconOnly(28);
        closeButton.addActionListener(e -> {
            if (this.onClose != null) {
                this.onClose.run();
            }
        });

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, UiTokens.SPACE_1, 0));
        right.setOpaque(false);
        right.add(trailingSlot);
        if (resizable) {
            right.add(maximizeButton);
        }
        right.add(closeButton);
        add(right, BorderLayout.EAST);

        installDragAndDoubleClick(resizable);
        refreshTheme();
    }

    public void setTitleText(String title) {
        titleLabel.setText(title == null ? "" : title);
    }

    public String titleText() {
        return titleLabel.getText();
    }

    public void setSubtitleText(String subtitle) {
        subtitleLabel.setText(subtitle == null ? "" : subtitle);
        subtitleLabel.setVisible(subtitle != null && !subtitle.isBlank());
    }

    public void setIcon(Icon icon) {
        iconLabel.setIcon(icon);
        iconLabel.setVisible(icon != null);
    }

    public Icon icon() {
        return iconLabel.getIcon();
    }

    public void addTrailingAction(Component action) {
        if (action != null) {
            trailingSlot.add(action);
            revalidate();
            repaint();
        }
    }

    public void setOnClose(Runnable onClose) {
        this.onClose = onClose;
    }

    public void setOnToggleMaximize(Runnable onToggleMaximize) {
        this.onToggleMaximize = onToggleMaximize;
    }

    public DsButton closeButton() {
        return closeButton;
    }

    public DsButton maximizeButton() {
        return maximizeButton;
    }

    @Override
    public void setToolTipText(String text) {
        super.setToolTipText(text);
        if (titleLabel != null) {
            titleLabel.setToolTipText(text);
        }
        if (subtitleLabel != null) {
            subtitleLabel.setToolTipText(text);
        }
    }

    public void refreshTheme() {
        setBackground(ThemeColors.dialogChromeBackground());
        Font base = UIManager.getFont("Label.font");
        titleLabel.setFont(UiTokens.heading(base));
        titleLabel.setForeground(ThemeColors.foreground());
        subtitleLabel.setFont(UiTokens.caption(base));
        subtitleLabel.setForeground(ThemeColors.secondaryText());
    }

    @Override
    public void updateUI() {
        super.updateUI();
        if (titleLabel != null) {
            refreshTheme();
        }
    }

    @Override
    public Dimension getPreferredSize() {
        Dimension preferred = super.getPreferredSize();
        return new Dimension(preferred.width, Math.max(UiTokens.DIALOG_HEADER_HEIGHT, preferred.height));
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        Graphics2D g2 = (Graphics2D) graphics.create();
        try {
            g2.setColor(ThemeColors.separator());
            g2.drawLine(0, getHeight() - 1, getWidth(), getHeight() - 1);
        } finally {
            g2.dispose();
        }
    }

    private void installDragAndDoubleClick(boolean resizable) {
        MouseAdapter handler = new MouseAdapter() {
            private boolean resizingFromHeader;

            @Override
            public void mouseMoved(MouseEvent e) {
                Window window = SwingUtilities.getWindowAncestor(DsDialogHeader.this);
                if (window instanceof DsDialog dsDialog) {
                    dsDialog.updateResizeCursor(DsDialogHeader.this, e.getPoint());
                }
            }

            @Override
            public void mousePressed(MouseEvent e) {
                if (!SwingUtilities.isLeftMouseButton(e)) {
                    return;
                }
                Window window = SwingUtilities.getWindowAncestor(DsDialogHeader.this);
                if (window instanceof DsDialog dsDialog
                        && dsDialog.beginEdgeResize(DsDialogHeader.this, e.getPoint(), e.getLocationOnScreen())) {
                    resizingFromHeader = true;
                    dragOriginScreen = null;
                    windowOriginOnDrag = null;
                    return;
                }
                resizingFromHeader = false;
                if (window != null) {
                    dragOriginScreen = e.getLocationOnScreen();
                    windowOriginOnDrag = window.getLocation();
                }
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                Window window = SwingUtilities.getWindowAncestor(DsDialogHeader.this);
                if (resizingFromHeader && window instanceof DsDialog dsDialog) {
                    dsDialog.dragEdgeResize(e.getLocationOnScreen());
                    return;
                }
                if (dragOriginScreen == null || windowOriginOnDrag == null || window == null) {
                    return;
                }
                Point current = e.getLocationOnScreen();
                if (window instanceof DsDialog dsDialog && dsDialog.isMaximized()) {
                    windowOriginOnDrag = dsDialog.prepareForDrag(current);
                    dragOriginScreen = current;
                    return;
                }
                int nextX = windowOriginOnDrag.x + (current.x - dragOriginScreen.x);
                int nextY = windowOriginOnDrag.y + (current.y - dragOriginScreen.y);
                Point clamped = clampToScreen(window, nextX, nextY, current);
                window.setLocation(clamped);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                if (resizingFromHeader) {
                    Window window = SwingUtilities.getWindowAncestor(DsDialogHeader.this);
                    if (window instanceof DsDialog dsDialog) {
                        dsDialog.endEdgeResize();
                    }
                    resizingFromHeader = false;
                }
                dragOriginScreen = null;
                windowOriginOnDrag = null;
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                if (resizable && e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)
                        && onToggleMaximize != null) {
                    onToggleMaximize.run();
                }
            }
        };
        addMouseListener(handler);
        addMouseMotionListener(handler);
    }

    /** Clamps window origin so the header stays reachable inside the destination monitor's usable bounds. */
    static Point clampToScreen(Window window, int x, int y) {
        return clampToScreen(window, x, y, null);
    }

    static Point clampToScreen(Window window, int x, int y, Point pointerScreen) {
        GraphicsConfiguration gc = resolveDestinationConfiguration(window, pointerScreen);
        if (gc == null) {
            return new Point(x, Math.max(0, y));
        }
        Rectangle bounds = gc.getBounds();
        Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(gc);
        int minX = bounds.x + insets.left - Math.max(0, window.getWidth() - 120);
        int maxX = bounds.x + bounds.width - insets.right - 120;
        int minY = bounds.y + insets.top;
        int maxY = bounds.y + bounds.height - insets.bottom - UiTokens.DIALOG_HEADER_HEIGHT;
        int clampedX = Math.max(minX, Math.min(maxX, x));
        int clampedY = Math.max(minY, Math.min(maxY, y));
        return new Point(clampedX, clampedY);
    }

    private static GraphicsConfiguration resolveDestinationConfiguration(Window window, Point pointerScreen) {
        if (pointerScreen != null && !java.awt.GraphicsEnvironment.isHeadless()) {
            for (java.awt.GraphicsDevice device
                    : java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices()) {
                GraphicsConfiguration candidate = device.getDefaultConfiguration();
                if (candidate != null && candidate.getBounds().contains(pointerScreen)) {
                    return candidate;
                }
            }
        }
        return window != null ? window.getGraphicsConfiguration() : null;
    }

    private static Icon closeIcon(int size) {
        return new Icon() {
            @Override
            public void paintIcon(Component c, Graphics g, int x, int y) {
                Graphics2D g2 = (Graphics2D) g.create();
                try {
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
                    g2.setColor(c != null && !c.isEnabled()
                            ? ThemeColors.secondaryText()
                            : ThemeColors.foreground());
                    g2.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    int pad = 2;
                    g2.drawLine(x + pad, y + pad, x + size - pad, y + size - pad);
                    g2.drawLine(x + size - pad, y + pad, x + pad, y + size - pad);
                } finally {
                    g2.dispose();
                }
            }

            @Override
            public int getIconWidth() {
                return size;
            }

            @Override
            public int getIconHeight() {
                return size;
            }
        };
    }

    private static Icon maximizeIcon(int size) {
        return new Icon() {
            @Override
            public void paintIcon(Component c, Graphics g, int x, int y) {
                Graphics2D g2 = (Graphics2D) g.create();
                try {
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
                    g2.setColor(c != null && !c.isEnabled()
                            ? ThemeColors.secondaryText()
                            : ThemeColors.foreground());
                    g2.setStroke(new BasicStroke(1.3f));
                    int pad = 2;
                    g2.drawRect(x + pad, y + pad, size - pad * 2, size - pad * 2);
                } finally {
                    g2.dispose();
                }
            }

            @Override
            public int getIconWidth() {
                return size;
            }

            @Override
            public int getIconHeight() {
                return size;
            }
        };
    }
}
