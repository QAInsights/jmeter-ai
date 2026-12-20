package org.qainsights.jmeter.ai.gui;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.function.BooleanSupplier;

import javax.swing.SwingUtilities;
import javax.swing.event.TreeModelEvent;
import javax.swing.event.TreeModelListener;

import org.apache.jmeter.gui.GuiPackage;

import org.qainsights.jmeter.ai.agent.jmeter.InteractivePlanReview.Decision;
import org.qainsights.jmeter.ai.agent.jmeter.InteractivePlanReview.Reviewer;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet;
import org.qainsights.jmeter.ai.agent.jmeter.PlanEditProposal;
import org.qainsights.jmeter.ai.agent.jmeter.PlanPreview;
import org.qainsights.jmeter.ai.telemetry.Telemetry;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;

final class TranscriptPlanReviewer implements Reviewer {
    private final CommandCallback callback;
    private final Runnable onUndo;
    private final List<PlanReviewCard> applied = new ArrayList<>();
    private PlanReviewCard active;
    private boolean revisedNext;

    TranscriptPlanReviewer(CommandCallback callback, Runnable onUndo) {
        this.callback = callback;
        this.onUndo = onUndo;
    }

    @Override
    public Decision decide(PlanEditProposal proposal, PlanChangeSet changes, BooleanSupplier stopped) {
        if (SwingUtilities.isEventDispatchThread()) {
            throw new IllegalStateException("Plan review must wait off the EDT.");
        }
        CompletableFuture<Decision> answer = new CompletableFuture<>();
        SwingUtilities.invokeLater(() -> {
            if (stopped.getAsBoolean()) {
                answer.complete(null);
                return;
            }
            active = new PlanReviewCard(changes, answer::complete, () -> {
                if (!callback.canUndoPlanReview() || !proposal.undo()) {
                    return false;
                }
                callback.addToConversationHistory("The user undid a plan review card, reverting its approved changes. "
                        + "Other changes may still be applied. Read the live plan before relying on earlier edits, "
                        + "and do not reapply the undone changes unless explicitly asked.");
                onUndo.run();
                return true;
            });
            PlanReviewCard card = active;
            PlanPreview preview = proposal.preview();
            card.setPreview(preview);
            if (revisedNext) {
                card.markRevised();
                revisedNext = false;
            }
            GuiPackage gui = GuiPackage.getInstance();
            if (gui != null) {
                var model = gui.getTreeModel();
                TreeModelListener listener = new TreeModelListener() {
                    private void check() {
                        SwingUtilities.invokeLater(() -> {
                            if (!answer.isDone() && !proposal.isCurrent()) {
                                if (answer.complete(Decision.stalePlan())) {
                                    revisedNext = true;
                                    card.stale();
                                }
                            }
                        });
                    }

                    @Override public void treeNodesChanged(TreeModelEvent e) { check(); }
                    @Override public void treeNodesInserted(TreeModelEvent e) { check(); }
                    @Override public void treeNodesRemoved(TreeModelEvent e) { check(); }
                    @Override public void treeStructureChanged(TreeModelEvent e) { check(); }
                };
                model.addTreeModelListener(listener);
                if (!answer.isDone() && !proposal.isCurrent()) {
                    answer.complete(Decision.stalePlan());
                    revisedNext = true;
                    card.stale();
                }
                answer.whenComplete((decision, error) -> SwingUtilities.invokeLater(
                        () -> model.removeTreeModelListener(listener)));
            }
            answer.whenComplete((decision, error) -> SwingUtilities.invokeLater(() -> {
                if (active == card && error == null && (decision == null || decision.stale())) {
                    active = null;
                }
            }));
            callback.appendPlanReview(card);
            Telemetry.record(TelemetryFeature.REVIEW_CARD_SHOWN);
            int groups = changes.groups().size();
            Telemetry.record(groups == 1 ? TelemetryFeature.REVIEW_CHANGES_1
                    : groups <= 5 ? TelemetryFeature.REVIEW_CHANGES_2_5 : TelemetryFeature.REVIEW_CHANGES_6P);
        });
        try {
            return answer.get();
        } catch (InterruptedException interrupted) {
            answer.cancel(false);
            SwingUtilities.invokeLater(() -> {
                if (active != null) {
                    active.stopped();
                    active = null;
                }
            });
            Thread.currentThread().interrupt();
            return null;
        } catch (ExecutionException unexpected) {
            throw new IllegalStateException(unexpected.getCause());
        }
    }

    @Override
    public void completed(PlanEditProposal.CommitResult result) {
        SwingUtilities.invokeLater(() -> {
            if (active != null) {
                switch (result.status()) {
                    case APPLIED -> {
                        active.applied(result.applied());
                        applied.add(active);
                    }
                    case CANCELLED -> active.stopped();
                    case STALE -> {
                        revisedNext = true;
                        active.stale();
                    }
                    case REVIEW_CHANGED, CLOSED, INVALID_JAVA_CLIENT -> active.stale();
                }
                active = null;
            }
        });
    }

    void useRunUndo() {
        applied.forEach(PlanReviewCard::useRunUndo);
    }
}
