package org.qainsights.jmeter.ai.fix;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import org.qainsights.jmeter.ai.agent.jmeter.EdtExecutor;
import org.qainsights.jmeter.ai.agent.jmeter.JavaSamplerClients;
import org.qainsights.jmeter.ai.agent.schema.SchemaGrounding;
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
        SchemaGrounding schema = new SchemaGrounding();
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
                    public boolean acceptsNullArgument(String parameter) {
                        return tool.acceptsNullArgument(parameter);
                    }

                    @Override
                    public ToolResult execute(Map<String, Object> arguments) {
                        var result = new AtomicReference<ToolResult>();
                        EdtExecutor.swing().run(() -> {
                            if (!planMatches.getAsBoolean()) {
                                result.set(ToolResult.error("plan_changed", FixLoop.PLAN_CHANGED));
                            } else if (changesJavaClient(schema, tool.getSpec().getName(), arguments)) {
                                result.set(ToolResult.error("unsupported_java_client_edit",
                                        "Make it pass cannot change Java Request clients or the Test Plan classpath."));
                            } else {
                                result.set(tool.execute(arguments));
                            }
                        });
                        return result.get();
                    }
                });
                default -> guarded.register(tool);
            }
        }
        return guarded;
    }

    private static boolean changesJavaClient(SchemaGrounding schema, String tool, Map<String, Object> arguments) {
        if (arguments == null) {
            return false;
        }
        if (UpdateElementPropertyHandler.UPDATE_ELEMENT_PROPERTY.equals(tool)) {
            return JavaSamplerClients.isClientConfigurationProperty(arguments.get("property"));
        }
        if (AddElementHandler.ADD_ELEMENT.equals(tool) && arguments.get("element_type") instanceof String type) {
            SchemaGrounding.ElementType element = schema.get(type);
            return element != null && "JavaSampler".equals(element.getType());
        }
        return false;
    }
}
