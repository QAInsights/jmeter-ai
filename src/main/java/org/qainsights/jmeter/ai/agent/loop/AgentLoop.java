package org.qainsights.jmeter.ai.agent.loop;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import org.qainsights.jmeter.ai.service.usage.SpendGuard;
import org.qainsights.jmeter.ai.agent.tool.ToolExecutor;
import org.qainsights.jmeter.ai.agent.tool.ToolResult;
import org.qainsights.jmeter.ai.agent.tool.handlers.AddElementHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.ApplyCorrelationHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.DeleteElementHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.DuplicateElementHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.FindCorrelationCandidatesHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.GetTestResultsHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.ImportPlanContentHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.ImportRequestsHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.MoveElementHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.OpenPlanHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.ReadToolHandlers;
import org.qainsights.jmeter.ai.agent.tool.handlers.RenameElementHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.ReorderElementHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.RunTestHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.SetPropertyListHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.SetStructuredPropertyListHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.ToggleElementHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.UpdateElementPropertyHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Provider-neutral reason&harr;act loop. Drives a {@link ChatModel}: each turn,
 * any requested tool calls are executed via {@link ToolExecutor} and their
 * outcomes fed back, until the model returns a turn with no tool calls or the
 * iteration cap is hit. Tool calls within a turn run sequentially.
 * <p>
 * The loop is intentionally free of any LLM SDK types, so it is fully
 * unit-testable with a scripted {@link ChatModel}.
 */
public final class AgentLoop {

    private static final Logger log = LoggerFactory.getLogger(AgentLoop.class);
    private static final int MIN_REPEATABLE_TREE_CHARS = 2048;
    private static final Set<String> PLAN_EXECUTION_TOOLS = Set.of(RunTestHandler.RUN_TEST,
            GetTestResultsHandler.GET_TEST_RESULTS, FindCorrelationCandidatesHandler.FIND_CORRELATION_CANDIDATES);
    private static final Set<String> PLAN_EDITING_TOOLS = Set.of(
            AddElementHandler.ADD_ELEMENT,
            ApplyCorrelationHandler.APPLY_CORRELATION,
            DeleteElementHandler.DELETE_ELEMENT,
            DuplicateElementHandler.DUPLICATE_ELEMENT,
            ImportPlanContentHandler.IMPORT_PLAN_CONTENT,
            ImportRequestsHandler.IMPORT_REQUESTS,
            MoveElementHandler.MOVE_ELEMENT,
            OpenPlanHandler.OPEN_PLAN,
            RenameElementHandler.RENAME_ELEMENT,
            ReorderElementHandler.REORDER_ELEMENT,
            SetPropertyListHandler.SET_PROPERTY_LIST,
            SetStructuredPropertyListHandler.SET_STRUCTURED_PROPERTY_LIST,
            ToggleElementHandler.TOGGLE_ELEMENT,
            UpdateElementPropertyHandler.UPDATE_ELEMENT_PROPERTY);
    public static final String SPEND_LIMIT_NOTICE = "the spend limit was reached. Raise it in Settings, "
            + "or send a message and choose to continue past the limit.";
    static final String RAW_JMX_NUDGE = "Your reply contains a raw JMX test plan, but nothing in the live JMeter test "
            + "plan was changed. If the user asked you to build or change the plan, apply it now with tools: use the "
            + "element tools to change the current plan, or, to create a whole new plan, pass the complete JMX document "
            + "to import_plan_content as jmx_content. Then verify it as usual before replying. If the user only wanted "
            + "to see the JMX text, repeat your previous answer unchanged.";

    /** Outcome of a full run. */
    public static final class AgentResult {
        private final boolean completed;
        private final String finalText;
        private final int iterations;
        private String usageSummary = "";
        private boolean spendLimited;

        private AgentResult(boolean completed, String finalText, int iterations) {
            this.completed = completed;
            this.finalText = finalText == null ? "" : finalText;
            this.iterations = iterations;
        }

        static AgentResult completed(String text, int iterations) {
            return new AgentResult(true, text, iterations);
        }

        static AgentResult exhausted(String text, int iterations) {
            return new AgentResult(false, text, iterations);
        }

        static AgentResult spendLimited(String text, int iterations) {
            AgentResult result = new AgentResult(false, text, iterations);
            result.spendLimited = true;
            return result;
        }

        /** True if the run stopped because the spend limit was reached and the user did not continue. */
        public boolean isSpendLimited() {
            return spendLimited;
        }

        /** True if the model produced a final answer; false if the iteration cap was hit. */
        public boolean isCompleted() {
            return completed;
        }

        public String getFinalText() {
            return finalText;
        }

        public int getIterations() {
            return iterations;
        }

        public String getUsageSummary() {
            return usageSummary;
        }
    }

    private final ChatModel model;
    private BooleanSupplier spendPermit = () -> SpendGuard.getInstance().permit();
    private final ToolExecutor executor;
    private final int maxIterations;
    private final BooleanSupplier stopRequested;

    public AgentLoop(ChatModel model, ToolExecutor executor, int maxIterations) {
        this(model, executor, maxIterations, null);
    }

    public AgentLoop(ChatModel model, ToolExecutor executor, int maxIterations, BooleanSupplier stopRequested) {
        this.model = model;
        this.executor = executor;
        this.maxIterations = maxIterations < 1 ? 1 : maxIterations;
        this.stopRequested = stopRequested == null ? () -> false : stopRequested;
    }

    /**
     * Runs the loop for one user message.
     *
     * @param userMessage the user's request
     * @param progress    receives human-readable progress lines (tool calls/results); may be null
     * @return the run outcome
     */
    public AgentResult run(String userMessage, Consumer<String> progress) {
        return run(userMessage, progress, null);
    }

    /**
     * Runs the loop for one user message, additionally notifying {@code onToolCallStarted}
     * with the raw {@link AssistantTurn.ToolCall} just before each call is executed - e.g.
     * to drive a UI highlight of whatever element a tool call targets. Unlike {@code progress}
     * (a formatted display string), this exposes the call's structured arguments.
     *
     * @param userMessage        the user's request
     * @param progress           receives human-readable progress lines (tool calls/results); may be null
     * @param onToolCallStarted  notified with each tool call about to run, before it executes; may be null
     * @return the run outcome
     */
    public AgentResult run(String userMessage, Consumer<String> progress,
                            Consumer<AssistantTurn.ToolCall> onToolCallStarted) {
        return run(userMessage, progress, onToolCallStarted, null);
    }

    /**
     * Same as {@link #run(String, Consumer, Consumer)}, additionally forwarding the
     * model's per-turn reasoning (extended thinking) to {@code reasoning} after each
     * turn, so it can render in a thoughts card instead of being dropped.
     *
     * @param reasoning receives each turn's thinking text (may be null)
     */
    public AgentResult run(String userMessage, Consumer<String> progress,
                            Consumer<AssistantTurn.ToolCall> onToolCallStarted,
                            Consumer<String> reasoning) {
        return run(userMessage, progress, onToolCallStarted, reasoning, null);
    }

    public AgentResult run(String userMessage, Consumer<String> progress,
                            Consumer<AssistantTurn.ToolCall> onToolCallStarted,
                            Consumer<String> reasoning,
                            java.util.function.BiConsumer<AssistantTurn.ToolCall, ToolOutcome> toolCompleted) {
        TokenUsageTracker usage = model.usageTracker();
        AgentResult result = null;
        try {
            result = runTurns(userMessage, progress, onToolCallStarted, reasoning, toolCompleted);
            return result;
        } finally {
            if (usage != null && usage.turns() > 0) {
                String summary = usage.summary();
                log.info("{}", summary);
                if (result != null) {
                    result.usageSummary = summary;
                }
            }
        }
    }

    private AgentResult runTurns(String userMessage, Consumer<String> progress,
                                 Consumer<AssistantTurn.ToolCall> onToolCallStarted, Consumer<String> reasoning,
                                 java.util.function.BiConsumer<AssistantTurn.ToolCall, ToolOutcome> toolCompleted) {
        Consumer<String> sink = progress == null ? s -> { } : progress;
        Consumer<AssistantTurn.ToolCall> toolSink = onToolCallStarted == null ? c -> { } : onToolCallStarted;
        Consumer<String> reasoningSink = reasoning == null ? s -> { } : reasoning;
        String latestTreeSnapshot = null;
        boolean planChanged = false;
        boolean nudged = false;
        boolean userDeclinedTool = false;

        if (!spendPermit.getAsBoolean()) {
            return AgentResult.spendLimited("", 0);
        }
        AssistantTurn turn = model.start(userMessage);
        forwardReasoning(reasoningSink);
        int iterations = 1;

        while (true) {
            if (!turn.hasToolCalls()) {
                if (!nudged && !planChanged && !userDeclinedTool
                        && turn.getText().contains("<jmeterTestPlan")
                        && turn.getText().contains("</jmeterTestPlan>")
                        && !stopped() && iterations < maxIterations && spendPermit.getAsBoolean()) {
                    AssistantTurn followUp = model.followUp(RAW_JMX_NUDGE);
                    if (followUp != null) {
                        nudged = true;
                        sink.accept("\u21bb Reply contained raw JMX without changing the plan; asking the Agent to apply it with tools.");
                        forwardReasoning(reasoningSink);
                        iterations++;
                        turn = followUp;
                        continue;
                    }
                }
                return AgentResult.completed(turn.getText(), iterations);
            }
            if (stopped()) {
                log.info("Agent loop stopped by the user after {} turn(s)", iterations);
                return AgentResult.exhausted(turn.getText(), iterations);
            }
            if (iterations >= maxIterations) {
                log.warn("Agent loop hit iteration cap ({})", maxIterations);
                return AgentResult.exhausted(turn.getText(), iterations);
            }

            List<ToolOutcome> outcomes = new ArrayList<>();
            List<AssistantTurn.ToolCall> calls = turn.getToolCalls();
            List<ToolResult> batch = List.of();
            int end = 0;
            boolean stalePlan = false;
            boolean planReviewDeclined = false;
            for (int index = 0; index < calls.size(); index++) {
                if (stopped()) {
                    return AgentResult.exhausted(turn.getText(), iterations);
                }
                if (index == end) {
                    end = executor.batchEnd(calls, index);
                    var pending = calls.subList(index, end);
                    if (stalePlan) {
                        batch = pending.stream().map(call -> ToolResult.error("stale_plan",
                                "Skipped because an earlier proposal became stale. Read the live plan before retrying."))
                                .toList();
                    } else if (planReviewDeclined && PLAN_EXECUTION_TOOLS.contains(pending.get(0).getName())) {
                        batch = List.of(ToolResult.error("plan_edits_declined",
                                "Skipped running the test because earlier plan edits in this reply were not approved. "
                                + "Read the live plan before deciding how to proceed."));
                    } else {
                        for (var call : pending) {
                            toolSink.accept(call);
                            sink.accept(AgentActivityFormatter.formatCall(call));
                        }
                        batch = executor.executeBatch(pending, this::stopped);
                    }
                }
                var call = calls.get(index);
                ToolResult result = batch.get(batch.size() - (end - index));
                stalePlan |= "stale_plan".equals(result.getErrorCode());
                if (ToolExecutor.ERR_DECLINED.equals(result.getErrorCode())) {
                    userDeclinedTool = true;
                    planReviewDeclined |= executor.reviewsPlanTool(call.getName());
                }
                ToolOutcome outcome = ToolOutcome.from(call, result);
                if (toolCompleted != null) {
                    toolCompleted.accept(call, outcome);
                }
                if (stopped()) {
                    return AgentResult.exhausted(turn.getText(), iterations);
                }
                String activityResult = AgentActivityFormatter.formatResult(call, outcome);
                sink.accept("\u2190 " + truncate(activityResult));
                if (!outcome.isError() && isPlanEditingTool(outcome.getName())) {
                    planChanged = true;
                }
                if (!outcome.isError() && ReadToolHandlers.GET_TREE_STATE.equals(outcome.getName())) {
                    String snapshot = outcome.getContent();
                    if (snapshot.length() >= MIN_REPEATABLE_TREE_CHARS && snapshot.equals(latestTreeSnapshot)) {
                        outcome = new ToolOutcome(outcome.getToolCallId(), outcome.getName(),
                                "Tree snapshot unchanged; identical to the latest full get_tree_state result above.",
                                false);
                    } else {
                        latestTreeSnapshot = snapshot;
                    }
                }
                outcomes.add(outcome);
            }

            if (stopped()) {
                return AgentResult.exhausted(turn.getText(), iterations);
            }
            if (!spendPermit.getAsBoolean()) {
                log.info("Agent loop stopped at the spend limit after {} turn(s)", iterations);
                sink.accept("Stopped: " + SPEND_LIMIT_NOTICE);
                return AgentResult.spendLimited(turn.getText(), iterations);
            }
            turn = model.next(outcomes);
            forwardReasoning(reasoningSink);
            iterations++;
        }
    }

    /** Replaces the spend-limit check made before each model call. */
    void setSpendPermit(BooleanSupplier permit) {
        this.spendPermit = permit;
    }

    public static boolean isPlanEditingTool(String name) {
        return name != null && PLAN_EDITING_TOOLS.contains(name);
    }

    private boolean stopped() {
        return Thread.currentThread().isInterrupted() || stopRequested.getAsBoolean();
    }

    /** Drains the model's reasoning from the last turn into the sink (no-op when none). */
    private void forwardReasoning(Consumer<String> reasoningSink) {
        String reasoning = model.consumeLastReasoning();
        if (reasoning != null && !reasoning.isBlank()) {
            reasoningSink.accept(reasoning);
        }
    }

    /** Large enough that copied activity holds whole tool results; bounds what the transcript keeps per call. */
    static final int MAX_ACTIVITY_RESULT_CHARS = 20_000;

    private static String truncate(String s) {
        if (s == null) {
            return "";
        }
        if (s.length() <= MAX_ACTIVITY_RESULT_CHARS) {
            return s;
        }
        return s.substring(0, MAX_ACTIVITY_RESULT_CHARS)
                + "\u2026 (" + (s.length() - MAX_ACTIVITY_RESULT_CHARS) + " more characters)";
    }
}
