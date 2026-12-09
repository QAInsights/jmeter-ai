package org.qainsights.jmeter.ai.gui;

import java.awt.Component;
import java.awt.Container;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.agent.jmeter.InteractivePlanReview.Decision;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.Group;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.Kind;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.NodeChange;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.NodeId;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlanReviewCardTest {
    private final Group parent = group("Controller", Set.of());
    private final Group child = group("Sampler", Set.of(parent.id()));
    private final Group other = group("Timer", Set.of());
    private final PlanChangeSet changes = new PlanChangeSet(List.of(parent, child, other));

    @Test
    void filtersDependentGroupsAndShowsOnlyAppliedChanges() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AtomicReference<Decision> decision = new AtomicReference<>();
            var card = new PlanReviewCard(changes, decision::set, () -> true);
            List<JCheckBox> checks = children(card).filter(JCheckBox.class::isInstance)
                    .map(JCheckBox.class::cast).toList();
            checks.get(0).doClick(0);
            assertFalse(checks.get(1).isSelected());
            assertFalse(checks.get(1).isEnabled());
            button(card, "Accept 1 of 3").doClick(0);
            assertEquals(new Decision(Set.of(other.id()), false), decision.get());
            card.applied(List.of(other));
            assertEquals("Applied 1 of 3 changes", card.titleLabel().getText());
            button(card, "View diff").doClick(0);
            assertTrue(button(card, "Hide diff").isVisible());
            button(card, "Undo").doClick(0);
            assertEquals("Undone", card.titleLabel().getText());
        });
    }

    @Test
    void exposesRejectStopStaleAndRunAcceptanceStates() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var card = new PlanReviewCard(changes, ignored -> { }, () -> false);
            button(card, "Reject").doClick(0);
            assertEquals("Rejected, no changes made", card.titleLabel().getText());
            var stopped = new PlanReviewCard(changes, ignored -> { }, () -> false);
            stopped.stopped();
            assertEquals("Stopped, no changes made", stopped.titleLabel().getText());
            var stale = new PlanReviewCard(changes, ignored -> { }, () -> false);
            stale.stale();
            assertEquals("Plan changed", stale.titleLabel().getText());
            assertFalse(children(stale).filter(JButton.class::isInstance)
                    .map(JButton.class::cast).anyMatch(button -> button.getText().startsWith("Accept")));
            AtomicReference<Decision> decision = new AtomicReference<>();
            var accepted = new PlanReviewCard(changes, decision::set, () -> false);
            button(accepted, "Accept all for the rest of this run").doClick(0);
            assertEquals(new Decision(Set.of(parent.id(), child.id(), other.id()), true), decision.get());
        });
    }

    @Test
    void singleGroupShowsOnlyDirectAcceptanceActions() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AtomicReference<Decision> decision = new AtomicReference<>();
            var card = new PlanReviewCard(new PlanChangeSet(List.of(parent)), decision::set, () -> false);
            assertFalse(children(card).anyMatch(JCheckBox.class::isInstance));
            assertEquals(List.of("Reject", "Accept all for the rest of this run", "Accept"),
                    children(card).filter(JButton.class::isInstance).map(JButton.class::cast)
                            .map(JButton::getText).filter(text -> text != null && !text.isBlank()).toList());
            button(card, "Accept").doClick(0);
            assertEquals(new Decision(Set.of(parent.id()), false), decision.get());
        });
    }

    @Test
    void wrapsActionsWithinANarrowTranscriptAtDoubleScale() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var card = new PlanReviewCard(changes, ignored -> { }, () -> false);
            card.setSize(290, 500);
            card.setSize(card.getWidth(), card.getPreferredSize().height);
            layout(card);
            var image = new BufferedImage(card.getWidth() * 2, card.getHeight() * 2, BufferedImage.TYPE_INT_RGB);
            var graphics = image.createGraphics();
            graphics.scale(2, 2);
            card.printAll(graphics);
            graphics.dispose();
            for (String action : List.of("Reject", "Accept all for the rest of this run", "Accept 3 of 3", "Accept all")) {
                var button = button(card, action);
                assertTrue(button.getWidth() > 0 && button.getHeight() > 0, action);
                var bounds = SwingUtilities.convertRectangle(button.getParent(), button.getBounds(), card);
                assertTrue(card.getVisibleRect().contains(bounds), action + " is clipped: " + bounds);
            }
        });
    }

    private static Group group(String name, Set<NodeId> requires) {
        NodeId id = new NodeId(UUID.randomUUID());
        var path = List.of(new PlanChangeSet.PathEntry("Test Plan", ""), new PlanChangeSet.PathEntry(name, ""));
        NodeChange node = new NodeChange(id, Set.of(Kind.CHANGED), name, "TestElement",
                null, null, path, path, List.of());
        return new Group(id, List.of(node), requires);
    }

    private static JButton button(Container root, String name) {
        return children(root).filter(JButton.class::isInstance).map(JButton.class::cast)
                .filter(button -> name.equals(button.getText())).findFirst().orElseThrow();
    }

    private static Stream<Component> children(Container root) {
        return Arrays.stream(root.getComponents()).flatMap(component -> component instanceof Container nested
                ? Stream.concat(Stream.of(component), children(nested)) : Stream.of(component));
    }

    private static void layout(Container root) {
        root.doLayout();
        for (Component child : root.getComponents()) {
            if (child instanceof Container nested) {
                layout(nested);
            }
        }
    }
}
