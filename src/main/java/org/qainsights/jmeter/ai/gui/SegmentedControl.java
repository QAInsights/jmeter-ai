package org.qainsights.jmeter.ai.gui;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.KeyboardFocusManager;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.ActionEvent;
import java.beans.PropertyChangeListener;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

import javax.swing.AbstractAction;
import javax.swing.AbstractButton;
import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.KeyStroke;
import javax.swing.SwingConstants;
import javax.swing.Timer;
import javax.swing.UIManager;
import javax.accessibility.AccessibleContext;
import javax.accessibility.AccessibleRole;
import javax.accessibility.AccessibleState;

import org.qainsights.jmeter.ai.gui.theme.MotionTokens;
import org.qainsights.jmeter.ai.gui.theme.TextRendering;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

final class SegmentedControl<T> extends JComponent {

    private final JComboBox<T> combo;
    private final Function<T, String> labeler;
    private final Function<T, Icon> iconer;
    private final List<SegmentButton> buttons = new ArrayList<>();
    private final WrapLayout wrapLayout;
    private final PropertyChangeListener focusListener = event -> repaint();
    private final int horizontalPadding;
    private final int verticalPadding;
    private final int preferredTrackHeight;
    private final List<Runnable> settledCallbacks = new ArrayList<>();
    private boolean raisedSelection;
    private boolean animatedSelection;
    private boolean selectionInitialized;
    private Rectangle thumbBounds;
    private Rectangle animationStart;
    private Rectangle animationTarget;
    private long animationStartedAtNanos;
    private Timer animationTimer;

    SegmentedControl(JComboBox<T> combo, Function<T, String> labeler) {
        this(combo, labeler, ignored -> null, FlowLayout.LEFT, UiTokens.SPACE_3, UiTokens.SPACE_1, 0);
    }

    SegmentedControl(JComboBox<T> combo, Function<T, String> labeler, Function<T, Icon> iconer) {
        this(combo, labeler, iconer, FlowLayout.LEFT, UiTokens.SPACE_3, UiTokens.SPACE_1, 0);
    }

    SegmentedControl(JComboBox<T> combo, Function<T, String> labeler, int alignment,
                     int horizontalPadding, int verticalPadding) {
        this(combo, labeler, ignored -> null, alignment, horizontalPadding, verticalPadding, 0);
    }

    SegmentedControl(JComboBox<T> combo, Function<T, String> labeler, int alignment,
                     int horizontalPadding, int verticalPadding, int preferredTrackHeight) {
        this(combo, labeler, ignored -> null, alignment, horizontalPadding, verticalPadding,
                preferredTrackHeight);
    }

    private SegmentedControl(JComboBox<T> combo, Function<T, String> labeler, Function<T, Icon> iconer,
                             int alignment, int horizontalPadding, int verticalPadding,
                             int preferredTrackHeight) {
        this.combo = Objects.requireNonNull(combo);
        this.labeler = Objects.requireNonNull(labeler);
        this.iconer = Objects.requireNonNull(iconer);
        this.horizontalPadding = horizontalPadding;
        this.verticalPadding = verticalPadding;
        this.preferredTrackHeight = Math.max(0, preferredTrackHeight);
        wrapLayout = new WrapLayout(alignment, UiTokens.SPACE_1, UiTokens.SPACE_1);
        setLayout(wrapLayout);
        setOpaque(false);
        // The buttons take the focus. This frame has nothing to read out or press.
        setFocusable(false);
        setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 0));
        for (int index = 0; index < combo.getItemCount(); index++) {
            T item = combo.getItemAt(index);
            SegmentButton button = new SegmentButton(item);
            buttons.add(button);
            add(button);
        }
        combo.addActionListener(event -> syncSelection());
        installKeyboardActions();
        refreshFonts();
        syncSelection();
        addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override
            public void componentResized(java.awt.event.ComponentEvent event) {
                revalidate();
            }
        });
    }

    int selectedIndex() {
        return combo.getSelectedIndex();
    }

    boolean isSelected(T item) {
        return Objects.equals(combo.getSelectedItem(), item);
    }

    void useRaisedSelection() {
        raisedSelection = true;
        wrapLayout.setHgap(0);
        revalidate();
        repaint();
    }

    void setAnimatedSelection(boolean animated) {
        animatedSelection = animated;
        if (!animated && isAnimatingSelection()) {
            finishSelectionAnimation();
        }
    }

    boolean isAnimatingSelection() {
        return animationTimer != null && animationTimer.isRunning();
    }

    void whenSelectionSettled(Runnable callback) {
        Objects.requireNonNull(callback);
        if (isAnimatingSelection()) {
            settledCallbacks.add(callback);
        } else {
            callback.run();
        }
    }

    void setItemEnabled(T item, boolean enabled) {
        SegmentButton button = findButton(item);
        if (button != null) {
            button.setEnabled(enabled);
        }
    }

    void setItemToolTipText(T item, String tooltip) {
        SegmentButton button = findButton(item);
        if (button != null) {
            button.setToolTipText(tooltip);
        }
    }

    AbstractButton buttonFor(T item) {
        return findButton(item);
    }

    private SegmentButton findButton(T item) {
        for (SegmentButton button : buttons) {
            if (Objects.equals(button.item, item)) {
                return button;
            }
        }
        return null;
    }

    void refreshFonts() {
        java.awt.Font base = UIManager.getFont("Button.font");
        for (SegmentButton button : buttons) {
            button.setFont(UiTokens.compactButton(base));
        }
        revalidate();
        repaint();
    }

    void refreshTheme() {
        refreshFonts();
        repaint();
    }

    @Override
    public java.awt.Dimension getPreferredSize() {
        int width = getWidth();
        java.awt.Dimension preferred = preferredTrackHeight > 0
                ? wrapLayout.preferredLayoutSizeForWidth(this, Integer.MAX_VALUE)
                : width > 0
                ? wrapLayout.preferredLayoutSizeForWidth(this, width)
                : wrapLayout.preferredLayoutSize(this);
        return new java.awt.Dimension(preferred.width, Math.max(preferred.height, preferredTrackHeight));
    }

    @Override
    public void addNotify() {
        super.addNotify();
        KeyboardFocusManager.getCurrentKeyboardFocusManager()
                .addPropertyChangeListener("focusOwner", focusListener);
    }

    @Override
    public void removeNotify() {
        KeyboardFocusManager.getCurrentKeyboardFocusManager()
                .removePropertyChangeListener("focusOwner", focusListener);
        super.removeNotify();
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int width = getWidth() - 1;
            int height = getHeight() - 1;
            if (width <= 0 || height <= 0) {
                return;
            }
            g.setColor(raisedSelection ? ThemeColors.hoverBackground() : ThemeColors.surface());
            g.fillRoundRect(0, 0, width, height, UiTokens.RADIUS_MEDIUM * 2,
                    UiTokens.RADIUS_MEDIUM * 2);
            g.setColor(raisedSelection ? ThemeColors.border() : ThemeColors.separator());
            g.setStroke(new BasicStroke(1f));
            g.drawRoundRect(0, 0, width, height,
                    UiTokens.RADIUS_MEDIUM * 2, UiTokens.RADIUS_MEDIUM * 2);
            if (isAnimatingSelection() && thumbBounds != null) {
                int thumbWidth = thumbBounds.width - 1;
                int thumbHeight = thumbBounds.height - 1;
                g.setColor(ThemeColors.selectedBackground());
                g.fillRoundRect(thumbBounds.x, thumbBounds.y, thumbWidth, thumbHeight,
                        UiTokens.RADIUS_SMALL * 2, UiTokens.RADIUS_SMALL * 2);
                g.setColor(ThemeColors.blend(ThemeColors.accent(), ThemeColors.separator(), 0.22f));
                g.setStroke(new BasicStroke(1f));
                g.drawRoundRect(thumbBounds.x, thumbBounds.y, thumbWidth, thumbHeight,
                        UiTokens.RADIUS_SMALL * 2, UiTokens.RADIUS_SMALL * 2);
            }
        } finally {
            g.dispose();
        }
    }

    private void syncSelection() {
        Object selected = combo.getSelectedItem();
        SegmentButton previous = selectedButton();
        SegmentButton next = findButtonForValue(selected);
        boolean selectionChanged = previous != next;
        boolean wasAnimating = selectionChanged && isAnimatingSelection();
        Rectangle animationOrigin = null;
        if (wasAnimating) {
            animationOrigin = currentAnimationBounds();
            animationTimer.stop();
            animationTimer = null;
        }
        boolean animate = selectionInitialized
                && selectionChanged
                && animatedSelection
                && isShowing()
                && !MotionTokens.isReduceMotionEnabled()
                && previous != null
                && next != null;
        for (SegmentButton button : buttons) {
            button.setSelectedValue(Objects.equals(button.item, selected));
        }
        if (selectionChanged) {
            Rectangle start = animationOrigin != null ? animationOrigin
                    : previous == null ? null : previous.getBounds();
            Rectangle target = next == null ? null : next.getBounds();
            if (animate && !isEmpty(start) && !isEmpty(target)) {
                startSelectionAnimation(start, target);
            } else if (wasAnimating || thumbBounds != null) {
                finishSelectionAnimation();
            }
        }
        selectionInitialized = true;
        revalidate();
        repaint();
    }

    private SegmentButton selectedButton() {
        for (SegmentButton button : buttons) {
            if (button.selectedValue) {
                return button;
            }
        }
        return null;
    }

    private SegmentButton findButtonForValue(Object value) {
        for (SegmentButton button : buttons) {
            if (Objects.equals(button.item, value)) {
                return button;
            }
        }
        return null;
    }

    private static boolean isEmpty(Rectangle bounds) {
        return bounds == null || bounds.width <= 0 || bounds.height <= 0;
    }

    private void startSelectionAnimation(Rectangle start, Rectangle target) {
        animationStart = new Rectangle(start);
        animationTarget = new Rectangle(target);
        thumbBounds = new Rectangle(start);
        animationStartedAtNanos = System.nanoTime();
        animationTimer = new Timer(15, event -> tickSelectionAnimation());
        animationTimer.start();
    }

    private Rectangle currentAnimationBounds() {
        double progress = Math.min(1.0,
                (System.nanoTime() - animationStartedAtNanos) / (MotionTokens.TRANSITION_MILLIS * 1_000_000.0));
        return interpolate(animationStart, animationTarget, easeOut(progress));
    }

    private void tickSelectionAnimation() {
        double progress = Math.min(1.0,
                (System.nanoTime() - animationStartedAtNanos) / (MotionTokens.TRANSITION_MILLIS * 1_000_000.0));
        if (progress >= 1.0) {
            finishSelectionAnimation();
            return;
        }
        thumbBounds = interpolate(animationStart, animationTarget, easeOut(progress));
        repaint();
    }

    private static double easeOut(double progress) {
        return 1.0 - Math.pow(1.0 - progress, 3.0);
    }

    private static Rectangle interpolate(Rectangle start, Rectangle target, double progress) {
        return new Rectangle(
                (int) Math.round(start.x + (target.x - start.x) * progress),
                (int) Math.round(start.y + (target.y - start.y) * progress),
                (int) Math.round(start.width + (target.width - start.width) * progress),
                (int) Math.round(start.height + (target.height - start.height) * progress));
    }

    private void finishSelectionAnimation() {
        if (animationTimer != null) {
            animationTimer.stop();
            animationTimer = null;
        }
        thumbBounds = null;
        animationStart = null;
        animationTarget = null;
        repaint();
        if (!settledCallbacks.isEmpty()) {
            List<Runnable> callbacks = new ArrayList<>(settledCallbacks);
            settledCallbacks.clear();
            callbacks.forEach(Runnable::run);
        }
    }

    private void installKeyboardActions() {
        getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke("LEFT"), "previous-segment");
        getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke("RIGHT"), "next-segment");
        getActionMap().put("previous-segment", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent event) {
                moveSelection(-1);
            }
        });
        getActionMap().put("next-segment", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent event) {
                moveSelection(1);
            }
        });
        for (SegmentButton button : buttons) {
            button.getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke("LEFT"), "previous-segment");
            button.getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke("RIGHT"), "next-segment");
            button.getActionMap().put("previous-segment", moveAction(button, -1));
            button.getActionMap().put("next-segment", moveAction(button, 1));
        }
    }

    private AbstractAction moveAction(SegmentButton button, int amount) {
        return new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent event) {
                moveSelectionFrom(button, amount);
            }
        };
    }

    private void moveSelection(int amount) {
        moveSelectionFrom(KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner(), amount);
    }

    void moveSelectionFrom(Component focusOwner, int amount) {
        int index = buttons.indexOf(focusOwner);
        if (index < 0) {
            index = combo.getSelectedIndex();
        }
        int step = amount < 0 ? -1 : 1;
        for (int next = index + step; next >= 0 && next < buttons.size(); next += step) {
            if (buttons.get(next).isEnabled()) {
                combo.setSelectedIndex(next);
                buttons.get(next).requestFocusInWindow();
                return;
            }
        }
    }

    private final class SegmentButton extends JButton {
        private final T item;
        private boolean selectedValue;

        private SegmentButton(T item) {
            super(labeler.apply(item), iconer.apply(item));
            this.item = item;
            setHorizontalTextPosition(SwingConstants.RIGHT);
            setIconTextGap(UiTokens.SPACE_1);
            setMargin(new Insets(0, 0, 0, 0));
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setOpaque(false);
            setFocusable(true);
            setRolloverEnabled(true);
            setBorder(BorderFactory.createEmptyBorder(
                    verticalPadding, horizontalPadding, verticalPadding, horizontalPadding));
            setForeground(ThemeColors.secondaryText());
            getAccessibleContext().setAccessibleName(labeler.apply(item));
            addActionListener(event -> {
                if (isEnabled()) {
                    combo.setSelectedItem(item);
                }
            });
        }

        private void setSelectedValue(boolean selected) {
            selectedValue = selected;
            setSelected(selected);
            repaint();
        }

        @Override
        public AccessibleContext getAccessibleContext() {
            if (accessibleContext == null) {
                accessibleContext = new AccessibleSegmentButton();
            }
            return accessibleContext;
        }

        protected class AccessibleSegmentButton extends AccessibleJButton {
            @Override
            public AccessibleRole getAccessibleRole() {
                return AccessibleRole.RADIO_BUTTON;
            }

            @Override
            public javax.accessibility.AccessibleStateSet getAccessibleStateSet() {
                javax.accessibility.AccessibleStateSet states = super.getAccessibleStateSet();
                if (selectedValue) {
                    states.add(AccessibleState.CHECKED);
                } else {
                    states.remove(AccessibleState.CHECKED);
                }
                return states;
            }
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                int width = getWidth() - 1;
                int height = getHeight() - 1;
                boolean drawSelection = selectedValue && !SegmentedControl.this.isAnimatingSelection();
                if (drawSelection || getModel().isRollover() || getModel().isPressed()) {
                    Color fill = drawSelection ? ThemeColors.selectedBackground() : ThemeColors.hoverBackground();
                    if (drawSelection && raisedSelection) {
                        fill = ThemeColors.elevatedSurface();
                    }
                    if (getModel().isPressed()) {
                        fill = ThemeColors.blend(ThemeColors.foreground(), fill, 0.10f);
                    }
                    g.setColor(isEnabled() ? fill : ThemeColors.blend(fill, ThemeColors.canvas(), 0.55f));
                    g.fillRoundRect(0, 0, width, height, UiTokens.RADIUS_SMALL * 2,
                            UiTokens.RADIUS_SMALL * 2);
                    if (drawSelection) {
                        g.setColor(ThemeColors.blend(ThemeColors.accent(), ThemeColors.separator(), 0.22f));
                        g.setStroke(new BasicStroke(1f));
                        g.drawRoundRect(0, 0, width, height, UiTokens.RADIUS_SMALL * 2,
                                UiTokens.RADIUS_SMALL * 2);
                    }
                }
                if (isFocusOwner()) {
                    g.setColor(ThemeColors.focusRing());
                    g.setStroke(new BasicStroke(1.6f));
                    g.drawRoundRect(1, 1, Math.max(0, width - 2), Math.max(0, height - 2),
                            UiTokens.RADIUS_SMALL * 2, UiTokens.RADIUS_SMALL * 2);
                }
                Color selectedText = raisedSelection ? ThemeColors.info() : ThemeColors.foreground();
                setForeground(selectedValue ? selectedText : ThemeColors.secondaryText());
            } finally {
                g.dispose();
            }
            TextRendering.matchTextHints(this, graphics);
            super.paintComponent(graphics);
        }
    }
}
