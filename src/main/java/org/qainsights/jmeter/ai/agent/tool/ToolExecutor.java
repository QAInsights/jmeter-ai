package org.qainsights.jmeter.ai.agent.tool;

import org.qainsights.jmeter.ai.telemetry.Telemetry;
import org.qainsights.jmeter.ai.agent.tool.handlers.ParameterizeValuesHandler;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BooleanSupplier;

import org.qainsights.jmeter.ai.agent.jmeter.InteractivePlanReview;
import org.qainsights.jmeter.ai.agent.loop.AssistantTurn.ToolCall;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Dispatches a named tool call to the matching {@link Tool} in a
 * {@link ToolRegistry}. Validates that required parameters are present and
 * converts unexpected exceptions into structured {@link ToolResult}s so the
 * agent loop never has to handle raw throwables.
 * <p>
 * Optionally gates a subset of tool names (typically destructive mutations)
 * behind a {@link ToolConfirmationGate}: when a gated tool is called and the
 * gate declines, the tool is never invoked and a descriptive error is
 * returned instead so the agent can report back to the user rather than retry.
 */
public final class ToolExecutor {

    private static final Logger log = LoggerFactory.getLogger(ToolExecutor.class);

    public static final String ERR_UNKNOWN_TOOL = "unknown_tool";
    public static final String ERR_MISSING_PARAMETER = "missing_parameter";
    public static final String ERR_TOOL_EXCEPTION = "tool_exception";
    public static final String ERR_NULL_RESULT = "null_result";
    public static final String ERR_DECLINED = "declined_by_user";
    private static final String ERR_CANCELLED = "cancelled";

    private final ToolRegistry registry;
    private final Set<String> confirmationRequiredTools;
    private final ToolConfirmationGate confirmationGate;
    private final InteractivePlanReview review;

    public ToolExecutor(ToolRegistry registry) {
        this(registry, Collections.emptySet(), null);
    }

    /**
     * @param confirmationRequiredTools tool names that must be confirmed via {@code gate}
     *                                   before running; may be null/empty
     * @param confirmationGate           asked before running a gated tool; if {@code null},
     *                                    no confirmation is requested regardless of the set
     */
    public ToolExecutor(ToolRegistry registry, Set<String> confirmationRequiredTools,
                        ToolConfirmationGate confirmationGate) {
        this(registry, confirmationRequiredTools, confirmationGate, null);
    }

    public ToolExecutor(ToolRegistry registry, Set<String> confirmationRequiredTools,
                        ToolConfirmationGate confirmationGate, InteractivePlanReview review) {
        this.registry = Objects.requireNonNull(registry, "registry");
        this.confirmationRequiredTools = confirmationRequiredTools == null
                ? Collections.emptySet() : confirmationRequiredTools;
        this.confirmationGate = confirmationGate;
        this.review = review;
    }

    public int batchEnd(List<ToolCall> calls, int start) {
        String first = calls.get(start).getName();
        int end = start + 1;
        if (registry.get(first) != null && reviewsPlanTool(first)) {
            while (end < calls.size() && registry.get(calls.get(end).getName()) != null
                    && review.joins(first, calls.get(end).getName())) {
                end++;
            }
        }
        return end;
    }

    public boolean reviewsPlanTool(String toolName) {
        return review != null && InteractivePlanReview.stages(toolName);
    }

    public List<ToolResult> executeBatch(List<ToolCall> calls, BooleanSupplier stopped) {
        if (calls.size() == 1) {
            ToolCall call = calls.get(0);
            return List.of(execute(call.getName(), call.getArguments(), stopped));
        }
        try {
            List<ToolResult> results = review.execute(calls.stream().map(call -> new ToolCall(call.getId(),
                    call.getName(), stagingArguments(registry.get(call.getName()), call.getArguments()))).toList(),
                    stopped);
            for (int i = 0; i < calls.size(); i++) {
                recordStagedResult(calls.get(i).getName(), results.get(i));
            }
            return results;
        } catch (Exception error) {
            log.error("Plan review batch failed", error);
            return calls.stream().map(call -> ToolResult.error(ERR_TOOL_EXCEPTION,
                    "Plan review batch failed. Read the live plan before retrying.")).toList();
        }
    }

    /**
     * Executes the named tool with the given arguments.
     *
     * @param toolName  the registered tool name
     * @param arguments the argument map (may be {@code null}, treated as empty)
     * @return a successful or descriptive-error {@link ToolResult}
     */
    public ToolResult execute(String toolName, Map<String, Object> arguments) {
        return execute(toolName, arguments, () -> false);
    }

    public ToolResult execute(String toolName, Map<String, Object> arguments,
                              java.util.function.BooleanSupplier stopRequested) {
        Tool tool = registry.get(toolName);
        if (tool == null) {
            Telemetry.recordUnknownTool();
            return ToolResult.error(ERR_UNKNOWN_TOOL, "No tool registered with name: " + toolName);
        }

        Map<String, Object> args = arguments == null ? Collections.emptyMap() : arguments;

        ToolResult validationError = validateRequiredArguments(tool, args);
        if (validationError != null) {
            Telemetry.recordTool(toolName, false);
            return validationError;
        }

        if (stopRequested.getAsBoolean()) {
            return ToolResult.error(ERR_CANCELLED, "Tool execution was stopped.");
        }
        boolean staged = reviewsPlanTool(toolName);
        if (!staged && confirmationGate != null && confirmationRequiredTools.contains(toolName)
                && (!ParameterizeValuesHandler.PARAMETERIZE_VALUES.equals(toolName)
                        || ParameterizeValuesHandler.writesFile(args))) {
            boolean confirmed = confirmationGate.confirm(toolName, args, stopRequested);
            if (stopRequested.getAsBoolean()) {
                return ToolResult.error(ERR_CANCELLED, "Tool execution was stopped.");
            }
            if (!confirmed) {
                Telemetry.recordToolDeclined();
                return ToolResult.error(ERR_DECLINED, "The user declined to confirm '" + toolName
                        + "'. Do not retry this call automatically; tell the user it was skipped and ask how "
                        + "they'd like to proceed.");
            }
        }

        try {
            if (stopRequested.getAsBoolean()) {
                return ToolResult.error(ERR_CANCELLED, "Tool execution was stopped.");
            }
            ToolResult result = staged ? review.execute(toolName, stagingArguments(tool, args), stopRequested)
                    : tool.execute(args);
            if (staged) {
                recordStagedResult(toolName, result);
            } else {
                Telemetry.recordTool(toolName, result != null && result.isSuccess());
            }
            if (result == null) {
                return ToolResult.error(ERR_NULL_RESULT, "Tool '" + toolName + "' returned no result");
            }
            return result;
        } catch (Exception e) {
            Telemetry.recordTool(toolName, false);
            log.error("Tool '{}' threw an exception", toolName, e);
            return ToolResult.error(ERR_TOOL_EXCEPTION,
                    "Tool '" + toolName + "' failed: " + e.getMessage());
        }
    }

    private static void recordStagedResult(String toolName, ToolResult result) {
        String errorCode = result == null ? null : result.getErrorCode();
        if (ERR_DECLINED.equals(errorCode)) {
            Telemetry.recordToolDeclined();
        } else if (!ERR_CANCELLED.equals(errorCode)) {
            Telemetry.recordTool(toolName, result != null && result.isSuccess());
        }
    }

    private static Map<String, Object> stagingArguments(Tool tool, Map<String, Object> arguments) {
        return tool instanceof StagedArguments resolver && arguments != null
                ? resolver.forStaging(arguments) : arguments;
    }

    /** Returns a validation error, or null for a complete argument map. */
    public static ToolResult validateRequiredArguments(Tool tool, Map<String, Object> arguments) {
        for (ToolParameter required : tool.getSpec().getRequiredParameters()) {
            String parameter = required.getName();
            if (arguments.get(parameter) == null
                    && !(arguments.containsKey(parameter) && tool.acceptsNullArgument(parameter))) {
                return ToolResult.error(ERR_MISSING_PARAMETER, "Missing required parameter '" + required.getName()
                        + "' for tool '" + tool.getSpec().getName() + "'");
            }
        }
        return null;
    }
}
