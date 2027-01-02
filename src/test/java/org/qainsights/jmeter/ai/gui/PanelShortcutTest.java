package org.qainsights.jmeter.ai.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.lang.reflect.Field;
import java.util.HashSet;
import java.util.Set;
import javax.swing.KeyStroke;
import org.apache.jmeter.gui.action.KeyStrokes;
import org.junit.jupiter.api.Test;

class PanelShortcutTest {

    @Test
    void noShortcutIsOneThatJMeterUses() throws Exception {
        Set<KeyStroke> jmeter = new HashSet<>();
        for (Field field : KeyStrokes.class.getFields()) {
            if (field.getType() == KeyStroke.class) {
                jmeter.add((KeyStroke) field.get(null));
            }
        }
        // JMeter and Feather Wand both use the platform's menu key, so this holds on macOS as well.
        assertTrue(jmeter.contains(PanelShortcut.withShift(KeyEvent.VK_N)), "Start no pauses");
        assertTrue(jmeter.contains(PanelShortcut.withShift(KeyEvent.VK_D)), "Debug on");
        for (PanelShortcut shortcut : PanelShortcut.values()) {
            assertFalse(jmeter.contains(shortcut.keyStroke()), shortcut + " " + shortcut.hint());
        }
    }

    @Test
    void everyShortcutHasItsOwnKeyAndReadableHint() {
        Set<KeyStroke> keys = new HashSet<>();
        for (PanelShortcut shortcut : PanelShortcut.values()) {
            assertTrue(keys.add(shortcut.keyStroke()), shortcut + " repeats a key");
            assertTrue((shortcut.keyStroke().getModifiers() & InputEvent.SHIFT_DOWN_MASK) != 0);
        }
        assertEquals(FeatherWandToolbar.toggleKeyStroke(), PanelShortcut.TOGGLE_PANEL.keyStroke());
        assertEquals(FeatherWandToolbar.viewKeyStroke(), PanelShortcut.AGENT_VIEW.keyStroke());
        assertEquals(FeatherWandToolbar.isMac() ? "\u2318\u21E7O" : "Ctrl+Shift+O",
                PanelShortcut.NEW_CONVERSATION.hint());
        assertTrue(PanelShortcut.CLEAR_QUEUE.hint().endsWith("Backspace"));
    }
}
