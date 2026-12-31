package org.qainsights.jmeter.ai.gui;

import java.awt.Component;
import java.util.List;
import java.util.function.BiPredicate;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.tree.TreeNode;
import javax.swing.tree.TreePath;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.gui.util.MenuFactory;
import org.apache.jmeter.testelement.TestElement;
import org.qainsights.jmeter.ai.gui.ds.DsToast;
import org.qainsights.jmeter.ai.telemetry.Telemetry;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Inserts one or more JMeter elements into the live Test Plan tree from the Command Center.
 * <p>
 * Walks up from the currently selected node using {@link MenuFactory#canAddTo(JMeterTreeNode, TestElement)}
 * to find a valid parent, applies JMeter's naming policy, marks the plan dirty, expands the parent,
 * and selects the last inserted element.
 */
final class CommandCenterInjector {

    private static final Logger log = LoggerFactory.getLogger(CommandCenterInjector.class);

    private CommandCenterInjector() {
    }

    /** Inserts {@code count} copies of {@code className} into the live JMeter GUI on the EDT. */
    static boolean inject(String className, int count) {
        return injectBatch(List.of(className), count);
    }

    /** Inserts {@code count} copies of {@code className} on the EDT and returns how many were added. */
    static int injectCount(String className, int count) {
        return injectBatchCount(List.of(className), count);
    }

    /** Inserts {@code count} copies of each class in {@code classNames} (Pro multi-select basket). */
    static boolean injectBatch(List<String> classNames, int count) {
        if (classNames == null || classNames.isEmpty()) {
            return false;
        }
        int copies = Math.max(1, Math.min(100, count));
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(() -> injectBatchCount(classNames, copies));
            return true;
        }
        return injectBatchCount(classNames, copies) > 0;
    }

    /**
     * Inserts {@code count} copies of each class in {@code classNames} on the EDT and returns
     * the exact number of elements added to the Test Plan tree.
     */
    static int injectBatchCount(List<String> classNames, int count) {
        if (classNames == null || classNames.isEmpty()) {
            return 0;
        }
        int copies = Math.max(1, Math.min(100, count));
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(() -> injectBatchCount(classNames, copies));
            return 0;
        }
        GuiPackage gui = GuiPackage.getInstance();
        if (gui == null || gui.getTreeModel() == null) {
            log.warn("GuiPackage unavailable; cannot inject elements");
            return 0;
        }
        gui.updateCurrentNode();
        JMeterTreeNode startNode = gui.getCurrentNode();
        if (startNode == null && gui.getTreeModel().getRoot() instanceof JMeterTreeNode root) {
            startNode = root.getChildCount() > 0 && root.getChildAt(0) instanceof JMeterTreeNode plan
                    ? plan : root;
        }
        if (startNode == null) {
            restoreCurrentEditor(gui);
            notifyWarning(gui.getMainFrame(), "Select a Test Plan element first.");
            return 0;
        }

        JMeterTreeModel model = gui.getTreeModel();
        JMeterTreeNode lastInserted = null;
        int totalAdded = 0;

        for (String className : classNames) {
            if (className == null || className.isBlank()) {
                continue;
            }
            try {
                // Flush the visible editor before clearGui() reuses JMeter's shared editor component.
                // This must happen for every class/copy, not only once before the batch.
                gui.updateCurrentNode();
                TestElement probe = gui.createTestElement(className);
                if (probe == null) {
                    restoreCurrentEditor(gui);
                    log.warn("Could not instantiate JMeter element '{}'", className);
                    continue;
                }
                JMeterTreeNode parent = findValidParent(startNode, probe, MenuFactory::canAddTo);
                if (parent == null) {
                    restoreCurrentEditor(gui);
                    notifyWarning(gui.getMainFrame(),
                            "Cannot add " + probe.getName() + " under the current selection.");
                    continue;
                }
                for (int i = 0; i < copies; i++) {
                    if (i > 0) {
                        gui.updateCurrentNode();
                    }
                    TestElement instance = (i == 0) ? probe : gui.createTestElement(className);
                    if (instance == null) {
                        restoreCurrentEditor(gui);
                        continue;
                    }
                    JMeterTreeNode created = model.addComponent(instance, parent);
                    if (created == null) {
                        restoreCurrentEditor(gui);
                        continue;
                    }
                    if (gui.getNamingPolicy() != null) {
                        gui.getNamingPolicy().nameOnCreation(created);
                    }
                    // Match JMeter's AddToTree flow: select each new node before creating another.
                    // Otherwise the next updateCurrentNode() can flush the new element's default GUI
                    // state into the previously selected node and overwrite its user-configured fields.
                    revealAndSelect(gui, created);
                    lastInserted = created;
                    totalAdded++;
                }
            } catch (Exception e) {
                restoreCurrentEditor(gui);
                log.error("Failed to inject JMeter element '{}'", className, e);
            }
        }

        if (lastInserted != null) {
            gui.setDirty(true);
            revealAndSelect(gui, lastInserted);
            restoreCurrentEditor(gui);
            Telemetry.record(TelemetryFeature.COMMAND_CENTER_ADD_ELEMENT);
            return totalAdded;
        }
        restoreCurrentEditor(gui);
        return 0;
    }

    private static void restoreCurrentEditor(GuiPackage gui) {
        try {
            gui.updateCurrentGui();
        } catch (Exception e) {
            log.debug("Could not restore the current JMeter editor after injection", e);
        }
    }

    /**
     * Walks upward from {@code start} until a node accepts {@code element}, or returns {@code null}.
     * Package-private with predicate seam for unit testing without a live JMeter GUI.
     */
    static JMeterTreeNode findValidParent(
            JMeterTreeNode start,
            TestElement element,
            BiPredicate<JMeterTreeNode, TestElement> canAddTo) {
        JMeterTreeNode candidate = start;
        while (candidate != null) {
            if (canAddTo.test(candidate, element)) {
                return candidate;
            }
            TreeNode parent = candidate.getParent();
            candidate = parent instanceof JMeterTreeNode jmParent ? jmParent : null;
        }
        return null;
    }

    private static void revealAndSelect(GuiPackage gui, JMeterTreeNode node) {
        if (gui.getTreeListener() == null) {
            return;
        }
        JTree tree = gui.getTreeListener().getJTree();
        if (tree == null) {
            return;
        }
        TreeNode parent = node.getParent();
        if (parent instanceof JMeterTreeNode parentNode) {
            tree.expandPath(new TreePath(parentNode.getPath()));
        }
        TreePath path = new TreePath(node.getPath());
        tree.setSelectionPath(path);
        tree.scrollPathToVisible(path);
    }

    private static void notifyWarning(Component owner, String message) {
        if (owner != null) {
            DsToast.warning(owner, message);
        } else {
            log.warn(message);
        }
    }
}
