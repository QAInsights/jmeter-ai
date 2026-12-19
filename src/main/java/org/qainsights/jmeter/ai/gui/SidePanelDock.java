package org.qainsights.jmeter.ai.gui;

import javax.swing.JSplitPane;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;

/** Utilities for docking side panels beside a container's centre component. */
public final class SidePanelDock {
    private SidePanelDock() {
    }

    public static JSplitPane dock(Container contentPane, Component panel, double resizeWeight, int frameWidth) {
        return dock(contentPane, panel, resizeWeight, frameWidth, false);
    }

    static JSplitPane dock(Container contentPane, Component panel, double resizeWeight, int frameWidth,
                           boolean protectRightMinimum) {
        if (!(contentPane.getLayout() instanceof BorderLayout)) {
            return null;
        }

        BorderLayout layout = (BorderLayout) contentPane.getLayout();
        Component center = layout.getLayoutComponent(BorderLayout.CENTER);
        if (center == null) {
            return null;
        }

        contentPane.remove(center);
        JSplitPane split = protectRightMinimum
                ? new MinimumRightSplit(center, panel)
                : new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, center, panel);
        split.setResizeWeight(resizeWeight);
        split.setOneTouchExpandable(true);
        split.setContinuousLayout(true);
        int width = Math.max(panel.getPreferredSize().width, panel.getMinimumSize().width);
        split.setDividerLocation(frameWidth - width - split.getDividerSize());
        contentPane.add(split, BorderLayout.CENTER);
        return split;
    }

    static void keepRightMinimum(JSplitPane split) {
        Component right = split.getRightComponent();
        if (split.getWidth() > 0 && right != null) {
            int maxDivider = split.getWidth() - split.getInsets().right - split.getDividerSize()
                    - right.getMinimumSize().width;
            if (right.getWidth() > 0 && (split.getDividerLocation() > maxDivider
                    || right.getWidth() < right.getMinimumSize().width)) {
                split.setDividerLocation(Math.max(split.getInsets().left, maxDivider));
            }
        }
    }

    static boolean replace(Component current, Component replacement) {
        Container parent = current == null ? null : current.getParent();
        if (parent instanceof JSplitPane split) {
            int dividerLocation = split.getDividerLocation();
            if (split.getLeftComponent() == current) {
                split.setLeftComponent(replacement);
            } else if (split.getRightComponent() == current) {
                split.setRightComponent(replacement);
            } else {
                return false;
            }
            split.setDividerLocation(dividerLocation);
        } else if (parent != null && parent.getLayout() instanceof BorderLayout layout) {
            Object constraint = layout.getConstraints(current);
            parent.remove(current);
            parent.add(replacement, constraint);
        } else {
            return false;
        }

        parent.revalidate();
        parent.repaint();
        return true;
    }

    private static final class MinimumRightSplit extends JSplitPane {
        MinimumRightSplit(Component left, Component right) {
            super(HORIZONTAL_SPLIT, left, right);
        }

        @Override
        public int getMaximumDividerLocation() {
            Component right = getRightComponent();
            if (getWidth() <= 0 || right == null) {
                return super.getMaximumDividerLocation();
            }
            return Math.max(getInsets().left, getWidth() - getInsets().right
                    - getDividerSize() - right.getMinimumSize().width);
        }

        @Override
        public void setDividerLocation(int location) {
            if (getWidth() > 0 && getRightComponent() != null) {
                location = Math.min(location, getMaximumDividerLocation());
            }
            super.setDividerLocation(location);
        }
    }

    public static void undock(JSplitPane split) {
        Container parent = split.getParent();
        Component main = split.getLeftComponent();
        if (parent == null || main == null) {
            return;
        }

        if (parent instanceof JSplitPane) {
            JSplitPane outer = (JSplitPane) parent;
            int dividerLocation = outer.getDividerLocation();
            if (outer.getLeftComponent() == split) {
                outer.setLeftComponent(main);
            } else if (outer.getRightComponent() == split) {
                outer.setRightComponent(main);
            }
            outer.setDividerLocation(dividerLocation);
        } else {
            Object constraint = null;
            if (parent.getLayout() instanceof BorderLayout) {
                constraint = ((BorderLayout) parent.getLayout()).getConstraints(split);
            }
            parent.remove(split);
            parent.add(main, constraint != null ? constraint : BorderLayout.CENTER);
        }

        parent.revalidate();
        parent.repaint();
    }
}
