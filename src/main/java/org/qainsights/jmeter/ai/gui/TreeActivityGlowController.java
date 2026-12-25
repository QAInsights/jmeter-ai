package org.qainsights.jmeter.ai.gui;

import java.awt.Rectangle;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.tree.TreeCellRenderer;
import javax.swing.tree.TreePath;

import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.qainsights.jmeter.ai.agent.jmeter.AgentTargetResolver;
import org.qainsights.jmeter.ai.agent.jmeter.PlanEditProposal.CommitResult;
import org.qainsights.jmeter.ai.agent.jmeter.PlanEditProposal.Status;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Drives the "agent is working on this element" glow on JMeter's live test-plan
 * tree: for each tool call the agent is about to run, resolves its
 * {@code element_id} argument (falling back to the Test Plan node - see
 * {@link AgentTargetResolver}) and feeds the resolved node into a
 * {@link TreeActivitySequencer}, which paces visibility. A {@link Timer}
 * rotates the gradient and updates just the affected rows through a lazily installed
 * {@link AgentActivityCellRenderer}.
 * <p>
 * Accepted commits use the same renderer and a separate queue so their pulses
 * survive the end of the agent run. Public notification methods hop to the EDT.
 */
public final class TreeActivityGlowController {

    private static final Logger log = LoggerFactory.getLogger(TreeActivityGlowController.class);
    private static final int TICK_MILLIS = 30;
    private static final int ROTATION_STEP_DEGREES = 4;

    private final AgentTargetResolver targetResolver;
    private final TreeActivitySequencer<JMeterTreeNode> sequencer = new TreeActivitySequencer<>();
    private final TreeActivitySequencer<List<JMeterTreeNode>> commits = new TreeActivitySequencer<>(true,
            (previous, next) -> Stream.concat(previous.stream(), next.stream()).distinct().toList());
    private final Timer timer;
    private final Timer staticTimer;

    private JTree installedOn;
    private boolean reduceMotion;
    private int rotationAngle;
    private Set<JMeterTreeNode> paintedNodes = Set.of();
    private float paintedAlpha;
    private java.util.function.Consumer<JMeterTreeNode> peekActivityListener;

    public TreeActivityGlowController() {
        this(new AgentTargetResolver());
    }

    TreeActivityGlowController(AgentTargetResolver targetResolver) {
        this.targetResolver = targetResolver;
        this.timer = new Timer(TICK_MILLIS, e -> tick(true));
        this.staticTimer = new Timer((int) TreeActivitySequencer.MIN_VISIBLE_MILLIS, e -> tick(false));
    }

    void setPeekActivityListener(java.util.function.Consumer<JMeterTreeNode> listener) {
        this.peekActivityListener = listener;
    }

    private void notifyPeekListener(JMeterTreeNode node) {
        java.util.function.Consumer<JMeterTreeNode> listener = peekActivityListener;
        if (listener != null) {
            listener.accept(node);
        }
    }

    /**
     * Called for every tool call the agent is about to execute, with that call's
     * {@code element_id} argument (or {@code null} if it has none).
     */
    public void onToolCallStarted(String elementId) {
        SwingUtilities.invokeLater(() -> handleToolCallStarted(elementId));
    }

    /** Called once the whole agent run has finished (successfully or not). */
    public void onRunFinished() {
        SwingUtilities.invokeLater(this::handleRunFinished);
    }

    public void onPlanApplied(CommitResult result) {
        if (result.status() != Status.APPLIED) {
            return;
        }
        List<JMeterTreeNode> nodes = List.copyOf(result.survivingNodes().values());
        SwingUtilities.invokeLater(() -> handlePlanApplied(nodes));
    }

    void handlePlanApplied(List<JMeterTreeNode> nodes) {
        if (nodes.isEmpty()) {
            return;
        }
        notifyPeekListener(nodes.get(0));
        ensureInstalled();
        if (installedOn == null) {
            return;
        }
        List<JMeterTreeNode> batch = nodes.stream()
                .filter(node -> node.getRoot() == installedOn.getModel().getRoot()).toList();
        if (batch.isEmpty()) {
            return;
        }
        reduceMotion = MotionPreference.isReduceMotionEnabled();
        sequencer.reset();
        commits.enqueue(batch);
        tick(false);
    }

    void clear() {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(this::clear);
            return;
        }
        notifyPeekListener(null);
        sequencer.reset();
        commits.reset();
        tick(false);
    }

    /** Package-private for direct (EDT-hop-free) testing; real callers use {@link #onToolCallStarted}. */
    void handleToolCallStarted(String elementId) {
        JMeterTreeNode node = resolveTarget(elementId);
        if (node == null) {
            return;
        }
        notifyPeekListener(node);
        ensureInstalled();
        if (installedOn == null) {
            return;
        }
        reduceMotion = MotionPreference.isReduceMotionEnabled();
        if (reduceMotion) {
            sequencer.reset();
        }
        sequencer.enqueue(node);
        tick(false);
    }

    /** Package-private for direct (EDT-hop-free) testing; real callers use {@link #onRunFinished}. */
    void handleRunFinished() {
        notifyPeekListener(null);
        if (paintedNodes.isEmpty() || reduceMotion) {
            sequencer.reset();
        } else {
            sequencer.finish();
        }
        tick(false);
    }

    /** Test-only observability hook: whether the animation {@link Timer} is currently running. */
    boolean isAnimating() {
        return timer.isRunning();
    }

    /** Test-only observability hook: the {@link JTree} the activity renderer is installed on, if any. */
    JTree getInstalledTree() {
        return installedOn;
    }

    private JMeterTreeNode resolveTarget(String elementId) {
        GuiPackage gui = GuiPackage.getInstance();
        if (gui == null) {
            return null;
        }
        JMeterTreeModel model = gui.getTreeModel();
        if (model == null) {
            return null;
        }
        Object root = model.getRoot();
        if (!(root instanceof JMeterTreeNode)) {
            return null;
        }
        return targetResolver.resolve((JMeterTreeNode) root, elementId);
    }

    private void ensureInstalled() {
        GuiPackage gui = GuiPackage.getInstance();
        if (gui == null || gui.getTreeListener() == null) {
            return;
        }
        JTree tree = gui.getTreeListener().getJTree();
        if (tree == null || tree == installedOn) {
            return;
        }
        try {
            TreeCellRenderer original = tree.getCellRenderer();
            tree.setCellRenderer(new AgentActivityCellRenderer(original, node -> paintedNodes.contains(node),
                    () -> rotationAngle, () -> reduceMotion, () -> paintedAlpha));
            installedOn = tree;
        } catch (RuntimeException e) {
            log.warn("Could not install the agent-activity tree renderer; highlight animation disabled", e);
        }
    }

    private void tick(boolean advanceRotation) {
        long now = System.currentTimeMillis();
        TreeActivitySequencer.Frame<JMeterTreeNode> activity = sequencer.tick(now);
        TreeActivitySequencer.Frame<List<JMeterTreeNode>> commit = commits.tick(now, !reduceMotion);
        Set<JMeterTreeNode> previous = paintedNodes;
        float previousAlpha = paintedAlpha;
        if (commit.isIdle()) {
            JMeterTreeNode target = visibleNodeOrAncestor(activity.getTarget());
            paintedNodes = target == null ? Set.of() : Set.of(target);
            paintedAlpha = activity.getAlpha();
        } else {
            paintedNodes = new HashSet<>();
            for (JMeterTreeNode node : commit.getTarget()) {
                JMeterTreeNode visible = visibleNodeOrAncestor(node);
                if (visible != null) {
                    paintedNodes.add(visible);
                }
            }
            paintedAlpha = commit.getAlpha();
        }
        boolean rotating = !reduceMotion && commit.isIdle() && activity.isShowing();
        if (advanceRotation && rotating) {
            rotationAngle = (rotationAngle + ROTATION_STEP_DEGREES) % 360;
        }

        if (!previous.equals(paintedNodes)) {
            previous.stream().filter(node -> !paintedNodes.contains(node)).forEach(this::repaintRowFor);
            paintedNodes.forEach(this::repaintRowFor);
        } else if (rotating || previousAlpha != paintedAlpha) {
            paintedNodes.forEach(this::repaintRowFor);
        }

        if (reduceMotion || (activity.isIdle() && commit.isIdle())) {
            timer.stop();
        } else if (!timer.isRunning()) {
            timer.start();
        }
        if (!reduceMotion || commit.isIdle()) {
            staticTimer.stop();
        } else if (!staticTimer.isRunning()) {
            staticTimer.start();
        }
    }

    /**
     * Resolves {@code node} to the closest visible row when {@code node} sits inside
     * a collapsed branch, so the glow surfaces on its collapsed parent rather than
     * disappearing off-screen.
     */
    JMeterTreeNode visibleNodeOrAncestor(JMeterTreeNode node) {
        if (node == null || installedOn == null || node.getRoot() != installedOn.getModel().getRoot()) {
            return null;
        }
        try {
            JMeterTreeNode current = node;
            while (current != null) {
                if (installedOn.getPathBounds(new TreePath(current.getPath())) != null) {
                    return current;
                }
                Object parent = current.getParent();
                current = parent instanceof JMeterTreeNode ? (JMeterTreeNode) parent : null;
            }
        } catch (RuntimeException ignored) {
            // Node may have been removed from the tree mid-run.
        }
        return null;
    }

    private void repaintRowFor(JMeterTreeNode node) {
        if (node == null || installedOn == null) {
            return;
        }
        try {
            Rectangle bounds = installedOn.getPathBounds(new TreePath(node.getPath()));
            if (bounds != null) {
                installedOn.repaint(bounds);
            }
        } catch (RuntimeException ignored) {
            // The node may have been removed from the tree since it was queued; nothing to repaint.
        }
    }
}
