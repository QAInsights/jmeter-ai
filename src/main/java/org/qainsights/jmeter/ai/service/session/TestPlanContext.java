package org.qainsights.jmeter.ai.service.session;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.testelement.TestPlan;
import org.apache.jorphan.collections.HashTree;

/**
 * Captures the identity of the active JMeter test plan so chat sessions can be
 * grouped per test plan in the sidebar.
 */
public record TestPlanContext(String key, String displayName) {

    public static final TestPlanContext NONE = new TestPlanContext("", "");

    private static final Map<JMeterTreeNode, String> UNSAVED_PLAN_KEYS = new WeakHashMap<>();

    public TestPlanContext {
        key = key == null ? "" : key.trim();
        displayName = displayName == null ? "" : displayName.trim();
    }

    public boolean isPresent() {
        return !key.isEmpty();
    }

    /**
     * Resolves the currently open JMeter test plan from {@link GuiPackage}.
     * Safe to call in headless tests (returns {@link #NONE} when no GUI is active).
     */
    public static TestPlanContext current() {
        return current(false);
    }

    /** Resolves a run's plan identity even for a new, untitled test plan. */
    public static TestPlanContext currentForRun() {
        return current(true);
    }

    /** Rebinds the captured identity after restoring the same unsaved plan into a new tree node. */
    public void restoreUnsavedIdentity() {
        if (!key.startsWith("unsaved:")) {
            return;
        }
        GuiPackage gui = GuiPackage.getInstance();
        JMeterTreeNode root = gui == null ? null : resolveRootTestPlan(gui.getTreeModel());
        if (root != null) {
            synchronized (UNSAVED_PLAN_KEYS) {
                UNSAVED_PLAN_KEYS.put(root, key);
            }
        }
    }

    /** Matches a chat linked to the same in-memory plan before its first save. */
    public boolean matchesChatPlan(String chatPlanKey) {
        if (!isPresent()) {
            return false;
        }
        if (chatPlanKey.isEmpty() || key.equals(chatPlanKey)) {
            return true;
        }
        if (!chatPlanKey.startsWith("unsaved:") || key.startsWith("unsaved:")) {
            return false;
        }
        GuiPackage gui = GuiPackage.getInstance();
        JMeterTreeNode root = gui == null ? null : resolveRootTestPlan(gui.getTreeModel());
        synchronized (UNSAVED_PLAN_KEYS) {
            return chatPlanKey.equals(UNSAVED_PLAN_KEYS.get(root));
        }
    }

    private static TestPlanContext current(boolean includeUntitled) {
        try {
            GuiPackage gui = GuiPackage.getInstance();
            if (gui == null) {
                return NONE;
            }
            String filePath = gui.getTestPlanFile();
            if (filePath != null && !filePath.isBlank()) {
                return fromFilePath(filePath);
            }
            JMeterTreeNode rootPlan = resolveRootTestPlan(gui.getTreeModel());
            if (rootPlan != null) {
                String rootName = rootPlan.getName();
                if (rootName != null && !rootName.isBlank() && !"Test Plan".equals(rootName)) {
                    return new TestPlanContext(unsavedKeyFor(rootPlan), rootName);
                }
                if (includeUntitled) {
                    return new TestPlanContext(unsavedKeyFor(rootPlan), "Test Plan");
                }
            }
            return NONE;
        } catch (Exception e) {
            return NONE;
        }
    }

    /** Builds a normalized context from a `.jmx` file path. */
    public static TestPlanContext fromFilePath(String filePath) {
        if (filePath == null || filePath.isBlank()) {
            return NONE;
        }
        try {
            Path normalized = Paths.get(filePath).toAbsolutePath().normalize();
            Path fileName = normalized.getFileName();
            String display = fileName != null ? fileName.toString() : filePath;
            return new TestPlanContext(normalized.toString(), display);
        } catch (Exception e) {
            int slash = Math.max(filePath.lastIndexOf('/'), filePath.lastIndexOf('\\'));
            String display = slash >= 0 && slash + 1 < filePath.length()
                    ? filePath.substring(slash + 1) : filePath;
            return new TestPlanContext(filePath.trim(), display);
        }
    }

    private static String unsavedKeyFor(JMeterTreeNode plan) {
        synchronized (UNSAVED_PLAN_KEYS) {
            return UNSAVED_PLAN_KEYS.computeIfAbsent(plan, ignored -> "unsaved:" + UUID.randomUUID());
        }
    }

    private static JMeterTreeNode resolveRootTestPlan(JMeterTreeModel treeModel) {
        if (treeModel == null) {
            return null;
        }
        HashTree plan = treeModel.getTestPlan();
        if (plan == null) {
            return null;
        }
        for (Object key : plan.list()) {
            if (key instanceof JMeterTreeNode node && node.getTestElement() instanceof TestPlan) {
                return node;
            }
        }
        return null;
    }
}
