package org.qainsights.jmeter.ai.agent.tool.handlers;

import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;
import java.util.function.Supplier;

import org.apache.jmeter.config.Argument;
import org.apache.jmeter.config.Arguments;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.protocol.java.control.gui.JavaTestSamplerGui;
import org.apache.jmeter.protocol.java.sampler.JavaSampler;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.testelement.property.NullProperty;
import org.apache.jmeter.visualizers.backend.BackendListener;
import org.apache.jmeter.visualizers.backend.BackendListenerClient;
import org.apache.jmeter.visualizers.backend.graphite.GraphiteBackendListenerClient;
import org.apache.jmeter.visualizers.backend.influxdb.InfluxdbBackendListenerClient;
import org.qainsights.jmeter.ai.agent.jmeter.EdtExecutor;
import org.qainsights.jmeter.ai.agent.jmeter.ElementIdResolver;
import org.qainsights.jmeter.ai.agent.jmeter.GuiElementAdder;
import org.qainsights.jmeter.ai.agent.jmeter.JavaSamplerClients;
import org.qainsights.jmeter.ai.agent.jmeter.JMeterTreeMutator;
import org.qainsights.jmeter.ai.agent.schema.ElementPropertyCatalog;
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
 * configures a detached element before inserting it. On success it returns the new
 * element's tree-path id so the agent can address it in follow-up calls.
 */
public final class AddElementHandler {

    public static final String ADD_ELEMENT = "add_element";

    public static final String ERR_NO_TEST_PLAN = "no_test_plan";
    public static final String ERR_UNKNOWN_ELEMENT_TYPE = "unknown_element_type";
    public static final String ERR_PARENT_NOT_FOUND = "parent_not_found";
    public static final String ERR_ADD_FAILED = "add_failed";
    public static final String ERR_INVALID_CONFIG = "invalid_config";

    @FunctionalInterface
    public interface ElementFactory {
        TestElement create(JMeterTreeNode parent, String alias, String name) throws ReflectiveOperationException;
    }

    private final Supplier<JMeterTreeNode> rootSupplier;
    private final ElementIdResolver resolver;
    private final SchemaGrounding schema;
    private final ElementFactory factory;
    private final BiFunction<JMeterTreeNode, TestElement, JMeterTreeNode> configuredAdder;
    private final JavaSamplerClients.Configurator configureJava;
    private final EdtExecutor edt;

    /** Production constructor wiring the live JMeter tree and GUI-backed adder. */
    public AddElementHandler() {
        this(ReadToolHandlers.guiPackageTree()::getRoot, new ElementIdResolver(),
                new SchemaGrounding(), JMeterElementManager::createDetachedElement,
                GuiElementAdder.revealing()::addConfigured, JavaSamplerClients::configure, EdtExecutor.swing());
    }

    public AddElementHandler(Supplier<JMeterTreeNode> rootSupplier, ElementIdResolver resolver,
                             SchemaGrounding schema, ElementFactory factory,
                             BiFunction<JMeterTreeNode, TestElement, JMeterTreeNode> configuredAdder,
                             JavaSamplerClients.Configurator configureJava, EdtExecutor edt) {
        this.rootSupplier = rootSupplier;
        this.resolver = resolver;
        this.schema = schema;
        this.factory = factory;
        this.configuredAdder = configuredAdder;
        this.configureJava = configureJava;
        this.edt = edt;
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
                .addParameter(ToolParameter.builder("config", ParamType.OBJECT)
                        .description("Initial properties keyed by their JMeter names or supported aliases. "
                                + "Use scalar values, arrays of strings, or arrays of objects as described by "
                                + "get_element_schema. Required intent must be configured before adding.")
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
                AtomicReference<ToolResult> result = new AtomicReference<>();
                edt.run(() -> result.set(handle(arguments)));
                return result.get();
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
        if (parent == null && ("TestPlan".equalsIgnoreCase(parentId.strip())
                || "Test Plan".equalsIgnoreCase(parentId.strip()))) {
            parent = resolver.soleTestPlan(root);
        }
        if (parent == null) {
            return ToolResult.error(ERR_PARENT_NOT_FOUND, ReadToolHandlers.elementNotFoundHint(parentId));
        }

        String name = optionalName(args.get("name"));
        boolean javaRequest = "JavaSampler".equals(elementType.getType());
        Object classname = args.get("classname");
        if (!javaRequest && classname instanceof String text && text.isBlank()) {
            classname = null;
        }
        if (classname != null && (!javaRequest || !(classname instanceof String))) {
            return ToolResult.error("invalid_classname", "'classname' must be a string and only applies to Java Request.");
        }
        Map<?, ?> config = PlanEditArguments.object(args.get("config"));
        if (config == null) {
            return ToolResult.error(ERR_INVALID_CONFIG, "'config' must be an object keyed by JMeter property names.");
        }
        JMeterTreeNode created = null;
        try {
            TestElement element = javaRequest ? newJavaSampler(parent, name)
                    : factory.create(parent, elementType.getAddAlias(), name);
            if (element != null) {
                String typeName = elementType.getType();
                String selectedClient = (String) classname;
                if (javaRequest) {
                    for (var entry : config.entrySet()) {
                        if (JavaSampler.CLASSNAME.equalsIgnoreCase(string(entry.getKey()).trim())) {
                            if (selectedClient != null || !(entry.getValue() instanceof String client)) {
                                return ToolResult.error("invalid_classname",
                                        "Specify one Java Request classname as a string, in 'config' or 'classname'.");
                            }
                            selectedClient = client;
                        }
                    }
                }
                Set<String> supplied = new HashSet<>();
                ToolResult invalid = applyConfig(typeName, element, config, supplied);
                if (invalid != null) {
                    return invalid;
                }
                if (supplied.contains(TestElement.NAME)) {
                    name = element.getName();
                }
                var missing = ElementPropertyCatalog.missingInitialProperties(typeName, element, supplied);
                if (!missing.isEmpty()) {
                    return ToolResult.error(ERR_INVALID_CONFIG, "Missing required config for " + typeName + ": "
                            + String.join(", ", missing) + ". Call get_element_schema for expected values.");
                }
                var invalidCombination = ElementPropertyCatalog.invalidInitialCombination(typeName, element);
                if (invalidCombination.isPresent()) {
                    return ToolResult.error(ERR_INVALID_CONFIG, invalidCombination.get());
                }
                if (element instanceof JavaSampler sampler) {
                    configureJava.configure(parent, sampler,
                            selectedClient == null ? JavaSamplerClients.DEFAULT_CLIENT : selectedClient);
                }
                created = configuredAdder.apply(parent, element);
            }
        } catch (JavaSamplerClients.InvalidClientException e) {
            return ToolResult.error("invalid_classname", e.getMessage());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return ToolResult.error(ERR_ADD_FAILED, "Could not create '" + elementType.getType()
                    + "': " + e.getClass().getSimpleName() + ".");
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

    private JavaSampler newJavaSampler(JMeterTreeNode parent, String name) {
        if (!JMeterElementManager.isNodeCompatible(parent, "javarequest")) {
            return null;
        }
        JavaSampler sampler = new JavaSampler();
        sampler.setName(name == null ? "Java Request" : name);
        sampler.setProperty(TestElement.GUI_CLASS, JavaTestSamplerGui.class.getName());
        sampler.setProperty(TestElement.TEST_CLASS, JavaSampler.class.getName());
        return sampler;
    }

    private ToolResult applyConfig(String type, TestElement element, Map<?, ?> config, Set<String> seen) {
        var node = new JMeterTreeNode(element, null);
        var scalars = new UpdateElementPropertyHandler(rootSupplier, resolver,
                (ignored, key, value) -> JMeterTreeMutator.applyScalar(element, key, value));
        var lists = new SetPropertyListHandler(rootSupplier, resolver,
                (ignored, key, values) -> JMeterTreeMutator.applyPropertyList(element, key, values));
        var structured = new SetStructuredPropertyListHandler(rootSupplier, resolver,
                (ignored, key, entries) -> JMeterTreeMutator.applyStructuredPropertyList(element, key, entries));
        var entries = new ArrayList<>(config.entrySet());
        entries.sort(Comparator.comparing(entry -> {
            String key = string(entry.getKey()).trim();
            return "UserParameters.thread_values".equalsIgnoreCase(key)
                    || element instanceof BackendListener && BackendListener.ARGUMENTS.equalsIgnoreCase(key);
        }));
        for (var entry : entries) {
            String property = string(entry.getKey()).trim();
            if (element instanceof JavaSampler && JavaSampler.CLASSNAME.equalsIgnoreCase(property)) {
                continue;
            }
            var flat = ElementPropertyCatalog.resolveFlatStringListProperty(type, property);
            var objects = ElementPropertyCatalog.resolveStructuredListProperty(type, property);
            String metadata = metadataKey(property);
            String key = metadata != null ? metadata : flat.or(() -> objects)
                    .or(() -> ElementPropertyCatalog.resolveScalarProperty(type, property)).orElse(property);
            if (!seen.add(key)) {
                return ToolResult.error(ERR_INVALID_CONFIG, "Duplicate config property '" + key + "'.");
            }
            Object value = entry.getValue();
            if (value == null) {
                return ToolResult.error(ERR_INVALID_CONFIG, "Config property '" + key + "' cannot be null.");
            }
            ToolResult result;
            if (metadata != null) {
                ToolResult invalid = applyMetadata(element, key, value);
                if (invalid != null) {
                    return invalid;
                }
                continue;
            } else if (flat.isPresent()) {
                result = lists.apply(node, type, Map.of("property", key, "values", value));
            } else if (objects.isPresent()) {
                Arguments defaults = element instanceof BackendListener backend ? backend.getArguments() : null;
                result = structured.apply(node, type, Map.of("property", key, "entries", value));
                if (result.isSuccess() && element instanceof BackendListener backend) {
                    ToolResult invalid = configureBackend(backend, defaults);
                    if (invalid != null) {
                        return invalid;
                    }
                }
            } else {
                if (!isScalarConfigProperty(type, element, key)) {
                    return ToolResult.error(ERR_INVALID_CONFIG, "Unknown or unsupported config property '" + key
                            + "' for " + type + ". Call get_element_schema for supported fields.");
                }
                if (PlanEditArguments.isScalar(value)) {
                    var invalid = ElementPropertyCatalog.invalidInitialValue(type, key, String.valueOf(value));
                    if (invalid.isPresent()) {
                        return ToolResult.error(ERR_INVALID_CONFIG, invalid.get());
                    }
                }
                result = scalars.apply(node, type, Map.of("property", key, "value", value));
            }
            if (!result.isSuccess()) {
                return ToolResult.error(ERR_INVALID_CONFIG, "Invalid config property '" + key + "': "
                        + result.getMessage());
            }
        }
        return null;
    }

    private static String metadataKey(String property) {
        return switch (property.toLowerCase(Locale.ROOT)) {
            case "name", "testelement.name" -> TestElement.NAME;
            case "enabled", "testelement.enabled" -> TestElement.ENABLED;
            case "comments", "testelement.comments", "testplan.comments" -> TestElement.COMMENTS;
            default -> null;
        };
    }

    private static ToolResult applyMetadata(TestElement element, String key, Object value) {
        if (TestElement.ENABLED.equals(key)) {
            String literal = string(value).strip();
            if (!"true".equalsIgnoreCase(literal) && !"false".equalsIgnoreCase(literal)) {
                return ToolResult.error(ERR_INVALID_CONFIG, "Config property '" + key + "' must be true or false.");
            }
            element.setEnabled(Boolean.parseBoolean(literal));
        } else if (!(value instanceof String text)) {
            return ToolResult.error(ERR_INVALID_CONFIG, "Config property '" + key + "' must be text.");
        } else if (TestElement.NAME.equals(key)) {
            element.setName(text);
        } else {
            element.setComment(text);
        }
        return null;
    }

    private static ToolResult configureBackend(BackendListener backend, Arguments defaults) {
        var overrides = backend.getArguments().getArgumentsAsMap();
        String classname = backend.getClassname().trim();
        if (!isLoadableBackendClient(classname)) {
            return ToolResult.error(ERR_INVALID_CONFIG, "Invalid Backend Listener classname '" + classname
                    + "'. Choose an installed, public BackendListenerClient with a public no-argument constructor.");
        }
        backend.setClassname(classname);
        String endpoint;
        if (InfluxdbBackendListenerClient.class.getName().equals(classname)) {
            endpoint = "influxdbUrl";
            defaults = new InfluxdbBackendListenerClient().getDefaultParameters();
        } else if (GraphiteBackendListenerClient.class.getName().equals(classname)) {
            endpoint = "graphiteHost";
        } else {
            return null;
        }
        if (overrides.getOrDefault(endpoint, "").isBlank()) {
            return ToolResult.error(ERR_INVALID_CONFIG, "Specify a non-blank backend endpoint '" + endpoint
                    + "' in config.arguments.");
        }
        for (var argument : defaults.getArguments()) {
            if (argument.getObjectValue() instanceof Argument parameter
                    && !overrides.containsKey(parameter.getName())) {
                backend.getArguments().addArgument(parameter);
            }
        }
        return null;
    }

    private static boolean isLoadableBackendClient(String classname) {
        try {
            Class<?> client = Class.forName(classname, false, Thread.currentThread().getContextClassLoader());
            client.getConstructor();
            return BackendListenerClient.class.isAssignableFrom(client)
                    && Modifier.isPublic(client.getModifiers())
                    && !Modifier.isAbstract(client.getModifiers());
        } catch (ReflectiveOperationException | LinkageError | SecurityException e) {
            return false;
        }
    }

    private static boolean isScalarConfigProperty(String type, TestElement element, String key) {
        if (key.regionMatches(true, 0, "TestElement.", 0, "TestElement.".length())) {
            return false;
        }
        TestElement owner = JMeterTreeMutator.resolvePropertyOwner(element, key);
        return ElementPropertyCatalog.resolveScalarProperty(type, key).isPresent()
                || !(owner.getProperty(key) instanceof NullProperty)
                || owner.getSchema() != null && owner.getSchema().getProperties().containsKey(key);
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
