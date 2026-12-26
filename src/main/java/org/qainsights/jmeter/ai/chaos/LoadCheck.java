package org.qainsights.jmeter.ai.chaos;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.apache.jmeter.control.LoopController;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.threads.AbstractThreadGroup;
import org.apache.jmeter.threads.PostThreadGroup;
import org.apache.jmeter.threads.SetupThreadGroup;
import org.apache.jmeter.threads.ThreadGroup;
import org.apache.jorphan.collections.HashTree;
import org.apache.jorphan.collections.SearchByClass;

/** Points out load settings that would spoil a chaos test before it runs. */
public final class LoadCheck {

    public static final String ON_SERVERS = "Set a response timeout on your requests. JMeter servers do not report "
            + "requests that never get an answer, and with an Open Model Thread Group they can go unnoticed.";

    private LoadCheck() {
    }

    /** @param plan as JMeter runs it, without disabled elements */
    public static List<String> plan(HashTree plan, Duration needed) {
        SearchByClass<AbstractThreadGroup> groups = new SearchByClass<>(AbstractThreadGroup.class);
        plan.traverse(groups);
        return warnings(groups.getSearchResults().stream().filter(group -> !isSetUpOrTearDown(group)).toList(), needed);
    }

    private static boolean isSetUpOrTearDown(Object group) {
        return group instanceof SetupThreadGroup || group instanceof PostThreadGroup;
    }

    /** Reads the plan open in JMeter; call on the Swing thread. */
    public static List<String> openPlan(Duration needed) {
        GuiPackage gui = GuiPackage.getInstance();
        if (gui == null) {
            return List.of();
        }
        List<AbstractThreadGroup> groups = new ArrayList<>();
        for (JMeterTreeNode node : gui.getTreeModel().getNodesOfType(AbstractThreadGroup.class)) {
            if (node.isEnabled() && !isSetUpOrTearDown(node.getTestElement())) {
                groups.add((AbstractThreadGroup) node.getTestElement());
            }
        }
        return warnings(groups, needed);
    }

    static List<String> warnings(List<AbstractThreadGroup> groups, Duration needed) {
        if (groups.isEmpty()) {
            return List.of("The plan has no enabled Thread Group, so there is no load to test.");
        }
        List<String> warnings = new ArrayList<>();
        List<String> fixed = new ArrayList<>();
        for (AbstractThreadGroup group : groups) {
            if (!(group instanceof ThreadGroup threads)) {
                continue;
            }
            fixed.add(threads.getName());
            boolean timed = threads.getScheduler() && threads.getDuration() > 0;
            boolean loopsEnd = threads.getSamplerController() instanceof LoopController loop && loop.getLoops() >= 0;
            if (timed && threads.getDuration() < needed.toSeconds()) {
                warnings.add("'" + threads.getName() + "' stops after " + threads.getDuration()
                        + " s, but this chaos test needs " + needed.toSeconds() + " s.");
            } else if (loopsEnd) {
                warnings.add("'" + threads.getName() + "' stops after a fixed number of loops, which may be before "
                        + "the chaos test ends. Set it to loop forever.");
            }
        }
        if (!fixed.isEmpty()) {
            warnings.add("A fixed number of threads sends fewer requests when the app slows down, which can hide "
                    + "part of the damage. An Open Model Thread Group keeps the rate steady.");
        }
        return warnings;
    }
}
