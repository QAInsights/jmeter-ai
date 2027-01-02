package org.qainsights.jmeter.ai.gui;

import org.apache.jmeter.util.JMeterUtils;
import org.junit.jupiter.api.Test;

import javax.swing.Action;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JRootPane;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class FeatherWandToolbarTest {

    @Test
    void toggleTooltip_containsBrandName() {
        // OS variance: the shortcut suffix branches on isMac() (⌘⇧A on macOS,
        // Ctrl+Shift+A elsewhere); only the platform-independent prefix is asserted.
        String tip = FeatherWandToolbar.toggleTooltip();
        assertTrue(tip.startsWith("Feather Wand"));
        assertFalse(tip.contains("FeatherWand"));
    }

    @Test
    void isMac_matchesOsNameProperty() {
        boolean expected = System.getProperty("os.name", "").toLowerCase().contains("mac");
        assertEquals(expected, FeatherWandToolbar.isMac());
    }

    @Test
    void installToggleBinding_registersStrokeAndInvokesToggle() throws Exception {
        AtomicBoolean toggled = new AtomicBoolean(false);
        SwingUtilities.invokeAndWait(() -> {
            JRootPane root = new JRootPane();
            FeatherWandToolbar.installToggleBinding(root, () -> toggled.set(true));

            Object key = root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                    .get(FeatherWandToolbar.toggleKeyStroke());
            assertNotNull(key, "toggle keystroke must be bound on the root pane");

            Action action = root.getActionMap().get(key);
            assertNotNull(action, "bound key must map to an action");
            action.actionPerformed(new ActionEvent(root, ActionEvent.ACTION_PERFORMED, "toggle"));
        });
        assertTrue(toggled.get(), "invoking the bound action must run the toggle");
    }

    @Test
    void installToggleBinding_nullSafe() {
        assertDoesNotThrow(() -> FeatherWandToolbar.installToggleBinding(null, () -> { }));
        assertDoesNotThrow(() -> FeatherWandToolbar.installToggleBinding(new JRootPane(), null));
    }

    @Test
    void toggleKeyStroke_isShiftAWithMenuShortcut() {
        KeyStroke ks = FeatherWandToolbar.toggleKeyStroke();
        assertEquals(KeyEvent.VK_A, ks.getKeyCode());
        assertTrue((ks.getModifiers() & InputEvent.SHIFT_DOWN_MASK) != 0
                || (ks.getModifiers() & InputEvent.SHIFT_MASK) != 0);
    }

    @Test
    void viewKeyStrokeAndHintUseShiftJ() {
        KeyStroke ks = FeatherWandToolbar.viewKeyStroke();
        assertEquals(KeyEvent.VK_J, ks.getKeyCode());
        assertTrue((ks.getModifiers() & InputEvent.SHIFT_DOWN_MASK) != 0
                || (ks.getModifiers() & InputEvent.SHIFT_MASK) != 0);
        assertEquals(FeatherWandToolbar.isMac() ? "\u2318\u21E7J" : "Ctrl+Shift+J",
                FeatherWandToolbar.viewShortcutHint());
    }

    @Test
    void installViewBinding_registersStrokeAndInvokesSwitch() throws Exception {
        AtomicBoolean switched = new AtomicBoolean(false);
        SwingUtilities.invokeAndWait(() -> {
            JRootPane root = new JRootPane();
            FeatherWandToolbar.installViewBinding(root, () -> switched.set(true));
            Object key = root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                    .get(FeatherWandToolbar.viewKeyStroke());
            assertNotNull(key);
            Action action = root.getActionMap().get(key);
            assertNotNull(action);
            action.actionPerformed(new ActionEvent(root, ActionEvent.ACTION_PERFORMED, "view"));
        });
        assertTrue(switched.get());
    }

    @Test
    void isFeatherWandButton_matchesActionCommand() {
        JButton button = new JButton();
        button.setActionCommand(FeatherWandToolbar.TOGGLE_ACTION);
        assertTrue(FeatherWandToolbar.isFeatherWandButton(button));
    }

    @Test
    void isFeatherWandButton_matchesNewAndLegacyTooltip() {
        JButton modern = new JButton();
        modern.setToolTipText("Feather Wand (Ctrl+Shift+A)");
        assertTrue(FeatherWandToolbar.isFeatherWandButton(modern));

        JButton legacy = new JButton();
        legacy.setToolTipText("Toggle FeatherWand Panel");
        assertTrue(FeatherWandToolbar.isFeatherWandButton(legacy));
    }

    @Test
    void buttonsKeepTheirOrderAndSurviveALanguageChange() throws Exception {
        var toolbar = new javax.swing.JToolBar();
        JButton start = new JButton();
        start.setActionCommand("start");
        toolbar.add(start);
        JButton terminal = new JButton("terminal");
        JButton chat = new JButton("chat");
        JButton superKey = new JButton("super key");
        java.util.Locale locale = JMeterUtils.getLocale();
        Runnable[] remove = new Runnable[3];
        try {
            SwingUtilities.invokeAndWait(() -> {
                remove[0] = FeatherWandToolbar.install(toolbar, terminal, FeatherWandToolbar.Slot.TERMINAL);
                remove[1] = FeatherWandToolbar.install(toolbar, chat, FeatherWandToolbar.Slot.CHAT);
                remove[2] = FeatherWandToolbar.install(toolbar, superKey, FeatherWandToolbar.Slot.SUPER_KEY);
                assertArrayEquals(new Object[] {superKey, chat, terminal, start}, toolbar.getComponents());

                // JMeterToolBar does this from its own listener, then adds its buttons back.
                toolbar.removeAll();
                toolbar.add(start);
                JMeterUtils.setLocale(java.util.Locale.GERMAN);
            });
            SwingUtilities.invokeAndWait(() -> assertArrayEquals(
                    new Object[] {superKey, chat, terminal, start}, toolbar.getComponents()));
            SwingUtilities.invokeAndWait(() -> {
                // Turned off while the language change is still waiting to restore it.
                toolbar.removeAll();
                toolbar.add(start);
                JMeterUtils.setLocale(java.util.Locale.FRENCH);
                remove[2].run();
            });
            SwingUtilities.invokeAndWait(() -> assertArrayEquals(
                    new Object[] {chat, terminal, start}, toolbar.getComponents(), "a button turned off stays off"));
        } finally {
            for (Runnable cleanup : remove) {
                if (cleanup != null) {
                    cleanup.run();
                }
            }
            JMeterUtils.setLocale(locale == null ? java.util.Locale.ENGLISH : locale);
        }
    }

    @Test
    void isFeatherWandButton_rejectsUnrelated() {
        JButton other = new JButton();
        other.setToolTipText("Toggle AI CLI Terminal");
        other.setActionCommand("toggle_claude_code_panel");
        assertFalse(FeatherWandToolbar.isFeatherWandButton(other));
        assertFalse(FeatherWandToolbar.isFeatherWandButton(null));
    }

    @Test
    void cliTerminalLogoIsAvailableAtUiSizes() {
        for (int size : new int[] {16, 22, 32}) {
            String path = "/org/qainsights/jmeter/ai/featherwand-terminal-" + size + "x" + size + ".png";
            assertNotNull(org.qainsights.jmeter.ai.claudecode.ClaudeCodeMenuItem.class.getResource(path));
            javax.swing.ImageIcon icon =
                    org.qainsights.jmeter.ai.claudecode.ClaudeCodeMenuItem.getClaudeCodeIcon(size);
            assertEquals(size, icon.getIconWidth());
            assertEquals(size, icon.getIconHeight());
        }
    }
}
