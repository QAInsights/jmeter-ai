package org.qainsights.jmeter.ai.agent;

import java.awt.Component;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.qainsights.jmeter.ai.agent.jmeter.InteractivePlanReview;
import org.qainsights.jmeter.ai.agent.jmeter.TestRunSummary;
import org.qainsights.jmeter.ai.agent.jmeter.TestRunController;
import org.qainsights.jmeter.ai.agent.loop.AssistantTurn;
import org.qainsights.jmeter.ai.agent.loop.ToolOutcome;
import org.qainsights.jmeter.ai.agent.tool.UserQuestionGate;
import org.qainsights.jmeter.ai.service.apiimport.ApiSource;
import java.util.function.Function;

/**
 * The optional per-run callbacks {@link JMeterAgent} reports to: tool-activity
 * progress lines, tool-call starts (for the tree activity cue), streamed reasoning,
 * Jev routing/expansion notices, Jev failure-triage notices, and completed test-result
 * summaries, completed tool calls, and the gate behind the {@code ask_user} tool. Any slot may be null; {@link #empty()} is the no-op bundle for callers that
 * want none of them.
 */
public record AgentRunListeners(Consumer<String> progress,
                                Consumer<AssistantTurn.ToolCall> toolCallStarted,
                                Consumer<String> reasoning,
                                Consumer<AgentRequestRouter.Notice> routingNotice,
                                Consumer<TriageNotice> triageNotice,
                                Consumer<TestRunSummary> testResults,
                                BiConsumer<AssistantTurn.ToolCall, ToolOutcome> toolCompleted,
                                TestRunController testRunController,
                                InteractivePlanReview planReview,
                                Supplier<Component> dialogParent,
                                UserQuestionGate userQuestions,
                                Function<String, ApiSource> apiSources) {

    public AgentRunListeners(Consumer<String> progress,
                             Consumer<AssistantTurn.ToolCall> toolCallStarted,
                             Consumer<String> reasoning,
                             Consumer<AgentRequestRouter.Notice> routingNotice,
                             Consumer<TriageNotice> triageNotice,
                             Consumer<TestRunSummary> testResults,
                             BiConsumer<AssistantTurn.ToolCall, ToolOutcome> toolCompleted,
                             TestRunController testRunController,
                             InteractivePlanReview planReview,
                             Supplier<Component> dialogParent,
                             UserQuestionGate userQuestions) {
        this(progress, toolCallStarted, reasoning, routingNotice, triageNotice, testResults, toolCompleted,
                testRunController, planReview, dialogParent, userQuestions, null);
    }

    public AgentRunListeners(Consumer<String> progress,
                             Consumer<AssistantTurn.ToolCall> toolCallStarted,
                             Consumer<String> reasoning,
                             Consumer<AgentRequestRouter.Notice> routingNotice,
                             Consumer<TriageNotice> triageNotice,
                             Consumer<TestRunSummary> testResults,
                             BiConsumer<AssistantTurn.ToolCall, ToolOutcome> toolCompleted,
                             TestRunController testRunController,
                             InteractivePlanReview planReview,
                             Supplier<Component> dialogParent) {
        this(progress, toolCallStarted, reasoning, routingNotice, triageNotice, testResults, toolCompleted,
                testRunController, planReview, dialogParent, (UserQuestionGate) null);
    }

    public AgentRunListeners(Consumer<String> progress,
                             Consumer<AssistantTurn.ToolCall> toolCallStarted,
                             Consumer<String> reasoning,
                             Consumer<AgentRequestRouter.Notice> routingNotice,
                             Consumer<TriageNotice> triageNotice,
                             Consumer<TestRunSummary> testResults,
                             BiConsumer<AssistantTurn.ToolCall, ToolOutcome> toolCompleted,
                             TestRunController testRunController,
                             InteractivePlanReview planReview) {
        this(progress, toolCallStarted, reasoning, routingNotice, triageNotice, testResults, toolCompleted,
                testRunController, planReview, null);
    }

    public AgentRunListeners(Consumer<String> progress,
                             Consumer<AssistantTurn.ToolCall> toolCallStarted,
                             Consumer<String> reasoning,
                             Consumer<AgentRequestRouter.Notice> routingNotice,
                             Consumer<TriageNotice> triageNotice,
                             Consumer<TestRunSummary> testResults,
                             BiConsumer<AssistantTurn.ToolCall, ToolOutcome> toolCompleted,
                             TestRunController testRunController) {
        this(progress, toolCallStarted, reasoning, routingNotice, triageNotice, testResults, toolCompleted,
                testRunController, null);
    }

    public AgentRunListeners(Consumer<String> progress,
                             Consumer<AssistantTurn.ToolCall> toolCallStarted,
                             Consumer<String> reasoning,
                             Consumer<AgentRequestRouter.Notice> routingNotice,
                             Consumer<TriageNotice> triageNotice,
                             Consumer<TestRunSummary> testResults,
                             BiConsumer<AssistantTurn.ToolCall, ToolOutcome> toolCompleted) {
        this(progress, toolCallStarted, reasoning, routingNotice, triageNotice, testResults, toolCompleted, null);
    }

    public AgentRunListeners(Consumer<String> progress,
                             Consumer<AssistantTurn.ToolCall> toolCallStarted,
                             Consumer<String> reasoning,
                             Consumer<AgentRequestRouter.Notice> routingNotice,
                             Consumer<TriageNotice> triageNotice,
                             Consumer<TestRunSummary> testResults) {
        this(progress, toolCallStarted, reasoning, routingNotice, triageNotice, testResults, null);
    }

    public AgentRunListeners(Consumer<String> progress,
                             Consumer<AssistantTurn.ToolCall> toolCallStarted,
                             Consumer<String> reasoning,
                             Consumer<AgentRequestRouter.Notice> routingNotice,
                             Consumer<TriageNotice> triageNotice) {
        this(progress, toolCallStarted, reasoning, routingNotice, triageNotice, null);
    }

    /** A bundle with no consumers - all reporting is skipped. */
    public static AgentRunListeners empty() {
        return new AgentRunListeners(null, null, null, null, null, null);
    }

    /** Safe accessor: never null inside a run. */
    static AgentRunListeners orEmpty(AgentRunListeners listeners) {
        return listeners == null ? empty() : listeners;
    }
}
