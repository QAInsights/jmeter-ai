package org.qainsights.jmeter.ai.gui;

import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

import javax.swing.SwingUtilities;

import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.testelement.TestElement;
import org.qainsights.jmeter.ai.utils.AiConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

final class PlanOutline {
    private static final Logger log = LoggerFactory.getLogger(PlanOutline.class);
    private static final String PROPERTY = "jmeter.ai.chat.plan_outline";
    private static final String HEADER =
            "Current JMeter test plan outline (live, read-only, may include unsaved edits):";
    private static final String TEST_PLAN_CONTEXT = "Here is the context of the current JMeter test plan";
    private static final int MAX_ELEMENTS = 200;
    private static final int MAX_CHARACTERS = 6000;
    private static final Pattern URL_USERINFO =
            Pattern.compile("(?i)\\b([a-z][a-z0-9+.-]*://)[^/\\s@]+@");

    private PlanOutline() {
    }

    static String current() {
        if (SwingUtilities.isEventDispatchThread()) {
            return currentOnEdtSafely();
        }
        AtomicReference<String> outline = new AtomicReference<>("");
        try {
            SwingUtilities.invokeAndWait(() -> outline.set(currentOnEdt()));
            return outline.get();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return "";
        } catch (InvocationTargetException | RuntimeException exception) {
            return "";
        }
    }

    private static String currentOnEdtSafely() {
        try {
            return currentOnEdt();
        } catch (RuntimeException exception) {
            return "";
        }
    }

    private static String currentOnEdt() {
        if (!Boolean.parseBoolean(AiConfig.getProperty(PROPERTY, "true"))) {
            return "";
        }
        GuiPackage guiPackage = GuiPackage.getInstance();
        if (guiPackage == null) {
            return "";
        }
        try {
            guiPackage.updateCurrentNode();
        } catch (RuntimeException exception) {
            log.warn("Could not update the current JMeter node before building the plan outline", exception);
        }
        try {
            guiPackage.refreshCurrentGui();
        } catch (RuntimeException exception) {
            log.warn("Could not refresh the current JMeter editor before building the plan outline", exception);
        }
        JMeterTreeModel model = guiPackage.getTreeModel();
        if (model == null || !(model.getRoot() instanceof JMeterTreeNode root) || countElements(root) == 0) {
            return "";
        }
        return format(root);
    }

    static String format(JMeterTreeNode root) {
        List<NodeAtDepth> elements = new ArrayList<>();
        for (int i = 0; i < root.getChildCount(); i++) {
            collect((JMeterTreeNode) root.getChildAt(i), 0, elements);
        }
        List<String> lines = new ArrayList<>();
        int length = HEADER.length();
        boolean hasGuiPackage = GuiPackage.getInstance() != null;
        for (NodeAtDepth item : elements) {
            if (lines.size() >= MAX_ELEMENTS) {
                break;
            }
            String line = formatLine(item.node(), item.depth(), hasGuiPackage);
            if (length + line.length() + 1 > MAX_CHARACTERS) {
                break;
            }
            lines.add(line);
            length += line.length() + 1;
        }

        int remaining = elements.size() - lines.size();
        if (remaining > 0) {
            String more = moreLine(remaining);
            while (length + more.length() + 1 > MAX_CHARACTERS && !lines.isEmpty()) {
                length -= lines.remove(lines.size() - 1).length() + 1;
                remaining++;
                more = moreLine(remaining);
            }
        }

        StringBuilder outline = new StringBuilder(HEADER);
        for (String line : lines) {
            outline.append('\n').append(line);
        }
        if (remaining > 0) {
            outline.append('\n').append(moreLine(remaining));
        }
        return outline.toString();
    }

    static List<String> attach(List<String> request, String outline) {
        if (request == null || request.isEmpty() || outline == null || outline.isBlank()) {
            return request;
        }
        int lastIndex = request.size() - 1;
        if (request.size() % 2 == 0) {
            return request;
        }
        String lastTurn = request.get(lastIndex);
        if (lastTurn != null && lastTurn.contains(TEST_PLAN_CONTEXT)) {
            return request;
        }
        List<String> attached = new ArrayList<>(request);
        attached.set(lastIndex, outline + "\n\nQuestion: " + lastTurn);
        return attached;
    }

    private static String formatLine(JMeterTreeNode node, int depth, boolean hasGuiPackage) {
        TestElement element = node.getTestElement();
        String type = element.getClass().getSimpleName();
        if (hasGuiPackage) {
            try {
                String label = node.getStaticLabel();
                if (label != null && !label.isBlank()) {
                    type = label;
                }
            } catch (RuntimeException ignored) {
                type = element.getClass().getSimpleName();
            }
        }
        String name = element.getName();
        String summary = PlanPeekDetails.summary(element);
        if (summary != null) {
            summary = URL_USERINFO.matcher(summary).replaceAll("$1***@");
        }
        StringBuilder line = new StringBuilder("  ".repeat(depth))
                .append("- ").append(type).append(" \"").append(name == null ? "" : name).append('"');
        if (summary != null && !summary.isBlank()) {
            line.append(": ").append(summary);
        }
        if (!node.isEnabled()) {
            line.append(" (disabled)");
        }
        return line.toString();
    }

    private static String moreLine(int remaining) {
        return "- … " + remaining + " more elements not shown";
    }

    private static int countElements(JMeterTreeNode node) {
        if (node == null) {
            return 0;
        }
        int count = 0;
        for (int i = 0; i < node.getChildCount(); i++) {
            count += countSubtree((JMeterTreeNode) node.getChildAt(i));
        }
        return count;
    }

    private static int countSubtree(JMeterTreeNode node) {
        int count = node.getTestElement() == null ? 0 : 1;
        for (int i = 0; i < node.getChildCount(); i++) {
            count += countSubtree((JMeterTreeNode) node.getChildAt(i));
        }
        return count;
    }

    private static void collect(JMeterTreeNode node, int depth, List<NodeAtDepth> elements) {
        if (node == null) {
            return;
        }
        int childDepth = depth;
        if (node.getTestElement() != null) {
            elements.add(new NodeAtDepth(node, depth));
            childDepth++;
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            collect((JMeterTreeNode) node.getChildAt(i), childDepth, elements);
        }
    }

    private record NodeAtDepth(JMeterTreeNode node, int depth) {
    }
}
