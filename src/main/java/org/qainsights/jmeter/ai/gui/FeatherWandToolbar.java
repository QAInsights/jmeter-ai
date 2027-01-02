package org.qainsights.jmeter.ai.gui;

import javax.swing.AbstractAction;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JRootPane;
import java.awt.Toolkit;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import javax.swing.JToolBar;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import org.apache.jmeter.util.JMeterUtils;
import org.apache.jmeter.util.LocaleChangeListener;

/**
 * Shared toolbar identity for the Feather Wand panel toggle button.
 * Kept small so tooltip text and placement matchers stay in lockstep;
 * {@code ClaudeCodeMenuItem} docks next to this button via
 * {@link #isFeatherWandButton(JButton)}.
 */
public final class FeatherWandToolbar {

    /** Action command on the JMeter toolbar toggle button. */
    public static final String TOGGLE_ACTION = "toggle_ai_panel";

    /** Feather Wand's toolbar buttons, in the order they stand before Start. */
    public enum Slot { SUPER_KEY, CHAT, TERMINAL }

    private static final String SLOT_KEY = "feather-wand-toolbar-slot";

    private FeatherWandToolbar() {
    }

    /**
     * Adds {@code button} before Start and keeps it there: JMeter empties its toolbar when the language
     * changes and rebuilds only its own buttons.
     *
     * @return stops keeping the button and removes it
     */
    public static Runnable install(JToolBar toolbar, JButton button, Slot slot) {
        button.putClientProperty(SLOT_KEY, slot);
        place(toolbar, button, slot);
        LocaleChangeListener restore = event -> SwingUtilities.invokeLater(() -> {
            // The button can be turned off between the language change and this.
            if (button.getClientProperty(SLOT_KEY) != null) {
                place(toolbar, button, slot);
            }
        });
        JMeterUtils.addLocaleChangeListener(restore);
        return () -> {
            JMeterUtils.removeLocaleChangeListener(restore);
            button.putClientProperty(SLOT_KEY, null);
            toolbar.remove(button);
            toolbar.revalidate();
            toolbar.repaint();
        };
    }

    private static void place(JToolBar toolbar, JButton button, Slot slot) {
        if (button.getParent() == toolbar) {
            return;
        }
        int position = toolbar.getComponentCount();
        for (int i = 0; i < toolbar.getComponentCount(); i++) {
            if (!(toolbar.getComponent(i) instanceof JButton other)) {
                continue;
            }
            boolean later = other.getClientProperty(SLOT_KEY) instanceof Slot taken && taken.compareTo(slot) > 0;
            if (later || "start".equals(other.getActionCommand())) {
                position = i;
                break;
            }
        }
        toolbar.add(button, position);
        toolbar.revalidate();
        toolbar.repaint();
    }

    /**
     * Platform-aware tooltip: Ctrl+Shift+A on Windows/Linux, ⌘⇧A on macOS.
     */
    public static String toggleTooltip() {
        if (isMac()) {
            return "Feather Wand (\u2318\u21E7A)";
        }
        return "Feather Wand (Ctrl+Shift+A)";
    }

    /**
     * Key stroke that toggles the chat panel (Ctrl/Meta + Shift + A).
     */
    public static KeyStroke toggleKeyStroke() {
        int modifiers = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx()
                | InputEvent.SHIFT_DOWN_MASK;
        return KeyStroke.getKeyStroke(KeyEvent.VK_A, modifiers);
    }

    public static String viewShortcutHint() {
        return isMac() ? "\u2318\u21E7J" : "Ctrl+Shift+J";
    }

    public static KeyStroke viewKeyStroke() {
        int modifiers = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx()
                | InputEvent.SHIFT_DOWN_MASK;
        return KeyStroke.getKeyStroke(KeyEvent.VK_J, modifiers);
    }

    /**
     * Binds {@link #toggleKeyStroke()} on the given root pane so the panel can
     * be toggled from anywhere in the window. This is the single binding
     * mechanism for the shortcut, and keeps the former Alt+V working. Safe
     * no-op when either argument is null.
     */
    static void installToggleBinding(JRootPane root, Runnable toggle) {
        if (root == null || toggle == null) {
            return;
        }
        String key = "feather-wand-toggle-panel";
        root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(toggleKeyStroke(), key);
        root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(AI.LEGACY_KEY, key);
        root.getActionMap().put(key, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                toggle.run();
            }
        });
    }

    static void installViewBinding(JRootPane root, Runnable toggleView) {
        if (root == null || toggleView == null) {
            return;
        }
        String key = "feather-wand-toggle-view";
        root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(viewKeyStroke(), key);
        root.getActionMap().put(key, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                toggleView.run();
            }
        });
    }

    /**
     * True when this toolbar button is the Feather Wand panel toggle.
     * Matches by action command (preferred) and by tooltip for both the
     * current "Feather Wand …" text and the legacy "FeatherWand" spelling.
     */
    public static boolean isFeatherWandButton(JButton button) {
        if (button == null) {
            return false;
        }
        String actionCommand = button.getModel().getActionCommand();
        if (TOGGLE_ACTION.equals(actionCommand)) {
            return true;
        }
        String tooltip = button.getToolTipText();
        if (tooltip == null) {
            return false;
        }
        return tooltip.contains("Feather Wand") || tooltip.contains("FeatherWand");
    }

    static boolean isMac() {
        String os = System.getProperty("os.name", "");
        return os.toLowerCase().contains("mac");
    }
}
