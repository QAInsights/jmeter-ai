package org.qainsights.jmeter.ai.gui.desktop;

import java.awt.BorderLayout;
import java.awt.Container;
import java.awt.event.HierarchyEvent;
import javax.swing.*;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/** The macOS screen menu bar exports menus, but drops arbitrary Swing buttons. */
public final class MacAppearanceControls extends JPanel {
    private final Container workspace;
    private final JToolBar toolbar;
    private final JComponent group;
    private boolean editorAttached = true;
    private boolean toolbarWasVisible;

    private MacAppearanceControls(JToolBar toolbar, JButton mode, JButton palette, JButton settings,
                               JToggleButton toggle, JComponent shortcuts) {
        super(new BorderLayout());
        workspace = toolbar.getParent();
        this.toolbar = toolbar;
        add(toolbar, BorderLayout.CENTER);
        var group = Box.createHorizontalBox();
        group.add(Box.createHorizontalStrut(UiTokens.SPACE_2));
        if (shortcuts != null) {
            group.add(shortcuts);
        } else {
            group.add(mode);
            group.add(palette);
            group.add(settings);
            group.add(toggle);
        }
        group.add(Box.createHorizontalStrut(UiTokens.SPACE_2));
        add(group, BorderLayout.EAST);
        this.group = group;
    }

    /**
     * JMeter's toolbar ends with the run time, error count and active threads. In a narrow window the
     * shortcuts give way first, moving into More, so a running test stays readable.
     */
    @Override public void doLayout() {
        super.doLayout();
        if (!toolbar.isVisible()) {
            return;
        }
        int room = getWidth() - toolbar.getPreferredSize().width;
        int width = Math.min(getWidth(),
                Math.max(group.getMinimumSize().width, Math.min(group.getPreferredSize().width, room)));
        group.setBounds(getWidth() - width, 0, width, getHeight());
        toolbar.setBounds(0, 0, getWidth() - width, getHeight());
    }

    /** The editor's commands leave with the editor; the shortcuts beside them work without it. */
    private void followEditor(boolean attached) {
        if (attached == editorAttached) {
            return;
        }
        editorAttached = attached;
        if (attached) {
            toolbar.setVisible(toolbarWasVisible);
        } else {
            toolbarWasVisible = toolbar.isVisible();
            toolbar.setVisible(false);
        }
        revalidate();
    }

    /** Agent View and Last run belong to the editor pane even when the toolbar spans the frame. */
    public static Container workspaceOf(JToolBar toolbar) {
        return toolbar.getParent() instanceof MacAppearanceControls header ? header.workspace : toolbar.getParent();
    }

    static void install(Container content, JMenuBar menuBar, JToolBar toolbar,
                        JButton mode, JButton palette, JButton settings, JToggleButton toggle) {
        install(content, menuBar, toolbar, mode, palette, settings, toggle, null);
    }

    static void install(Container content, JMenuBar menuBar, JToolBar toolbar,
                        JButton mode, JButton palette, JButton settings, JToggleButton toggle,
                        JComponent shortcuts) {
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
                appearance.addActionListener(event -> palette.doClick(0));
                menu.add(enabled);
                menu.add(appearance);
                options.addSeparator();
                options.add(menu);
                break;
            }
        }
        // SidePanelDock splits only the centre. Keep the right edge above the dock,
        // outside both the split and the toolbar contents JMeter rebuilds on locale changes.
        if (toolbar != null && content.getLayout() instanceof BorderLayout layout
                && layout.getLayoutComponent(content, BorderLayout.NORTH) == null) {
            var header = new MacAppearanceControls(toolbar, mode, palette, settings, toggle, shortcuts);
            content.add(header, BorderLayout.NORTH);
            // Agent View detaches the editor and log pane. Their native actions
            // must disappear with them, including the clickable warning count.
            header.workspace.addHierarchyListener(event -> {
                if ((event.getChangeFlags() & HierarchyEvent.PARENT_CHANGED) != 0) {
                    header.followEditor(SwingUtilities.isDescendingFrom(header.workspace, content));
                }
            });
            content.revalidate();
            content.repaint();
        }
    }
}
