package org.qainsights.jmeter.ai.service.firstrun;

import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;

import javax.swing.tree.TreeNode;

import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.qainsights.jmeter.ai.agent.jmeter.ElementIdResolver;
import org.qainsights.jmeter.ai.agent.jmeter.JavaSamplerClients;
import org.qainsights.jmeter.ai.agent.jmeter.TestResultsRunner;
import org.qainsights.jmeter.ai.agent.jmeter.TestRunController;
import org.qainsights.jmeter.ai.agent.jmeter.TestRunSummary;
import org.qainsights.jmeter.ai.agent.schema.SchemaGrounding;
import org.qainsights.jmeter.ai.agent.tool.AgentToolRegistry;
import org.qainsights.jmeter.ai.agent.tool.Tool;
import org.qainsights.jmeter.ai.agent.tool.ToolRegistry;
import org.qainsights.jmeter.ai.agent.tool.ToolResult;
import org.qainsights.jmeter.ai.agent.tool.ToolSpec;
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

    public static final String RESPONSE_CODE_PATTERN = "2[0-9][0-9]";
    public static final String RESPONSE_CODE_FAILURE_MESSAGE = "Expected a 2xx response code";

    public static final String ERR_DISALLOWED_ELEMENT_TYPE = "disallowed_element_type";
    public static final String ERR_DISALLOWED_FUNCTION = "disallowed_function";
    public static final String ERR_PROTECTED_EXISTING_GROUP = "protected_existing_group";

    static final Set<String> ALLOWED_ELEMENT_TYPES = Set.of(
            "threadgroup",
            "httpsamplerproxy",
            "responseassertion",
            "viewresultstree",
            "summaryreport",
            "headermanager");

    private static final Set<String> MUTATION_NAMES = Set.of(
            AddElementHandler.ADD_ELEMENT,
            UpdateElementPropertyHandler.UPDATE_ELEMENT_PROPERTY,
            SetPropertyListHandler.SET_PROPERTY_LIST,
            SetStructuredPropertyListHandler.SET_STRUCTURED_PROPERTY_LIST);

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
        return createRegistry(scopedRunner, testResults, Set.of(), () -> { });
    }

    public static ToolRegistry createRegistry(
            TestResultsRunner scopedRunner,
            Consumer<TestRunSummary> testResults,
            Set<JMeterTreeNode> preExistingGroups,
            Runnable onHandlerExecuted) {
        Objects.requireNonNull(scopedRunner, "scopedRunner must not be null");
        Runnable handlerCallback = onHandlerExecuted != null ? onHandlerExecuted : () -> { };
        Set<JMeterTreeNode> protectedGroups = preExistingGroups == null ? Set.of() : preExistingGroups;
        Supplier<JMeterTreeNode> rootSupplier = ReadToolHandlers.guiPackageTree()::getRoot;
        ElementIdResolver resolver = new ElementIdResolver();

        ToolRegistry base = AgentToolRegistry.createDefault().subset(BUILDER_NAMES);
        SchemaGrounding schema = new SchemaGrounding();
        ToolRegistry registry = new ToolRegistry();
        for (Tool tool : base.getAll()) {
            registry.register(MUTATION_NAMES.contains(tool.getSpec().getName())
                    ? guardMutationTool(tool, schema, protectedGroups, rootSupplier, resolver, handlerCallback)
                    : wrapWithHandlerEntry(tool, handlerCallback));
        }
        Tool getResultsTool = new GetTestResultsHandler(
                rootSupplier,
                TestRunController.live(),
                scopedRunner,
                testResults).tool();
        registry.register(wrapWithHandlerEntry(getResultsTool, handlerCallback));
        return registry;
    }

    private static Tool wrapWithHandlerEntry(Tool delegate, Runnable onHandlerExecuted) {
        ToolSpec spec = delegate.getSpec();
        return new Tool() {
            @Override
            public ToolSpec getSpec() {
                return spec;
            }

            @Override
            public ToolResult execute(Map<String, Object> arguments) {
                onHandlerExecuted.run();
                return delegate.execute(arguments);
            }
        };
    }

    private static Tool guardMutationTool(
            Tool delegate,
            SchemaGrounding schema,
            Set<JMeterTreeNode> protectedGroups,
            Supplier<JMeterTreeNode> rootSupplier,
            ElementIdResolver resolver,
            Runnable onHandlerExecuted) {
        ToolSpec spec = delegate.getSpec();
        return new Tool() {
            @Override
            public ToolSpec getSpec() {
                return spec;
            }

            @Override
            public boolean acceptsNullArgument(String parameter) {
                return delegate.acceptsNullArgument(parameter);
            }

            @Override
            public ToolResult execute(Map<String, Object> arguments) {
                if (AddElementHandler.ADD_ELEMENT.equals(spec.getName())) {
                    Object rawType = arguments == null ? null : arguments.get("element_type");
                    if (rawType != null && !isAllowedElementType(rawType.toString(), schema)) {
                        return ToolResult.error(
                                ERR_DISALLOWED_ELEMENT_TYPE,
                                "Guided First Run only permits safe HTTP plan elements: ThreadGroup, "
                                        + "HTTPSamplerProxy, ResponseAssertion, HeaderManager, ViewResultsTree, "
                                        + "SummaryReport.");
                    }
                }
                if (!protectedGroups.isEmpty() && arguments != null) {
                    String targetKey = AddElementHandler.ADD_ELEMENT.equals(spec.getName())
                            ? "parent_id" : "element_id";
                    Object rawId = arguments.get(targetKey);
                    if (rawId != null) {
                        JMeterTreeNode root = rootSupplier.get();
                        if (root != null) {
                            JMeterTreeNode targetNode = resolver.resolve(root, rawId.toString());
                            if (targetNode != null && isInsideExcludedGroup(targetNode, protectedGroups)) {
                                return ToolResult.error(
                                        ERR_PROTECTED_EXISTING_GROUP,
                                        "Cannot modify pre-existing Thread Groups during Guided First Run. "
                                                + "Create or edit elements inside your new Guided First Run Thread Group.");
                            }
                        }
                    }
                }
                if (containsDisallowedFunctionArg(arguments)) {
                    return ToolResult.error(
                            ERR_DISALLOWED_FUNCTION,
                            "JMeter function expressions (${__...}) are not permitted during Guided First Run.");
                }
                if (UpdateElementPropertyHandler.UPDATE_ELEMENT_PROPERTY.equals(spec.getName())
                        && arguments != null && JavaSamplerClients.isClientConfigurationProperty(arguments.get("property"))) {
                    return ToolResult.error(ERR_DISALLOWED_ELEMENT_TYPE,
                            "Guided First Run cannot change Java Request clients or the Test Plan classpath.");
                }
                onHandlerExecuted.run();
                return delegate.execute(arguments);
            }
        };
    }

    static boolean isInsideExcludedGroup(JMeterTreeNode node, Set<JMeterTreeNode> excluded) {
        if (node == null || excluded == null || excluded.isEmpty()) {
            return false;
        }
        TreeNode current = node;
        while (current != null) {
            if (current instanceof JMeterTreeNode treeNode && excluded.contains(treeNode)) {
                return true;
            }
            current = current.getParent();
        }
        return false;
    }

    static boolean isAllowedElementType(String rawType, SchemaGrounding schema) {
        if (rawType == null || rawType.isBlank()) {
            return false;
        }
        SchemaGrounding.ElementType resolved = schema == null ? null : schema.get(rawType);
        if (resolved != null) {
            return ALLOWED_ELEMENT_TYPES.contains(resolved.getType().toLowerCase(Locale.ROOT))
                    || ALLOWED_ELEMENT_TYPES.contains(resolved.getAddAlias().toLowerCase(Locale.ROOT));
        }
        String normalized = rawType.trim().toLowerCase(Locale.ROOT);
        return ALLOWED_ELEMENT_TYPES.contains(normalized);
    }

    static boolean containsDisallowedFunctionArg(Object value) {
        if (value == null) {
            return false;
        }
        if (value instanceof CharSequence cs) {
            return containsDisallowedFunction(cs.toString());
        }
        if (value instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (containsDisallowedFunctionArg(entry.getKey())
                        || containsDisallowedFunctionArg(entry.getValue())) {
                    return true;
                }
            }
            return false;
        }
        if (value instanceof Iterable<?> iterable) {
            for (Object item : iterable) {
                if (containsDisallowedFunctionArg(item)) {
                    return true;
                }
            }
            return false;
        }
        if (value instanceof Object[] array) {
            for (Object item : array) {
                if (containsDisallowedFunctionArg(item)) {
                    return true;
                }
            }
            return false;
        }
        return false;
    }

    public static boolean containsDisallowedFunction(String text) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        int len = text.length();
        for (int i = 0; i < len - 3; i++) {
            if (text.charAt(i) == '$' && text.charAt(i + 1) == '{') {
                int j = i + 2;
                while (j < len && Character.isWhitespace(text.charAt(j))) {
                    j++;
                }
                if (j + 1 < len && text.charAt(j) == '_' && text.charAt(j + 1) == '_') {
                    return true;
                }
            }
        }
        return false;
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
                .append("4. Under that HTTPSamplerProxy, add a ResponseAssertion with add_element.config checking HTTP 2xx: ")
                .append("Assertion.test_field='Assertion.response_code', Assertion.test_type='1' (Matches), ")
                .append("Assertion.custom_message='").append(RESPONSE_CODE_FAILURE_MESSAGE).append("', ")
                .append("and 'Asserion.test_strings': ['")
                .append(RESPONSE_CODE_PATTERN).append("']. Guided First Run fills any missing check before running.\n")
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
