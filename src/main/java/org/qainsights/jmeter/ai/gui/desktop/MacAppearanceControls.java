package org.qainsights.jmeter.ai.gui.desktop;

import java.awt.event.ContainerAdapter;
import java.awt.event.ContainerEvent;
import javax.swing.*;

/** The macOS screen menu bar exports menus, but drops arbitrary Swing buttons. */
final class MacAppearanceControls {
    private MacAppearanceControls() {}

    static void install(JMenuBar menuBar, JToolBar toolbar, JButton mode, JButton settings, JToggleButton toggle) {
        for (var component : menuBar.getComponents()) {
            // JMeter names the Options menu by resource key in every locale.
            if (component instanceof JMenu options && "option".equals(options.getName())) {
                var menu = new JMenu("Feather Wand");
                var enabled = new JCheckBoxMenuItem("Enhanced UI", toggle.isSelected());
                var appearance = new JMenuItem("Appearance…");
                appearance.setEnabled(toggle.isSelected());
                toggle.addItemListener(event -> {
                    enabled.setSelected(toggle.isSelected());
                    appearance.setEnabled(toggle.isSelected());
                });
                enabled.addActionListener(event -> toggle.doClick(0));
                appearance.addActionListener(event -> settings.doClick(0));
                menu.add(enabled);
                menu.add(appearance);
                options.addSeparator();
                options.add(menu);
                break;
            }
        }
        if (toolbar == null) return;
        var group = Box.createHorizontalBox();
        group.add(mode);
        group.add(settings);
        group.add(toggle);
        insert(toolbar, group);
        // JMeter rebuilds the toolbar in place when the language changes.
        toolbar.addContainerListener(new ContainerAdapter() {
            @Override public void componentRemoved(ContainerEvent event) {
                if (event.getChild() == group) {
                    SwingUtilities.invokeLater(() -> {
                        if (group.getParent() == null) insert(toolbar, group);
                    });
                }
            }
        });
    }

    private static void insert(JToolBar toolbar, Box group) {
        // Keep the icons near the file actions even when chat narrows the window.
        int index = 0;
        for (var component : toolbar.getComponents()) {
            if (component instanceof JToolBar.Separator) {
                index = toolbar.getComponentIndex(component) + 1;
                break;
            }
        }
        toolbar.add(group, index);
        toolbar.revalidate();
        toolbar.repaint();
    }
}
