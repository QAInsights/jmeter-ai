package org.qainsights.jmeter.ai.gui.desktop;

import java.awt.BorderLayout;
import javax.swing.*;
import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.gui.SidePanelDock;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

import static org.junit.jupiter.api.Assertions.*;

class MacAppearanceControlsTest {
    @Test
    void nativeCommandsFollowTheToolbarEvenWhenHiddenOrRebuilt() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var toolbar = new JToolBar();
            var toggle = new JToggleButton();
            var content = new JPanel(new BorderLayout());
            var workspace = new JPanel(new BorderLayout());
            workspace.add(toolbar, BorderLayout.NORTH);
            content.add(workspace, BorderLayout.CENTER);
            var menuBar = new JMenuBar();
            var options = menuBar.add(new JMenu("Opciones"));
            options.setName("option");
            var palette = new JButton();
            var settings = new JButton();
            palette.addActionListener(event -> palette.setText("opened"));
            toolbar.addSeparator();
            MacAppearanceControls.install(content, menuBar, toolbar, new JButton(), palette, settings, toggle);
            assertSame(toggle.getParent(), settings.getParent());
            var dock = SidePanelDock.dock(content, new JPanel(), 0.7, 1000);
            assertSame(workspace, dock.getLeftComponent());
            assertSame(workspace, MacAppearanceControls.workspaceOf(toolbar));
            content.setSize(1000, 600);
            content.doLayout();
            toolbar.getParent().doLayout();
            toggle.getParent().doLayout();
            var right = SwingUtilities.convertPoint(toggle, toggle.getWidth(), 0, content);
            assertEquals(content.getWidth() - UiTokens.SPACE_2, right.x);
            assertTrue(right.y < dock.getY());
            var menu = (JMenu) options.getItem(1);
            var enabled = menu.getItem(0);
            var appearance = menu.getItem(1);
            assertFalse(appearance.isEnabled());
            toolbar.setVisible(false);
            enabled.doClick(0);
            assertTrue(toggle.isSelected());
            assertTrue(appearance.isEnabled());
            appearance.doClick(0);
            assertEquals("opened", palette.getText());
            toggle.doClick(0);
            assertFalse(enabled.isSelected());
            assertFalse(appearance.isEnabled());
            toolbar.removeAll();
            toolbar.addSeparator();
            SidePanelDock.undock(dock);
            assertTrue(SwingUtilities.isDescendingFrom(toggle, content));
            assertSame(content, workspace.getParent());
            var header = toolbar.getParent();
            assertTrue(header.isVisible());
            content.remove(workspace);
            assertFalse(header.isVisible());
            content.add(workspace, BorderLayout.CENTER);
            assertTrue(header.isVisible());
        });
    }
}
