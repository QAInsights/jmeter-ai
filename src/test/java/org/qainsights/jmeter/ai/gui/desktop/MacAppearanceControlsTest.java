package org.qainsights.jmeter.ai.gui.desktop;

import javax.swing.*;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MacAppearanceControlsTest {
    @Test
    void nativeCommandsFollowTheToolbarEvenWhenHiddenOrRebuilt() throws Exception {
        var toolbar = new JToolBar();
        var toggle = new JToggleButton();
        SwingUtilities.invokeAndWait(() -> {
            var menuBar = new JMenuBar();
            var options = menuBar.add(new JMenu("Opciones"));
            options.setName("option");
            var settings = new JButton();
            settings.addActionListener(event -> settings.setText("opened"));
            toolbar.addSeparator();
            MacAppearanceControls.install(menuBar, toolbar, new JButton(), settings, toggle);
            assertTrue(SwingUtilities.isDescendingFrom(toggle, toolbar));
            var menu = (JMenu) options.getItem(1);
            var enabled = menu.getItem(0);
            var appearance = menu.getItem(1);
            assertFalse(appearance.isEnabled());
            toolbar.setVisible(false);
            enabled.doClick(0);
            assertTrue(toggle.isSelected());
            assertTrue(appearance.isEnabled());
            appearance.doClick(0);
            assertEquals("opened", settings.getText());
            toggle.doClick(0);
            assertFalse(enabled.isSelected());
            assertFalse(appearance.isEnabled());
            toolbar.removeAll();
            toolbar.addSeparator();
        });
        SwingUtilities.invokeAndWait(() -> {
            assertTrue(SwingUtilities.isDescendingFrom(toggle, toolbar));
            assertEquals(2, toolbar.getComponentCount());
        });
    }
}
