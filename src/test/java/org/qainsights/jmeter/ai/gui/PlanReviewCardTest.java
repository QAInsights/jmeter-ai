package org.qainsights.jmeter.ai.gui;

import java.awt.Component;
import java.awt.Container;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JTextPane;
import javax.swing.SwingUtilities;
import javax.swing.plaf.basic.BasicHTML;

import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.agent.jmeter.InteractivePlanReview.Decision;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.Group;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.Kind;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.NodeChange;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.NodeId;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.PathEntry;
import org.qainsights.jmeter.ai.telemetry.Telemetry;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mockStatic;

class PlanReviewCardTest {
    private static final PathEntry ROOT = pathEntry("Test Plan");
    private final Group parent = group("Controller", Set.of());
    private final Group child = group("Sampler", Set.of(parent.id()));
    private final Group other = group("Timer", Set.of());
    private final PlanChangeSet changes = new PlanChangeSet(List.of(parent, child, other));

    @Test
    void disclosesDeferredJavaRequestParametersBeforeApproval() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PathEntry sampler = pathEntry("Java Request");
            var change = new NodeChange(sampler.id(), Set.of(Kind.CHANGED), sampler.name(), "JavaSampler",
                    null, null, List.of(ROOT, sampler), List.of(ROOT, sampler), List.of(), List.of("CustomClient"));
            var card = new PlanReviewCard(new PlanChangeSet(List.of(new Group(sampler.id(), List.of(change), Set.of()))),
                    ignored -> { }, () -> false);
            assertTrue(children(card).filter(JTextPane.class::isInstance).map(JTextPane.class::cast)
                    .map(JTextPane::getText).anyMatch(PlanReviewCard.JAVA_REQUEST_PARAMETERS_LABEL::equals));
            assertTrue(children(card).filter(JTextPane.class::isInstance).map(JTextPane.class::cast)
                    .map(JTextPane::getText).anyMatch(text ->
                            text.contains(PlanReviewCard.JAVA_REQUEST_PARAMETERS_NOTICE)));
        });
    }

    @Test
    void rendersMarkupLikeNodeNamesAsPlainText() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            String name = "<html><b>Sampler</b></html>";
            var card = new PlanReviewCard(new PlanChangeSet(List.of(group(name, Set.of()))),
                    ignored -> { }, () -> false);
            JLabel label = children(card).filter(JLabel.class::isInstance).map(JLabel.class::cast)
                    .filter(candidate -> name.equals(candidate.getText())).findFirst().orElseThrow();
            assertNull(label.getClientProperty(BasicHTML.propertyKey));
        });
    }

    @Test
    void mergesSharedAncestorsButKeepsSameNamedSiblingsAndFiltersAppliedTree() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var left = pathEntry("Controller");
            var right = pathEntry("Controller");
            var first = group(List.of(ROOT, left, pathEntry("First")), Set.of());
            var second = group(List.of(ROOT, right, pathEntry("Second")), Set.of());
            var third = group(List.of(ROOT, left, pathEntry("Third")), Set.of());
            var card = new PlanReviewCard(new PlanChangeSet(List.of(first, second, third)), ignored -> { }, () -> true);
            assertEquals(List.of("Test Plan", "Controller", "First", "Third", "Controller", "Second"),
                    treeLabels(card));
            card.applied(List.of(second));
            button(card, "View diff").doClick(0);
            assertEquals(List.of("Test Plan", "Controller", "Second"), treeLabels(card));
            assertFalse(children(card).anyMatch(JCheckBox.class::isInstance));
            card.useRunUndo();
            assertFalse(children(card).filter(JButton.class::isInstance).map(JButton.class::cast)
                    .anyMatch(button -> "Undo".equals(button.getText())));
            assertTrue(button(card, "Hide diff").isVisible());
        });
    }

    private static List<String> treeLabels(PlanReviewCard card) {
        return children(card).filter(JLabel.class::isInstance).map(JLabel.class::cast)
                .map(JLabel::getText)
                .filter(List.of("Test Plan", "Controller", "First", "Second", "Third")::contains).toList();
    }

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
    void settlementListenersFireOnceForEveryPendingExit() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            assertSettlesOnce(card -> button(card, "Accept").doClick(0));
            assertSettlesOnce(card -> button(card, "Reject").doClick(0));
            assertSettlesOnce(PlanReviewCard::stale);
            assertSettlesOnce(PlanReviewCard::stopped);
            assertSettlesOnce(card -> card.applied(List.of(parent)));
            assertSettlesOnce(PlanReviewCard::rejectUnavailable);
        });
    }

    @Test
    void markRevisedUpdatesTheExistingNotice() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var card = new PlanReviewCard(changes, ignored -> { }, () -> false);
            card.markRevised();
            assertTrue(children(card).filter(JLabel.class::isInstance).map(JLabel.class::cast)
                    .anyMatch(label -> "Updated after your edit. Review it again before accepting."
                            .equals(label.getText())));
        });
    }

    @Test
    void telemetryRecordsResolvedDecisionsWithoutPlanData() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try (var telemetry = mockStatic(Telemetry.class)) {
                var rejected = new PlanReviewCard(changes, ignored -> { }, () -> false);
                button(rejected, "Reject").doClick(0);
                var accepted = new PlanReviewCard(changes, ignored -> { }, () -> true);
                button(accepted, "Accept all for the rest of this run").doClick(0);
                telemetry.verify(() -> Telemetry.record(TelemetryFeature.REVIEW_REJECT));
                telemetry.verifyNoMoreInteractions();
                accepted.applied(changes.groups());
                button(accepted, "Undo").doClick(0);
                telemetry.verify(() -> Telemetry.record(TelemetryFeature.REVIEW_ACCEPT_REST_OF_RUN));
                telemetry.verify(() -> Telemetry.record(TelemetryFeature.REVIEW_UNDO));
                telemetry.verifyNoMoreInteractions();
            }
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
        return group(List.of(ROOT, pathEntry(name)), requires);
    }

    private static PathEntry pathEntry(String name) {
        return new PathEntry(new NodeId(UUID.randomUUID()), name, "");
    }

    private static Group group(List<PathEntry> path, Set<NodeId> requires) {
        PathEntry leaf = path.get(path.size() - 1);
        NodeChange node = new NodeChange(leaf.id(), Set.of(Kind.CHANGED), leaf.name(), "TestElement",
                null, null, path, path, List.of());
        return new Group(leaf.id(), List.of(node), requires);
    }

    private void assertSettlesOnce(java.util.function.Consumer<PlanReviewCard> exit) {
        var card = new PlanReviewCard(new PlanChangeSet(List.of(parent)), ignored -> { }, () -> false);
        AtomicInteger settled = new AtomicInteger();
        card.onSettled(settled::incrementAndGet);
        card.onSettled(settled::incrementAndGet);
        exit.accept(card);
        assertEquals(2, settled.get());
        card.stopped();
        assertEquals(2, settled.get());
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
