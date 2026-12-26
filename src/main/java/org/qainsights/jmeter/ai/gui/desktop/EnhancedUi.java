package org.qainsights.jmeter.ai.gui.desktop;

import java.awt.FlowLayout;
import java.awt.Window;
import java.awt.event.HierarchyEvent;
import java.awt.event.ItemListener;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import javax.swing.*;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.MainFrame;
import org.apache.jmeter.gui.action.ActionRouter;
import org.apache.jmeter.gui.action.LookAndFeelCommand;
import org.apache.jmeter.util.JMeterUtils;
import org.qainsights.jmeter.ai.gui.ds.DsButton;
import org.qainsights.jmeter.ai.gui.ds.DsCheckBox;
import org.qainsights.jmeter.ai.gui.ds.DsToast;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.utils.UserPropertiesWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** One controller per JMeter frame. All Swing changes run on the EDT. */
public final class EnhancedUi {
    private static final Logger log = LoggerFactory.getLogger(EnhancedUi.class);
    private static final String KEY = EnhancedUi.class.getName();
    private final MainFrame frame;
    private final JToggleButton toggle = new JToggleButton("Enhanced UI");
    private final DsButton settings = new DsButton("Appearance", DsButton.Kind.GHOST).compact();
    private final LastRunPanel results;
    private Appearance appearance;
    private Workspace workspace;
    private Appearance pendingZoom;
    private final Timer zoomTimer = new Timer(90, event -> change(true, pendingZoom, true));

    public static void install(MainFrame frame) {
        if (frame.getRootPane().getClientProperty(KEY) == null) {
            EnhancedUi ui = new EnhancedUi(frame);
            frame.getRootPane().putClientProperty(KEY, ui);
            if (JMeterUtils.getPropDefault(Appearance.PREFIX, false)) {
                ui.change(true, ui.appearance, false);
            }
        }
    }

    public static EnhancedUi current() {
        GuiPackage gui = GuiPackage.getInstance();
        if (gui == null || gui.getMainFrame() == null) {
            return null;
        }
        return (EnhancedUi) gui.getMainFrame().getRootPane().getClientProperty(KEY);
    }

    private EnhancedUi(MainFrame frame) {
        this.frame = frame;
        zoomTimer.setRepeats(false);
        appearance = Appearance.read(JMeterUtils::getProperty, ThemeColors.isDark());
        results = new LastRunPanel(frame.getTree());
        toggle.setToolTipText("Feather Wand · Refresh JMeter’s interface");
        toggle.addActionListener(event -> change(toggle.isSelected(), appearance, true));
        settings.addActionListener(event -> edit(frame));
        settings.setVisible(false);
        var menu = frame.getJMenuBar();
        menu.add(Box.createHorizontalGlue());
        menu.add(settings);
        menu.add(toggle);
        menu.add(Box.createHorizontalStrut(UiTokens.SPACE_2));
        menu.revalidate();
        // JMeter installs the selected native theme even if the user declines
        // its restart prompt. Release our decorations before that happens.
        java.awt.event.ActionListener nativeTheme = event -> {
            if (workspace != null) change(false, appearance, true);
        };
        ActionRouter.getInstance().addPreActionListener(LookAndFeelCommand.class, nativeTheme);
        frame.addWindowListener(new WindowAdapter() {
            @Override public void windowClosed(WindowEvent event) {
                ActionRouter.getInstance().removePreActionListener(LookAndFeelCommand.class, nativeTheme);
                results.close();
                change(false, appearance, false);
            }
        });
    }

    public JComponent controls() {
        var panel = new JPanel(new FlowLayout(FlowLayout.TRAILING, UiTokens.SPACE_1, 0));
        panel.setOpaque(false);
        var check = new DsCheckBox("", workspace != null);
        check.getAccessibleContext().setAccessibleName("Enhanced UI");
        var edit = new DsButton("Appearance…", DsButton.Kind.OUTLINED).compact();
        edit.setEnabled(check.isSelected());
        edit.addActionListener(event -> edit(SwingUtilities.getWindowAncestor(edit)));
        check.addActionListener(event -> change(check.isSelected(), appearance, true));
        ItemListener sync = event -> {
            check.setSelected(toggle.isSelected());
            edit.setEnabled(toggle.isSelected());
        };
        panel.addHierarchyListener(event -> {
            if ((event.getChangeFlags() & HierarchyEvent.DISPLAYABILITY_CHANGED) == 0) return;
            if (panel.isDisplayable()) {
                toggle.addItemListener(sync);
                check.setSelected(toggle.isSelected());
                edit.setEnabled(toggle.isSelected());
            } else {
                toggle.removeItemListener(sync);
            }
        });
        panel.add(edit);
        panel.add(check);
        return panel;
    }

    private void edit(Window owner) {
        new AppearanceDialog(owner, appearance, next -> change(true, next, true)).setVisible(true);
    }

    private void zoom(int step) {
        pendingZoom = (zoomTimer.isRunning() ? pendingZoom : appearance).zoomed(step);
        zoomTimer.restart();
    }

    private void change(boolean enabled, Appearance next, boolean save) {
        zoomTimer.stop();
        if (enabled && workspace != null && appearance.equals(next)) return;
        try {
            if (enabled) {
                if (workspace != null) workspace.detach();
                workspace = new Workspace(frame, next, results, workspace);
                workspace.apply(this::zoom, () -> edit(frame));
            } else if (workspace != null) {
                workspace.close();
                workspace = null;
            }
            appearance = next;
        } catch (RuntimeException | LinkageError failure) {
            log.warn("Could not refresh Enhanced UI", failure);
            if (workspace != null) {
                workspace.close();
                workspace = null;
            }
            DsToast.warning(frame, "Enhanced UI could not be applied. See the JMeter log.");
        }
        toggle.setSelected(workspace != null);
        settings.setVisible(workspace != null);
        frame.revalidate();
        frame.repaint();
        if (save) {
            try {
                UserPropertiesWriter.apply(UserPropertiesWriter.resolve(), appearance.properties(workspace != null));
            } catch (IOException | RuntimeException failure) {
                log.warn("Could not save JMeter appearance", failure);
                DsToast.warning(frame, "Appearance applies to this session. Could not save user.properties.");
            }
        }
    }
}
