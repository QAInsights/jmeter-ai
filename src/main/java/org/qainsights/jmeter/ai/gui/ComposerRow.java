package org.qainsights.jmeter.ai.gui;

import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Insets;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JSeparator;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/**
 * Keeps the trailing action or meter anchored on the right. When the middle
 * group no longer fits, give it its own line instead of clipping its labels.
 */
class ComposerRow extends JPanel {
    private static final int GAP = UiTokens.SPACE_1;
    private final JComponent leading;
    private final JComponent middle;
    private final JComponent trailing;

    ComposerRow(JComponent leading, JComponent middle, JComponent trailing) {
        super(null);
        this.leading = leading;
        this.middle = middle;
        this.trailing = trailing;
        setOpaque(false);
        add(leading);
        add(middle);
        add(trailing);
        // A change in width can change the height the parent must reserve.
        addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent event) {
                revalidate();
            }
        });
    }

    static JSeparator divider(int height) {
        JSeparator divider = new JSeparator(JSeparator.VERTICAL) {
            @Override
            protected void paintComponent(Graphics g) {
                g.setColor(ThemeColors.isDark()
                        ? ThemeColors.blend(ThemeColors.secondaryText(), ThemeColors.border(), 0.35f)
                        : ThemeColors.border());
                g.fillRect(0, 0, getWidth(), getHeight());
            }
        };
        divider.setPreferredSize(new Dimension(1, height));
        return divider;
    }

    @Override
    public Dimension getPreferredSize() {
        return arrange(false);
    }

    @Override
    public void doLayout() {
        arrange(true);
    }

    private Dimension arrange(boolean layout) {
        Insets insets = getInsets();
        Dimension left = leading.getPreferredSize();
        Dimension center = middle.isVisible() ? middle.getPreferredSize() : new Dimension();
        Dimension right = trailing.getPreferredSize();
        int natural = left.width + GAP + right.width + (center.width > 0 ? center.width + GAP : 0);
        int width = getWidth() > 0 ? getWidth() - insets.left - insets.right : natural;
        boolean wrap = center.width > 0 && natural > width;
        if (wrap && middle instanceof InteractionModeSelector modes) {
            center.height = modes.heightForWidth(width);
        }
        int height = Math.max(left.height, right.height);
        if (!wrap) {
            height = Math.max(height, center.height);
        }

        if (layout) {
            int rightX = insets.left + width - right.width;
            leading.setBounds(insets.left, insets.top + (height - left.height) / 2,
                    Math.min(left.width, Math.max(0, width - right.width - GAP)), left.height);
            trailing.setBounds(rightX, insets.top + (height - right.height) / 2, right.width, right.height);
            if (wrap) {
                middle.setBounds(insets.left, insets.top + height + GAP, Math.min(width, center.width), center.height);
            } else {
                middle.setBounds(insets.left + left.width + GAP, insets.top + (height - center.height) / 2,
                        center.width, center.height);
            }
        }
        int totalHeight = height + (wrap ? GAP + center.height : 0);
        return new Dimension(natural + insets.left + insets.right, totalHeight + insets.top + insets.bottom);
    }
}
