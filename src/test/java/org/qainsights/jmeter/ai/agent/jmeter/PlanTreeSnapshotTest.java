package org.qainsights.jmeter.ai.agent.jmeter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.UUID;

import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.testelement.property.BooleanProperty;
import org.apache.jmeter.testelement.property.JMeterProperty;
import org.apache.jmeter.testelement.property.StringProperty;
import org.apache.jmeter.testelement.property.TestElementProperty;
import org.apache.jmeter.timers.ConstantTimer;
import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.NodeId;

class PlanTreeSnapshotTest {
    private static final NodeId ID = new NodeId(new UUID(0, 1));

    @Test
    void explicitEnabledTrueMatchesMissingProperty() {
        ConstantTimer explicit = new ConstantTimer();
        explicit.setEnabled(true);

        assertTrue(snapshot(explicit).matches(snapshot(new ConstantTimer())));
    }

    @Test
    void stringEnabledTrueMatchesMissingProperty() {
        ConstantTimer explicit = new ConstantTimer();
        explicit.setProperty(TestElement.ENABLED, "true");

        assertTrue(snapshot(explicit).matches(snapshot(new ConstantTimer())));
    }

    @Test
    void disabledDoesNotMatchMissingOrEnabledProperty() {
        ConstantTimer disabled = new ConstantTimer();
        disabled.setEnabled(false);
        ConstantTimer enabled = new ConstantTimer();
        enabled.setEnabled(true);

        assertFalse(snapshot(disabled).matches(snapshot(new ConstantTimer())));
        assertFalse(snapshot(disabled).matches(snapshot(enabled)));
    }

    @Test
    void enabledExpressionsNormalizeOnlyWhenBothValuesAreLiteral() {
        ConstantTimer disabled = new ConstantTimer();
        disabled.setEnabled(false);
        ConstantTimer propertyExpression = new ConstantTimer();
        propertyExpression.setProperty(TestElement.ENABLED, "${__P(enabled)}");
        ConstantTimer firstExpression = new ConstantTimer();
        firstExpression.setProperty(TestElement.ENABLED, "${x}");
        ConstantTimer secondExpression = new ConstantTimer();
        secondExpression.setProperty(TestElement.ENABLED, "${x}");
        ConstantTimer paddedTrue = new ConstantTimer();
        paddedTrue.setProperty(TestElement.ENABLED, " TRUE ");

        assertFalse(snapshot(disabled).matches(snapshot(propertyExpression)));
        assertFalse(snapshot(new ConstantTimer()).matches(snapshot(propertyExpression)));
        assertTrue(snapshot(firstExpression).matches(snapshot(secondExpression)));
        assertTrue(snapshot(paddedTrue).matches(snapshot(new ConstantTimer())));
    }

    @Test
    void diffPropertiesReportsExactEnabledPropertyChanges() {
        JMeterProperty enabled = new BooleanProperty(TestElement.ENABLED, true);
        JMeterProperty disabled = new BooleanProperty(TestElement.ENABLED, false);

        var enabledChanges = PlanTreeSnapshot.diffProperties(Map.of(TestElement.ENABLED, enabled), Map.of());
        assertEquals(1, enabledChanges.size());
        assertEquals(TestElement.ENABLED, enabledChanges.get(0).name());
        assertEquals(enabled, enabledChanges.get(0).before());
        assertNull(enabledChanges.get(0).after());

        var disabledChanges = PlanTreeSnapshot.diffProperties(Map.of(TestElement.ENABLED, disabled), Map.of());
        assertEquals(1, disabledChanges.size());
        assertEquals(TestElement.ENABLED, disabledChanges.get(0).name());
        assertEquals(disabled, disabledChanges.get(0).before());
        assertNull(disabledChanges.get(0).after());
    }

    @Test
    void nestedElementsTreatDefaultEnabledAsEquivalent() {
        ConstantTimer before = new ConstantTimer();
        ConstantTimer beforeNested = new ConstantTimer();
        beforeNested.setEnabled(true);
        before.setProperty(new TestElementProperty("nested", beforeNested));

        ConstantTimer after = new ConstantTimer();
        after.setProperty(new TestElementProperty("nested", new ConstantTimer()));

        assertTrue(snapshot(before).matches(snapshot(after)));
        assertTrue(PlanTreeSnapshot.diffProperties(
                PlanTreeSnapshot.properties(before), PlanTreeSnapshot.properties(after)).isEmpty());
    }

    private static PlanTreeSnapshot snapshot(TestElement element) {
        return new PlanTreeSnapshot(new JMeterTreeNode(element, null), ignored -> ID);
    }
}
