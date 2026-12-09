package org.qainsights.jmeter.ai.agent.jmeter;

import java.util.function.BiConsumer;
import java.util.function.Function;

import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.testelement.TestElement;

/**
 * Deep-clones a {@link JMeterTreeNode} subtree - its {@link TestElement} and
 * every descendant's - mirroring JMeter's own {@code Copy}/{@code Duplicate}
 * menu commands ({@code org.apache.jmeter.gui.action.Copy#cloneTreeNode}).
 * The clone is detached (no parent, not yet inserted into any model); callers
 * are responsible for inserting it via {@code JMeterTreeModel} so the correct
 * tree-model events fire.
 */
final class TreeNodeCloner {

    private TreeNodeCloner() {
    }

    /** Deep-clones {@code node} and all of its descendants. */
    static JMeterTreeNode cloneSubtree(JMeterTreeNode node) {
        return cloneSubtree(node, source -> {
            JMeterTreeNode clone = (JMeterTreeNode) source.clone();
            clone.setUserObject(source.getTestElement().clone());
            return clone;
        });
    }

    static JMeterTreeNode cloneInto(JMeterTreeNode node, JMeterTreeModel model,
                                   BiConsumer<JMeterTreeNode, JMeterTreeNode> onClone) {
        return cloneSubtree(node, source -> {
            JMeterTreeNode clone = new JMeterTreeNode((TestElement) source.getTestElement().clone(), model);
            onClone.accept(source, clone);
            return clone;
        });
    }

    private static JMeterTreeNode cloneSubtree(JMeterTreeNode node, Function<JMeterTreeNode, JMeterTreeNode> copy) {
        JMeterTreeNode clone = copy.apply(node);
        for (int i = 0; i < node.getChildCount(); i++) {
            clone.add(cloneSubtree((JMeterTreeNode) node.getChildAt(i), copy));
        }
        return clone;
    }
}
