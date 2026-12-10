package org.qainsights.jmeter.ai.agent.tool.handlers;

import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Supplier;

import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.protocol.java.control.gui.JavaTestSamplerGui;
import org.apache.jmeter.protocol.java.sampler.JavaSampler;
import org.apache.jmeter.testelement.TestElement;
import org.qainsights.jmeter.ai.agent.jmeter.ElementAdder;
import org.qainsights.jmeter.ai.agent.jmeter.ElementIdResolver;
import org.qainsights.jmeter.ai.agent.jmeter.GuiElementAdder;
import org.qainsights.jmeter.ai.agent.jmeter.JavaSamplerClients;
import org.qainsights.jmeter.ai.agent.schema.SchemaGrounding;
import org.qainsights.jmeter.ai.agent.tool.ParamType;
import org.qainsights.jmeter.ai.agent.tool.Tool;
import org.qainsights.jmeter.ai.agent.tool.ToolParameter;
import org.qainsights.jmeter.ai.agent.tool.ToolResult;
import org.qainsights.jmeter.ai.agent.tool.ToolSpec;
import org.qainsights.jmeter.ai.utils.JMeterElementManager;

/**
 * The {@code add_element} agent tool. Resolves {@code parent_id} to a live tree
 * node, validates the requested {@code element_type} against the schema, then
 * delegates creation to an {@link ElementAdder}. On success it returns the new
 * element's tree-path id so the agent can address it in follow-up calls.
 */
public final class AddElementHandler {

    public static final String ADD_ELEMENT = "add_element";

    public static final String ERR_NO_TEST_PLAN = "no_test_plan";
    public static final String ERR_UNKNOWN_ELEMENT_TYPE = "unknown_element_type";
    public static final String ERR_PARENT_NOT_FOUND = "parent_not_found";
    public static final String ERR_ADD_FAILED = "add_failed";

    private final Supplier<JMeterTreeNode> rootSupplier;
    private final ElementIdResolver resolver;
    private final SchemaGrounding schema;
    private final ElementAdder adder;
    private final BiFunction<JMeterTreeNode, TestElement, JMeterTreeNode> configuredAdder;
    private final JavaSamplerClients.Configurator configureJava;

    /** Production constructor wiring the live JMeter tree and GUI-backed adder. */
    public AddElementHandler() {
        this(ReadToolHandlers.guiPackageTree()::getRoot, new ElementIdResolver(),
                new SchemaGrounding(), GuiElementAdder.revealing());
    }

    public AddElementHandler(Supplier<JMeterTreeNode> rootSupplier, ElementIdResolver resolver,
                             SchemaGrounding schema, ElementAdder adder) {
        this(rootSupplier, resolver, schema, adder, GuiElementAdder.revealing()::addConfigured,
                JavaSamplerClients::configure);
    }

    public AddElementHandler(Supplier<JMeterTreeNode> rootSupplier, ElementIdResolver resolver,
                             SchemaGrounding schema, ElementAdder adder,
                             BiFunction<JMeterTreeNode, TestElement, JMeterTreeNode> configuredAdder,
                             JavaSamplerClients.Configurator configureJava) {
        this.rootSupplier = rootSupplier;
        this.resolver = resolver;
        this.schema = schema;
        this.adder = adder;
        this.configuredAdder = configuredAdder;
        this.configureJava = configureJava;
    }

    public Tool tool() {
        ToolSpec spec = ToolSpec.builder(ADD_ELEMENT)
                .description("Adds a new JMeter element of the given type under the specified parent element.")
                .addParameter(ToolParameter.builder("element_type", ParamType.STRING)
                        .description("Type from the schema hierarchy, e.g. HTTPSamplerProxy (HTTP Request). "
                                + "Call get_element_schema with that type for valid parent types.")
                        .required(true).build())
                .addParameter(ToolParameter.builder("parent_id", ParamType.STRING)
                        .description("Tree-path id of the parent, e.g. 'Test Plan/Thread Group'.")
                        .required(true).build())
                .addParameter(ToolParameter.builder("name", ParamType.STRING)
                        .description("Optional name for the new element; a sensible default is used if omitted.")
                        .build())
                .addParameter(ToolParameter.builder("classname", ParamType.STRING)
                        .description("Java Request only: a full JavaSamplerClient class name from "
                                + "list_java_sampler_clients. Defaults to the bundled JavaTest if omitted.")
                        .build())
                .addPrecondition("parent_id must reference an element returned by get_tree_state")
                .addPrecondition("element_type must be a type from the provided schema hierarchy")
                .build();

        return new Tool() {
            @Override
            public ToolSpec getSpec() {
                return spec;
            }

            @Override
            public ToolResult execute(Map<String, Object> arguments) {
                return handle(arguments);
            }
        };
    }

    private ToolResult handle(Map<String, Object> args) {
        JMeterTreeNode root = rootSupplier.get();
        if (root == null) {
            return ToolResult.error(ERR_NO_TEST_PLAN, "No test plan is currently open.");
        }

        String type = string(args.get("element_type"));
        SchemaGrounding.ElementType elementType = schema.get(type);
        if (elementType == null) {
            return ToolResult.error(ERR_UNKNOWN_ELEMENT_TYPE,
                    "Unknown element type '" + type + "'. Choose a type from the provided schema hierarchy.");
        }

        String parentId = string(args.get("parent_id"));
        JMeterTreeNode parent = resolver.resolve(root, parentId);
        if (parent == null) {
            return ToolResult.error(ERR_PARENT_NOT_FOUND,
                    "No element with id '" + parentId + "'. Call get_tree_state to see current ids.");
        }

        String name = optionalName(args.get("name"));
        boolean javaRequest = "JavaSampler".equals(elementType.getType());
        Object classname = args.get("classname");
        if (classname != null && (!javaRequest || !(classname instanceof String))) {
            return ToolResult.error("invalid_classname", "'classname' must be a string and only applies to Java Request.");
        }
        JMeterTreeNode created;
        try {
            created = javaRequest ? addJavaSampler(parent, name,
                    classname == null ? JavaSamplerClients.DEFAULT_CLIENT : (String) classname)
                    : adder.add(parent, elementType.getAddAlias(), name);
        } catch (JavaSamplerClients.InvalidClientException e) {
            return ToolResult.error("invalid_classname", e.getMessage());
        }
        if (created == null) {
            return ToolResult.error(ERR_ADD_FAILED,
                    "Could not add '" + elementType.getType() + "' under '" + parentId + "' ("
                            + parent.getTestElement().getClass().getSimpleName() + "). Parent types listed for "
                            + elementType.getType() + ": " + String.join(", ", elementType.getValidParents())
                            + ". If the parent is invalid, use get_tree_state to find a suitable parent id.");
        }

        String label = name == null ? type : type + " '" + name + "'";
        return ToolResult.ok("Added " + label + " under '" + parentId + "'. New element id: "
                + resolver.idOf(created));
    }

    private JMeterTreeNode addJavaSampler(JMeterTreeNode parent, String name, String classname) {
        if (!JMeterElementManager.isNodeCompatible(parent, "javarequest")) {
            return null;
        }
        JavaSampler sampler = new JavaSampler();
        sampler.setName(name == null ? "Java Request" : name);
        sampler.setProperty(TestElement.GUI_CLASS, JavaTestSamplerGui.class.getName());
        sampler.setProperty(TestElement.TEST_CLASS, JavaSampler.class.getName());
        configureJava.configure(parent, sampler, classname);
        return configuredAdder.apply(parent, sampler);
    }

    private static String optionalName(Object raw) {
        if (raw == null) {
            return null;
        }
        String value = String.valueOf(raw).trim();
        return value.isEmpty() ? null : value;
    }

    private static String string(Object value) {
        return value == null ? "" : String.valueOf(value);
    }
}
