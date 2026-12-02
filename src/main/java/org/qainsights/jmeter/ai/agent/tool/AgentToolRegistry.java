package org.qainsights.jmeter.ai.agent.tool;

import org.qainsights.jmeter.ai.agent.TriageNotice;
import org.qainsights.jmeter.ai.agent.jmeter.TestRunController;
import org.qainsights.jmeter.ai.agent.jmeter.TestRunSummary;
import org.qainsights.jmeter.ai.agent.tool.handlers.AddElementHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.ApplyCorrelationHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.DeleteElementHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.DuplicateElementHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.FindCorrelationCandidatesHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.GetTestResultsHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.ImportPlanContentHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.MoveElementHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.OpenPlanHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.ParameterizeValuesHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.ReadToolHandlers;
import org.qainsights.jmeter.ai.agent.tool.handlers.RenameElementHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.ReorderElementHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.RunTestHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.SavePlanHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.SetPropertyListHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.SetStructuredPropertyListHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.StopTestHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.ToggleElementHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.UpdateElementPropertyHandler;

/**
 * Assembles the default set of agent tools (read tools plus the currently
 * implemented write tools) into a {@link ToolRegistry}. Registration order is
 * preserved, so the generated tool schema is deterministic.
 */
public final class AgentToolRegistry {

    private AgentToolRegistry() {
    }

    /** Builds a registry wired to the live JMeter tree. */
    public static ToolRegistry createDefault() {
        return createDefault(null);
    }

    /**
     * Builds a registry wired to the live JMeter tree, with an optional sink for Jev
     * failure-triage notices emitted by {@code get_test_results}.
     */
    public static ToolRegistry createDefault(java.util.function.Consumer<TriageNotice> triageNotice) {
        return createDefault(triageNotice, null);
    }

    /** Builds a registry with optional failure-triage and completed-test-result sinks. */
    public static ToolRegistry createDefault(java.util.function.Consumer<TriageNotice> triageNotice,
                                             java.util.function.Consumer<TestRunSummary> testResults) {
        return createDefault(triageNotice, testResults, null);
    }

    public static ToolRegistry createDefault(java.util.function.Consumer<TriageNotice> triageNotice,
                                             java.util.function.Consumer<TestRunSummary> testResults,
                                             TestRunController testRunController) {
        ToolRegistry registry = new ToolRegistry();
        for (Tool tool : new ReadToolHandlers().tools()) {
            registry.register(tool);
        }
        registry.register(new AddElementHandler().tool());
        registry.register(new UpdateElementPropertyHandler().tool());
        registry.register(new SetPropertyListHandler().tool());
        registry.register(new SetStructuredPropertyListHandler().tool());
        registry.register(new DeleteElementHandler().tool());
        registry.register(new ToggleElementHandler().tool());
        registry.register(new MoveElementHandler().tool());
        registry.register(new DuplicateElementHandler().tool());
        registry.register(new RenameElementHandler().tool());
        registry.register(new ReorderElementHandler().tool());
        registry.register((testRunController == null ? new RunTestHandler()
                : new RunTestHandler(testRunController)).tool());
        registry.register(new StopTestHandler().tool());
        registry.register(new GetTestResultsHandler(triageNotice, testResults).tool());
        registry.register(new SavePlanHandler().tool());
        registry.register(new OpenPlanHandler().tool());
        registry.register(new ImportPlanContentHandler().tool());
        registry.register(new FindCorrelationCandidatesHandler().tool());
        registry.register(new ApplyCorrelationHandler().tool());
        registry.register(new ParameterizeValuesHandler().tool());
        return registry;
    }
}
