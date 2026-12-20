package org.qainsights.jmeter.ai.agent.jmeter;

import java.util.Map;
import java.util.Objects;

import org.apache.jmeter.gui.tree.JMeterTreeNode;

import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.NodeId;

public record PlanPreview(PlanChangeSet changes, Map<NodeId, JMeterTreeNode> liveNodes) {
    public PlanPreview {
        changes = new PlanChangeSet(Objects.requireNonNull(changes).groups());
        liveNodes = Map.copyOf(liveNodes);
    }
}
