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
    TOGGLE_PANEL("Toggle Feather Wand", KeyEvent.VK_A),
    AGENT_VIEW("Agent view", KeyEvent.VK_J),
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

    String hint() {
        return AiChatPanel.shortcutHint(switch (key) {
            case KeyEvent.VK_ENTER -> "Enter";
            case KeyEvent.VK_BACK_SPACE -> "Backspace";
            default -> String.valueOf((char) key);
        });
    }
}
