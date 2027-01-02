package org.qainsights.jmeter.ai.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mockStatic;

import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import org.apache.jmeter.gui.action.KeyStrokes;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.qainsights.jmeter.ai.gui.ds.DsToast;
import org.qainsights.jmeter.ai.utils.AiConfig;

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

    @Test
    void aKeyThatSuperKeyAlreadyHasIsNotAdvertised() {
        String placement = CommandCenterConfig.EXACT_SHORTCUT_PREFIX
                + CommandCenterConfig.toPropertyString(PanelShortcut.PLACEMENT.keyStroke());
        try (MockedStatic<AiConfig> config = mockStatic(AiConfig.class)) {
            config.when(() -> AiConfig.getProperty(anyString(), anyString())).thenAnswer(call -> call.getArgument(1));
            assertFalse(PanelShortcut.PLACEMENT.takenBySuperKey());
            assertEquals("Pop out (" + PanelShortcut.PLACEMENT.keyText() + ")", PanelShortcut.PLACEMENT.tooltip("Pop out"));

            config.when(() -> AiConfig.getProperty(eq(CommandCenterConfig.SHORTCUT_KEY), anyString())).thenReturn(placement);
            assertTrue(PanelShortcut.PLACEMENT.takenBySuperKey());
            assertEquals("Pop out", PanelShortcut.PLACEMENT.tooltip("Pop out"));
            assertEquals("", PanelShortcut.PLACEMENT.hint());
            assertFalse(PanelShortcut.NEW_CONVERSATION.takenBySuperKey());

            config.when(() -> AiConfig.getProperty(eq(CommandCenterConfig.ENABLED_KEY), anyString())).thenReturn("false");
            assertFalse(PanelShortcut.PLACEMENT.takenBySuperKey(), "Super Key is off, so the panel gets the key");
        }
    }

    @Test
    void theSeparateSuperKeyPluginKeepsItsKeyToo() {
        try (MockedStatic<CommandCenterConfig> config = mockStatic(CommandCenterConfig.class, CALLS_REAL_METHODS);
                MockedStatic<AiConfig> properties = mockStatic(AiConfig.class)) {
            properties.when(() -> AiConfig.getProperty(anyString(), anyString())).thenAnswer(call -> call.getArgument(1));
            config.when(CommandCenterConfig::isStandaloneSuperKeyPresent).thenReturn(true);
            assertFalse(PanelShortcut.NEW_CONVERSATION.takenBySuperKey());

            properties.when(() -> AiConfig.getProperty(eq("jmeter.superkey.custom.shortcut"), anyString()))
                    .thenReturn("ctrl+shift+o");
            assertTrue(PanelShortcut.NEW_CONVERSATION.takenBySuperKey());
            assertFalse(PanelShortcut.PLACEMENT.takenBySuperKey());
        }
    }

    @Test
    void superKeySettingsRefuseAKeyThatThePanelUses() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            try (MockedStatic<AiConfig> config = mockStatic(AiConfig.class);
                    MockedStatic<DsToast> toast = mockStatic(DsToast.class)) {
                config.when(() -> AiConfig.getProperty(anyString(), anyString())).thenAnswer(call -> call.getArgument(1));
                var dialog = new CommandCenterSettingsDialog(null, Path.of("unused"));
                try {
                    JTextField field = shortcutField(dialog.getContentPane());
                    String before = field.getText();

                    press(field, PanelShortcut.NEW_CONVERSATION.keyStroke());
                    assertEquals(before, field.getText());
                    toast.verify(() -> DsToast.error(any(), contains("already New conversation")));

                    press(field, PanelShortcut.PALETTE.keyStroke());
                    assertEquals(PanelShortcut.PALETTE.hint(), field.getText(), "the palette opens Super Key anyway");
                } finally {
                    dialog.dispose();
                }
            }
        });
    }

    private static void press(JTextField field, KeyStroke key) {
        for (var listener : field.getKeyListeners()) {
            listener.keyPressed(new KeyEvent(field, KeyEvent.KEY_PRESSED, 0, key.getModifiers(), key.getKeyCode(),
                    KeyEvent.CHAR_UNDEFINED));
        }
    }

    private static JTextField shortcutField(Container parent) {
        for (Component child : parent.getComponents()) {
            if (child instanceof JTextField field
                    && "Global shortcut".equals(field.getAccessibleContext().getAccessibleName())) {
                return field;
            }
            if (child instanceof Container container) {
                JTextField found = shortcutField(container);
                if (found != null) return found;
            }
        }
        return null;
    }
}
