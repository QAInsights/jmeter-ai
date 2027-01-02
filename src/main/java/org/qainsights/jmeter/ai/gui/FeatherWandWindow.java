package org.qainsights.jmeter.ai.gui;

import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.MainFrame;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.qainsights.jmeter.ai.gui.desktop.MacAppearanceControls;
import org.qainsights.jmeter.ai.telemetry.Telemetry;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;
import org.qainsights.jmeter.ai.utils.AiConfig;
import org.qainsights.jmeter.ai.utils.UserPropertiesWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.JDialog;
import javax.swing.JPanel;
import javax.swing.JRootPane;
import javax.swing.JSplitPane;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.WindowConstants;
import javax.swing.event.TreeModelEvent;
import javax.swing.event.TreeModelListener;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.GraphicsConfiguration;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Insets;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.beans.PropertyChangeListener;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

final class FeatherWandWindow {
    private static final Logger log = LoggerFactory.getLogger(FeatherWandWindow.class);
    private final MainFrame main;
    private final AiChatPanel panel;
    private final Runnable toggleShortcut;
    private final AgentViewLayout agentViewLayout;
    private final Timer saveTimer = new Timer(250, event -> saveFloatingBounds());
    private final PropertyChangeListener titleListener = event -> updateTitle();
    private final TreeModelListener planListener = new TreeModelListener() {
        @Override
        public void treeNodesChanged(TreeModelEvent event) {
            updateTitle();
        }

        @Override
        public void treeNodesInserted(TreeModelEvent event) {
            updateTitle();
        }

        @Override
        public void treeNodesRemoved(TreeModelEvent event) {
            updateTitle();
        }

        @Override
        public void treeStructureChanged(TreeModelEvent event) {
            updateTitle();
        }
    };
    private PanelPlacement placement = PanelPlacement.read(key -> AiConfig.getProperty(key, ""));
    private JSplitPane split;
    private JDialog floating;
    private Dimension originalMainMinimum;
    private boolean panelWasOpenBeforeAgentView;
    /** Feather Wand was closed and opened straight into Agent view, as {@link OpenView} asks. */
    private boolean openedInAgentView;

    static void applyMinimum(Window window, Dimension minimum) {
        Dimension target = minimum == null ? new Dimension(0, 0) : minimum;
        if (window.isMinimumSizeSet() && target.equals(window.getMinimumSize())) {
            return;
        }
        window.setMinimumSize(target);
    }

    FeatherWandWindow(MainFrame main, AiChatPanel panel, Runnable toggleShortcut) {
        this.main = main;
        this.panel = panel;
        this.toggleShortcut = toggleShortcut;
        agentViewLayout = new AgentViewLayout(main.getContentPane(), () -> {
            GuiPackage gui = GuiPackage.getInstance();
            if (gui == null || gui.getMainToolbar() == null) {
                return null;
            }
            return MacAppearanceControls.workspaceOf(gui.getMainToolbar());
        });
        saveTimer.setRepeats(false);
        panel.addPropertyChangeListener("minimumSize",
                event -> SwingUtilities.invokeLater(this::updatePlacementMinimum));
        main.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent event) {
                saveFloatingBounds();
            }
        });
    }

    boolean open() {
        if (isAgentView()) {
            panel.focusComposer();
            return true;
        }
        if (isClosed() && OpenView.configured() == OpenView.AGENT && enterAgentView()) {
            return true;
        }
        return openPanel();
    }

    private boolean isClosed() {
        return split == null && floating == null && !isAgentView();
    }

    /** Shows the chat panel docked or floating, whatever view Feather Wand is set to open in. */
    private boolean openPanel() {
        if (floating != null) {
            floating.toFront();
        } else if (split == null) {
            if (placement.floating()) {
                popOut();
            } else if (!attachToMain()) {
                return false;
            }
        }
        panel.focusComposer();
        return true;
    }

    void toggle() {
        if (openedInAgentView) {
            if (panel.confirmQueueDiscard()) {
                ViewCrossfade.run(main, () -> leaveAgentView(false));
                Telemetry.record(TelemetryFeature.PANEL_CLOSE);
            }
        } else if (isAgentView()) {
            toggleView();
        } else if (split == null) {
            open();
        } else if (panel.confirmQueueDiscard()) {
            detachFromMain();
            Telemetry.record(TelemetryFeature.PANEL_CLOSE);
        }
    }

    private boolean attachToMain() {
        originalMainMinimum = main.isMinimumSizeSet() ? main.getMinimumSize() : null;
        panel.configurePanelPlacement(this::togglePlacement, this::toggleView, false);
        split = SidePanelDock.dock(main.getContentPane(), panel, 0.7, main.getWidth(), true);
        if (split == null) {
            return false;
        }
        split.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent event) {
                SidePanelDock.keepRightMinimum((JSplitPane) event.getComponent());
            }
        });
        updatePlacementMinimum();
        main.revalidate();
        main.repaint();
        return true;
    }

    private void detachFromMain() {
        panel.hideFromDock(split);
        split = null;
        applyMinimum(main, originalMainMinimum);
    }

    private void togglePlacement() {
        if (isAgentView()) {
            return;
        }
        if (floating != null) {
            dock();
        } else if (split != null) {
            detachFromMain();
            popOut();
            saveFloatingBounds();
            Telemetry.record(TelemetryFeature.PANEL_POP_OUT);
            panel.focusComposer();
        }
    }

    static final String FLOATING_WINDOW_KEY = "feather-wand-floating-window";

    private void popOut() {
        floating = new JDialog(main, "Feather Wand", Dialog.ModalityType.MODELESS);
        floating.setUndecorated(false);
        floating.getRootPane().setWindowDecorationStyle(JRootPane.NONE);
        floating.getRootPane().putClientProperty(FLOATING_WINDOW_KEY, Boolean.TRUE);
        floating.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        floating.setContentPane(panel);
        panel.configurePanelPlacement(this::togglePlacement, this::toggleView, true);
        FeatherWandToolbar.installToggleBinding(floating.getRootPane(), toggleShortcut);
        FeatherWandToolbar.installViewBinding(floating.getRootPane(), this::toggleView);
        floating.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent event) {
                dock();
            }
        });
        floating.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentMoved(ComponentEvent event) {
                scheduleSave(event);
            }

            @Override
            public void componentResized(ComponentEvent event) {
                scheduleSave(event);
            }
        });
        GuiPackage gui = GuiPackage.getInstance();
        JMeterTreeModel model = gui == null ? null : gui.getTreeModel();
        if (model != null) {
            model.addTreeModelListener(planListener);
        }
        main.addPropertyChangeListener("title", titleListener);
        updateTitle();

        GraphicsConfiguration ownerScreen = main.getGraphicsConfiguration();
        floating.pack();
        Insets frameInsets = floating.getInsets();
        Dimension preferred = floating.getSize();
        preferred.width = Math.max(preferred.width,
                panel.preferredFloatingWidth() + frameInsets.left + frameInsets.right);
        Rectangle fallback = PanelPlacement.initialBounds(preferred, workArea(ownerScreen));
        int minimumWidth = floatingMinimumWidth();
        Rectangle bounds = PanelPlacement.visibleBounds(placement.bounds(), fallback, screens(ownerScreen), minimumWidth);
        Dimension minimum = floating.getMinimumSize();
        floating.setMinimumSize(new Dimension(minimumWidth, Math.min(minimum.height, bounds.height)));
        floating.setBounds(bounds);
        floating.setBackground(panel.getBackground());
        floating.getRootPane().setBackground(panel.getBackground());
        floating.setVisible(true);
    }

    private int floatingMinimumWidth() {
        Insets insets = floating.getInsets();
        return panel.getMinimumSize().width + insets.left + insets.right;
    }

    private void updatePlacementMinimum() {
        if (isAgentView()) {
            Dimension minimum = originalMainMinimum == null ? new Dimension() : new Dimension(originalMainMinimum);
            Insets frameInsets = main.getInsets();
            Insets contentInsets = main.getContentPane().getInsets();
            Dimension panelMinimum = panel.getMinimumSize();
            minimum.width = Math.max(minimum.width, panelMinimum.width
                    + frameInsets.left + frameInsets.right + contentInsets.left + contentInsets.right);
            minimum.height = Math.max(minimum.height, panelMinimum.height
                    + frameInsets.top + frameInsets.bottom + contentInsets.top + contentInsets.bottom);
            applyMinimum(main, minimum);
            agentViewLayout.fitPanel();
        } else if (split != null) {
            Dimension minimum = originalMainMinimum == null ? new Dimension() : new Dimension(originalMainMinimum);
            Insets frameInsets = main.getInsets();
            Insets contentInsets = main.getContentPane().getInsets();
            Insets splitInsets = split.getInsets();
            minimum.width = Math.max(minimum.width, panel.getMinimumSize().width + split.getDividerSize()
                    + splitInsets.left + splitInsets.right
                    + frameInsets.left + frameInsets.right + contentInsets.left + contentInsets.right);
            applyMinimum(main, minimum);
            SidePanelDock.keepRightMinimum(split);
        } else if (floating != null) {
            int minimumWidth = floatingMinimumWidth();
            if (floating.getMinimumSize().width != minimumWidth) {
                Rectangle bounds = floatingBounds();
                floating.setMinimumSize(new Dimension(minimumWidth, floating.getMinimumSize().height));
                if (bounds.width < minimumWidth) {
                    floating.setBounds(PanelPlacement.visibleBounds(bounds, bounds,
                            screens(floating.getGraphicsConfiguration()), minimumWidth));
                }
            }
        }
    }

    private static List<Rectangle> screens(GraphicsConfiguration ownerScreen) {
        List<Rectangle> screens = new ArrayList<>();
        screens.add(workArea(ownerScreen));
        for (GraphicsDevice device : GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices()) {
            GraphicsConfiguration screen = device.getDefaultConfiguration();
            if (!screen.equals(ownerScreen)) {
                screens.add(workArea(screen));
            }
        }
        return screens;
    }

    private static Rectangle workArea(GraphicsConfiguration screen) {
        Rectangle bounds = screen.getBounds();
        Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(screen);
        return new Rectangle(bounds.x + insets.left, bounds.y + insets.top,
                bounds.width - insets.left - insets.right, bounds.height - insets.top - insets.bottom);
    }

    private void updateTitle() {
        if (floating == null) {
            return;
        }
        GuiPackage gui = GuiPackage.getInstance();
        JMeterTreeModel model = gui == null ? null : gui.getTreeModel();
        if (model == null) {
            return;
        }
        Object root = model.getRoot();
        Object plan = model.getChildCount(root) == 0 ? null : model.getChild(root, 0);
        String name = plan instanceof JMeterTreeNode ? ((JMeterTreeNode) plan).getName() : "";
        floating.setTitle("Feather Wand - " + (name == null || name.isBlank() ? "Test Plan" : name));
    }

    private void dock() {
        Rectangle bounds = closeFloatingWindow();
        if (bounds == null) {
            return;
        }
        if (!attachToMain()) {
            popOut();
            return;
        }
        save(new PanelPlacement(false, bounds));
        Telemetry.record(TelemetryFeature.PANEL_DOCK);
        main.toFront();
        panel.focusComposer();
    }

    private Rectangle closeFloatingWindow() {
        JDialog previous = floating;
        if (previous == null) {
            return null;
        }
        Rectangle bounds = floatingBounds();
        previous.setVisible(false);
        panel.preserveUndoOnRemoval(() -> previous.setContentPane(new JPanel()));
        saveTimer.stop();
        floating = null;
        GuiPackage gui = GuiPackage.getInstance();
        JMeterTreeModel model = gui == null ? null : gui.getTreeModel();
        if (model != null) {
            model.removeTreeModelListener(planListener);
        }
        main.removePropertyChangeListener("title", titleListener);
        previous.dispose();
        return bounds;
    }

    boolean isAgentView() {
        return agentViewLayout.isActive();
    }

    boolean enterAgentView() {
        if (isAgentView()) {
            panel.focusComposer();
            return true;
        }
        if (!agentViewLayout.canEnter()) {
            log.warn("Could not enter Feather Wand Agent view because the JMeter workspace is unavailable");
            return false;
        }
        boolean opening = isClosed() && OpenView.configured() == OpenView.AGENT;

        GuiPackage gui = GuiPackage.getInstance();
        if (gui != null) {
            try {
                gui.updateCurrentNode();
            } catch (RuntimeException e) {
                log.warn("Could not flush the current JMeter editor before entering Agent view", e);
            }
        }

        Dimension returnMinimum = split != null
                ? originalMainMinimum == null ? null : new Dimension(originalMainMinimum)
                : main.isMinimumSizeSet() ? main.getMinimumSize() : null;
        panelWasOpenBeforeAgentView = split != null || floating != null;
        if (split != null) {
            detachFromMain();
        }
        if (floating != null) {
            saveFloatingBounds();
            closeFloatingWindow();
        }
        originalMainMinimum = returnMinimum;

        if (!agentViewLayout.enter(panel)) {
            log.warn("Could not replace the JMeter workspace with Feather Wand Agent view");
            applyMinimum(main, originalMainMinimum);
            if (panelWasOpenBeforeAgentView) {
                openPanel();
            }
            return false;
        }
        openedInAgentView = opening;
        panel.setAgentView(true, this::toggleView);
        main.validate();
        updatePlacementMinimum();
        main.revalidate();
        main.repaint();
        panel.focusComposer();
        Telemetry.record(TelemetryFeature.AGENT_VIEW_OPEN);
        return true;
    }

    /**
     * Returns to JMeter with the panel as it was before Agent view. When Feather Wand opened straight in
     * Agent view there is no earlier state, and hiding the panel would leave no way to reach it.
     */
    boolean exitAgentView() {
        return leaveAgentView(panelWasOpenBeforeAgentView || openedInAgentView);
    }

    private boolean leaveAgentView(boolean showPanel) {
        if (!isAgentView()) {
            return false;
        }
        boolean[] restored = {false};
        panel.preserveUndoOnRemoval(() -> restored[0] = agentViewLayout.exit());
        if (!restored[0]) {
            log.warn("Could not restore the JMeter workspace after Agent view");
            return false;
        }
        openedInAgentView = false;
        GuiPackage gui = GuiPackage.getInstance();
        if (gui != null) {
            try {
                gui.updateCurrentGui();
            } catch (RuntimeException e) {
                log.warn("Could not refresh the current JMeter editor after Agent view", e);
            }
        }
        panel.setAgentView(false, null);
        applyMinimum(main, originalMainMinimum);
        if (showPanel) {
            openPanel();
        }
        main.validate();
        agentViewLayout.settleSplit();
        main.revalidate();
        main.repaint();
        Telemetry.record(TelemetryFeature.IDE_VIEW_OPEN);
        return true;
    }

    void toggleView() {
        if (isAgentView()) {
            ViewCrossfade.run(main, this::exitAgentView);
        } else {
            ViewCrossfade.run(main, this::enterAgentView);
        }
    }

    private void scheduleSave(ComponentEvent event) {
        if (event.getComponent() == floating) {
            saveTimer.restart();
        }
    }

    private void saveFloatingBounds() {
        if (floating != null) {
            save(new PanelPlacement(true, floatingBounds()));
        }
    }

    private Rectangle floatingBounds() {
        Rectangle bounds = floating.getBounds();
        if (floating.isShowing() && Toolkit.getDefaultToolkit().getClass().getName().equals("sun.awt.X11.XToolkit")) {
            // X11 reports native frame insets in device pixels even when Swing is scaled.
            Point content = floating.getContentPane().getLocationOnScreen();
            Insets insets = floating.getInsets();
            var scale = floating.getGraphicsConfiguration().getDefaultTransform();
            bounds.setLocation(content.x - (int) Math.round(insets.left / scale.getScaleX()),
                    content.y - (int) Math.round(insets.top / scale.getScaleY()));
        }
        return bounds;
    }

    private void save(PanelPlacement state) {
        if (state.equals(placement)) {
            return;
        }
        placement = state;
        try {
            UserPropertiesWriter.apply(UserPropertiesWriter.resolve(), state.properties());
        } catch (IOException | RuntimeException e) {
            log.warn("Could not save Feather Wand window placement", e);
        }
    }
}
