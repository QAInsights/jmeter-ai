package org.qainsights.jmeter.ai.gui;

import java.awt.Toolkit;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import javax.swing.KeyStroke;

/**
 * Feather Wand's Ctrl/⌘+Shift shortcuts. Bindings, tooltips and the Keyboard shortcuts window all read
 * this list. None may use a key that JMeter binds: the same key would then do two different things
 * depending on focus, and one of JMeter's starts a test.
 */
enum PanelShortcut {
    TOGGLE_PANEL("Toggle Feather Wand", FeatherWandToolbar.toggleKeyStroke().getKeyCode()),
    AGENT_VIEW("Agent view", FeatherWandToolbar.viewKeyStroke().getKeyCode()),
    PALETTE("Command palette", KeyEvent.VK_P),
    NEW_CONVERSATION("New conversation", KeyEvent.VK_O),
    SESSIONS("Toggle sessions sidebar", KeyEvent.VK_B),
    MODEL("Switch model", KeyEvent.VK_M),
    PLACEMENT("Pop out / dock Feather Wand", KeyEvent.VK_Y),
    RESUME_QUEUE("Resume queue", KeyEvent.VK_ENTER),
    CLEAR_QUEUE("Clear queue", KeyEvent.VK_BACK_SPACE);

    private final String label;
    private final int key;

    PanelShortcut(String label, int key) {
        this.label = label;
        this.key = key;
    }

    String label() {
        return label;
    }

    KeyStroke keyStroke() {
        return withShift(key);
    }

    static KeyStroke withShift(int key) {
        return KeyStroke.getKeyStroke(key,
                Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx() | InputEvent.SHIFT_DOWN_MASK);
    }

    /** Super Key can be any combination the person recorded, and it gets the key before the panel does. */
    boolean takenBySuperKey() {
        if (CommandCenterConfig.isStandaloneSuperKeyPresent()) {
            return keyStroke().equals(CommandCenterConfig.standaloneShortcut());
        }
        return CommandCenterConfig.isEnabled() && keyStroke().equals(CommandCenterConfig.globalShortcut());
    }

    /** The shortcut that uses this key, or null. The palette shares its key with Super Key. */
    static PanelShortcut using(KeyStroke key) {
        for (PanelShortcut shortcut : values()) {
            if (shortcut != PALETTE && shortcut.keyStroke().equals(key)) return shortcut;
        }
        return null;
    }

    /** The text with its key, as long as the key does what the text says. */
    String tooltip(String text) {
        return takenBySuperKey() ? text : text + " (" + hint() + ")";
    }

    String hint() {
        if (takenBySuperKey()) return "";
        return keyText();
    }

    String keyText() {
        return AiChatPanel.shortcutHint(switch (key) {
            case KeyEvent.VK_ENTER -> "Enter";
            case KeyEvent.VK_BACK_SPACE -> "Backspace";
            default -> String.valueOf((char) key);
        });
    }
}
