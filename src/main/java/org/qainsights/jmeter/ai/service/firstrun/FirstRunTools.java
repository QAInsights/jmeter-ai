package org.qainsights.jmeter.ai.service.firstrun;

import java.util.Set;
import java.util.function.Consumer;

import org.qainsights.jmeter.ai.agent.jmeter.TestResultsRunner;
import org.qainsights.jmeter.ai.agent.jmeter.TestRunController;
import org.qainsights.jmeter.ai.agent.jmeter.TestRunSummary;
import org.qainsights.jmeter.ai.agent.tool.AgentToolRegistry;
import org.qainsights.jmeter.ai.agent.tool.ToolRegistry;
import org.qainsights.jmeter.ai.agent.tool.handlers.AddElementHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.GetTestResultsHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.ReadToolHandlers;
import org.qainsights.jmeter.ai.agent.tool.handlers.SetPropertyListHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.SetStructuredPropertyListHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.UpdateElementPropertyHandler;

/**
 * Tool subset and prompt instructions for H1 Guided First Run so both the
 * Free Agent run and connected Agent runs build, assert, verify, and execute
 * a safe, focused test plan quickly.
 */
public final class FirstRunTools {

    private static final Set<String> BUILDER_NAMES = Set.of(
            ReadToolHandlers.GET_TREE_STATE,
            ReadToolHandlers.GET_ELEMENT_CONFIG,
            ReadToolHandlers.GET_ELEMENT_SCHEMA,
            AddElementHandler.ADD_ELEMENT,
            UpdateElementPropertyHandler.UPDATE_ELEMENT_PROPERTY,
            SetPropertyListHandler.SET_PROPERTY_LIST,
            SetStructuredPropertyListHandler.SET_STRUCTURED_PROPERTY_LIST);

    public static final Set<String> NAMES = Set.of(
            ReadToolHandlers.GET_TREE_STATE,
            ReadToolHandlers.GET_ELEMENT_CONFIG,
            ReadToolHandlers.GET_ELEMENT_SCHEMA,
            AddElementHandler.ADD_ELEMENT,
            UpdateElementPropertyHandler.UPDATE_ELEMENT_PROPERTY,
            SetPropertyListHandler.SET_PROPERTY_LIST,
            SetStructuredPropertyListHandler.SET_STRUCTURED_PROPERTY_LIST,
            GetTestResultsHandler.GET_TEST_RESULTS);

    private FirstRunTools() {
    }

    public static ToolRegistry createRegistry(TestResultsRunner scopedRunner,
                                            Consumer<TestRunSummary> testResults) {
        ToolRegistry registry = AgentToolRegistry.createDefault().subset(BUILDER_NAMES);
        registry.register(new GetTestResultsHandler(
                ReadToolHandlers.guiPackageTree()::getRoot,
                TestRunController.live(),
                scopedRunner != null ? scopedRunner : TestResultsRunner.live(),
                testResults).tool());
        return registry;
    }

    public static String buildUserPrompt(FirstRunTarget target) {
        String url = target == null ? FirstRunTarget.DEFAULT_DEMO_URL : target.displayUrl();
        return "Guided first run: Build and run a lightweight JMeter load test for " + url;
    }

    public static String buildExtraInstructions(FirstRunTarget target, boolean isFreeStarter) {
        FirstRunTarget safeTarget = target == null ? FirstRunTarget.demoTarget() : target;
        StringBuilder sb = new StringBuilder();
        sb.append("You are executing H1 Guided First Run to build and run the user's first working test plan quickly.\n")
                .append("Target URL: ").append(safeTarget.displayUrl()).append('\n')
                .append("- Protocol: ").append(safeTarget.protocol()).append('\n')
                .append("- Domain: ").append(safeTarget.host()).append('\n');
        if (safeTarget.port() > 0) {
            sb.append("- Port: ").append(safeTarget.port()).append('\n');
        }
        sb.append("- Path: ").append(safeTarget.path()).append('\n')
                .append("\nRequirements:\n")
                .append("1. Keep any existing Thread Groups untouched. Add a new ThreadGroup under the Test Plan named ")
                .append("'Guided First Run - ").append(safeTarget.host()).append("'.\n")
                .append("2. Set ThreadGroup.num_threads='1', ThreadGroup.ramp_time='0', and LoopController.loops='2'.\n")
                .append("3. Under that ThreadGroup, add an HTTPSamplerProxy ('GET ").append(safeTarget.path()).append("') with ")
                .append("HTTPSampler.protocol='").append(safeTarget.protocol()).append("', ")
                .append("HTTPSampler.domain='").append(safeTarget.host()).append("', ");
        if (safeTarget.port() > 0) {
            sb.append("HTTPSampler.port='").append(safeTarget.port()).append("', ");
        }
        sb.append("HTTPSampler.path='").append(safeTarget.path()).append("', ")
                .append("HTTPSampler.method='GET', HTTPSampler.follow_redirects='true', ")
                .append("HTTPSampler.use_keepalive='true', HTTPSampler.connect_timeout='10000', ")
                .append("HTTPSampler.response_timeout='15000'.\n")
                .append("4. Under that HTTPSamplerProxy, add a ResponseAssertion checking HTTP 200: ")
                .append("Assertion.test_field='Assertion.response_code', Assertion.test_type='8', ")
                .append("and set_property_list property_name='Asserion.test_strings' with ['200'].\n")
                .append("5. Ensure ViewResultsTree and SummaryReport exist under the Test Plan (add any missing).\n")
                .append("6. Call get_test_results with timeout_seconds=30 to execute and verify the plan, ")
                .append("then finish with a concise 2-3 sentence summary of what was built and tested.");
        if (isFreeStarter) {
            sb.append("\n7. Minimize round-trips: batch independent tool calls together in a single tool_calls array ")
                    .append("whenever possible so you finish in 3 to 6 turns.");
        }
        return sb.toString();
    }
}
