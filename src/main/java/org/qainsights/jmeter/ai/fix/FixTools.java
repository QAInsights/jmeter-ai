package org.qainsights.jmeter.ai.fix;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import org.qainsights.jmeter.ai.agent.jmeter.EdtExecutor;
import org.qainsights.jmeter.ai.agent.tool.Tool;
import org.qainsights.jmeter.ai.agent.tool.ToolRegistry;
import org.qainsights.jmeter.ai.agent.tool.ToolResult;
import org.qainsights.jmeter.ai.agent.tool.ToolSpec;
import org.qainsights.jmeter.ai.agent.tool.handlers.AddElementHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.ApplyCorrelationHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.FindCorrelationCandidatesHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.ReadToolHandlers;
import org.qainsights.jmeter.ai.agent.tool.handlers.SetPropertyListHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.SetStructuredPropertyListHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.UpdateElementPropertyHandler;

public final class FixTools {
    public static final Set<String> NAMES = Set.of(
            ReadToolHandlers.GET_TREE_STATE,
            ReadToolHandlers.GET_ELEMENT_CONFIG,
            ReadToolHandlers.GET_ELEMENT_CHILDREN,
            ReadToolHandlers.GET_ELEMENT_SCHEMA,
            AddElementHandler.ADD_ELEMENT,
            UpdateElementPropertyHandler.UPDATE_ELEMENT_PROPERTY,
            SetPropertyListHandler.SET_PROPERTY_LIST,
            SetStructuredPropertyListHandler.SET_STRUCTURED_PROPERTY_LIST,
            FindCorrelationCandidatesHandler.FIND_CORRELATION_CANDIDATES,
            ApplyCorrelationHandler.APPLY_CORRELATION);

    private FixTools() {
    }

    public static ToolRegistry guardEdits(ToolRegistry tools, BooleanSupplier planMatches) {
        ToolRegistry guarded = new ToolRegistry();
        for (Tool tool : tools.getAll()) {
            switch (tool.getSpec().getName()) {
                case AddElementHandler.ADD_ELEMENT, UpdateElementPropertyHandler.UPDATE_ELEMENT_PROPERTY,
                        SetPropertyListHandler.SET_PROPERTY_LIST,
                        SetStructuredPropertyListHandler.SET_STRUCTURED_PROPERTY_LIST,
                        ApplyCorrelationHandler.APPLY_CORRELATION -> guarded.register(new Tool() {
                    @Override
                    public ToolSpec getSpec() {
                        return tool.getSpec();
                    }

                    @Override
                    public ToolResult execute(Map<String, Object> arguments) {
                        var result = new AtomicReference<ToolResult>();
                        EdtExecutor.swing().run(() -> result.set(planMatches.getAsBoolean()
                                ? tool.execute(arguments)
                                : ToolResult.error("plan_changed", FixLoop.PLAN_CHANGED)));
                        return result.get();
                    }
                });
                default -> guarded.register(tool);
            }
        }
        return guarded;
    }
}
