package org.qainsights.jmeter.ai.gui;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Insets;

import org.qainsights.jmeter.ai.gui.theme.UiTokens;

public final class WrapLayout extends FlowLayout {
    private boolean centerVertically;
    private boolean fitViewport;

    /** Let a scrollable editor shrink to the widest control and wrap the rest. */
    public static WrapLayout forViewport() {
        var layout = new WrapLayout().centerVertically();
        layout.fitViewport = true;
        return layout;
    }

    WrapLayout centerVertically() {
        centerVertically = true;
        return this;
    }

    WrapLayout() {
        this(FlowLayout.LEFT, UiTokens.SPACE_1, UiTokens.SPACE_1);
    }

    WrapLayout(int alignment, int horizontalGap, int verticalGap) {
        super(alignment, horizontalGap, verticalGap);
    }

    @Override
    public Dimension preferredLayoutSize(Container parent) {
        synchronized (parent.getTreeLock()) {
            int width = parent.getWidth();
            if (width <= 0) {
                width = preferredContentWidth(parent);
            }
            Dimension size = preferredLayoutSizeForWidth(parent, width);
            if (fitViewport) size.width = minimumLayoutSize(parent).width;
            return size;
        }
    }

    Dimension preferredLayoutSizeForWidth(Container parent, int availableWidth) {
        synchronized (parent.getTreeLock()) {
            Insets insets = parent.getInsets();
            int contentWidth = Math.max(1, availableWidth - insets.left - insets.right);
            int rowWidth = 0;
            int rowHeight = 0;
            int widestRow = 0;
            int totalHeight = 0;
            int rows = 0;
            for (Component component : parent.getComponents()) {
                if (!component.isVisible()) {
                    continue;
                }
                Dimension size = component.getPreferredSize();
                int componentWidth = Math.min(contentWidth, size.width);
                if (rowWidth > 0 && rowWidth + getHgap() + componentWidth > contentWidth) {
                    widestRow = Math.max(widestRow, rowWidth);
                    totalHeight += rowHeight;
                    rows++;
                    rowWidth = 0;
                    rowHeight = 0;
                }
                if (rowWidth > 0) {
                    rowWidth += getHgap();
                }
                rowWidth += componentWidth;
                rowHeight = Math.max(rowHeight, size.height);
            }
            if (rowWidth > 0 || rows == 0) {
                widestRow = Math.max(widestRow, rowWidth);
                totalHeight += rowHeight;
                rows++;
            }
            totalHeight += Math.max(0, rows - 1) * getVgap();
            return new Dimension(widestRow + insets.left + insets.right,
                    totalHeight + insets.top + insets.bottom);
        }
    }

    @Override
    public Dimension minimumLayoutSize(Container parent) {
        synchronized (parent.getTreeLock()) {
            int minWidth = 0;
            int minHeight = 0;
            int count = 0;
            for (Component component : parent.getComponents()) {
                if (!component.isVisible()) {
                    continue;
                }
                Dimension size = component.getMinimumSize();
                minWidth = Math.max(minWidth, size.width);
                minHeight = Math.max(minHeight, size.height);
                count++;
            }
            Insets insets = parent.getInsets();
            return new Dimension(minWidth + insets.left + insets.right,
                    minHeight + insets.top + insets.bottom
                            + (count > 0 ? getVgap() : 0));
        }
    }

    @Override
    public void layoutContainer(Container parent) {
        synchronized (parent.getTreeLock()) {
            Insets insets = parent.getInsets();
            int left = insets.left;
            int right = parent.getWidth() - insets.right;
            int x = left;
            int preferredHeight = preferredLayoutSizeForWidth(parent, parent.getWidth()).height
                    - insets.top - insets.bottom;
            int availableHeight = parent.getHeight() - insets.top - insets.bottom;
            int y = insets.top + Math.max(0, (availableHeight - preferredHeight) / 2);
            int contentWidth = Math.max(1, right - left);
            int rowHeight = 0;
            boolean rowHasComponent = false;
            Component[] components = parent.getComponents();
            int rowStart = 0;
            for (int i = 0; i < components.length; i++) {
                Component component = components[i];
                if (!component.isVisible()) {
                    continue;
                }
                Dimension size = component.getPreferredSize();
                int componentWidth = Math.min(contentWidth, size.width);
                if (rowHasComponent && x + getHgap() + componentWidth > right) {
                    if (centerVertically) {
                        centerRow(components, rowStart, i, y, rowHeight);
                    }
                    rowStart = i;
                    x = left;
                    y += rowHeight + getVgap();
                    rowHeight = 0;
                    rowHasComponent = false;
                }
                if (rowHasComponent) {
                    x += getHgap();
                }
                component.setBounds(x, centerVertically ? component.getY() : y, componentWidth, size.height);
                x += componentWidth;
                rowHeight = Math.max(rowHeight, size.height);
                rowHasComponent = true;
            }
            if (centerVertically) {
                centerRow(components, rowStart, components.length, y, rowHeight);
            }
        }
    }

    private static void centerRow(Component[] components, int start, int end, int y, int height) {
        for (int i = start; i < end; i++) {
            Component component = components[i];
            if (component.isVisible()) {
                component.setLocation(component.getX(), y + (height - component.getHeight()) / 2);
            }
        }
    }

    private int preferredContentWidth(Container parent) {
        int width = 0;
        for (Component component : parent.getComponents()) {
            if (component.isVisible()) {
                if (width > 0) {
                    width += getHgap();
                }
                width += component.getPreferredSize().width;
            }
        }
        Insets insets = parent.getInsets();
        return width + insets.left + insets.right;
    }
}
