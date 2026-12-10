package org.qainsights.jmeter.ai.agent.tool.handlers;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.JMeterGUIComponent;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.protocol.http.control.AuthManager;
import org.apache.jmeter.protocol.http.control.HeaderManager;
import org.qainsights.jmeter.ai.agent.jmeter.EdtExecutor;
import org.qainsights.jmeter.ai.agent.jmeter.ElementIdResolver;
import org.qainsights.jmeter.ai.agent.jmeter.JMeterTreeMutator;
import org.qainsights.jmeter.ai.agent.jmeter.StructuredPropertyListUpdater;
import org.qainsights.jmeter.ai.agent.schema.ElementPropertyCatalog;
import org.qainsights.jmeter.ai.agent.tool.ParamType;
import org.qainsights.jmeter.ai.agent.tool.Tool;
import org.qainsights.jmeter.ai.agent.tool.ToolParameter;
import org.qainsights.jmeter.ai.agent.tool.ToolResult;
import org.qainsights.jmeter.ai.agent.tool.ToolSpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The {@code set_structured_property_list} agent tool. Replaces a structured
 * list property (HTTP headers, User Defined Variables/HTTP parameters, or
 * HTTP Authorization entries) with the given entries, in full. Only usable
 * for properties curated in {@link ElementPropertyCatalog#isStructuredListProperty};
 * flat string lists (e.g. a Response Assertion's patterns) use
 * {@code set_property_list} instead.
 */
public final class SetStructuredPropertyListHandler {

    private static final Logger log = LoggerFactory.getLogger(SetStructuredPropertyListHandler.class);

    public static final String SET_STRUCTURED_PROPERTY_LIST = "set_structured_property_list";

    public static final String ERR_NO_TEST_PLAN = "no_test_plan";
    public static final String ERR_ELEMENT_NOT_FOUND = "element_not_found";
    public static final String ERR_INVALID_PROPERTY = "invalid_property";
    public static final String ERR_UNSUPPORTED_PROPERTY = "unsupported_property";
    public static final String ERR_INVALID_ENTRIES = "invalid_entries";
    public static final String ERR_UPDATE_FAILED = "update_failed";

    private static final String AUTH_LIST = "AuthManager.auth_list";
    private static final List<String> MECHANISMS = Arrays.stream(AuthManager.Mechanism.values())
            .map(Enum::name).toList();

    private final Supplier<JMeterTreeNode> rootSupplier;
    private final ElementIdResolver resolver;
    private final StructuredPropertyListUpdater updater;

    /** Production constructor wiring the live JMeter tree and tree mutator. */
    public SetStructuredPropertyListHandler() {
        this(ReadToolHandlers.guiPackageTree()::getRoot, new ElementIdResolver(), defaultUpdater());
    }

    public SetStructuredPropertyListHandler(Supplier<JMeterTreeNode> rootSupplier, ElementIdResolver resolver,
                                             StructuredPropertyListUpdater updater) {
        this.rootSupplier = rootSupplier;
        this.resolver = resolver;
        this.updater = updater;
    }

    public Tool tool() {
        ToolSpec spec = ToolSpec.builder(SET_STRUCTURED_PROPERTY_LIST)
                .description("Replaces a structured list property (HTTP headers, User Defined Variables/HTTP "
                        + "parameters, an HTTP Request's own parameters, or HTTP Authorization entries) with the "
                        + "given entries, in full. Each entry's expected fields depend on 'property': "
                        + "HeaderManager.headers, Arguments.arguments and HTTPsampler.Arguments expect "
                        + "{name, value} (header names cannot be blank); AuthManager.auth_list expects "
                        + "{url, username, password, domain, realm, mechanism} (mechanism is one of "
                        + String.join(", ", MECHANISMS) + ").")
                .addParameter(ToolParameter.builder("element_id", ParamType.STRING)
                        .description("Tree-path id of the element, e.g. "
                                + "'Test Plan/Thread Group/HTTP Request/HTTP Header Manager'.")
                        .required(true).build())
                .addParameter(ToolParameter.builder("property", ParamType.STRING)
                        .description("JMeter structured list property key, e.g. HeaderManager.headers.")
                        .required(true).build())
                .addParameter(ToolParameter.builder("entries", ParamType.OBJECT_ARRAY)
                        .description("A JSON array of objects, e.g. [{\"name\":\"Accept\",\"value\":\"application/json\"}] "
                                + "for headers. Replaces existing entries; [] clears the list. See the tool "
                                + "description for the fields each entry needs.")
                        .required(true).build())
                .addPrecondition("element_id must reference an element returned by get_tree_state")
                .addPrecondition("property must be a supported structured list property for that element type "
                        + "(see get_element_schema); flat string lists like a Response Assertion's patterns "
                        + "are not supported here - use set_property_list")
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

        String elementId = string(args.get("element_id"));
        JMeterTreeNode node = resolver.resolve(root, elementId);
        if (node == null) {
            return ToolResult.error(ERR_ELEMENT_NOT_FOUND,
                    "No element with id '" + elementId + "'. Call get_tree_state to see current ids.");
        }

        return apply(node, elementId, args);
    }

    ToolResult apply(JMeterTreeNode node, String elementId, Map<String, Object> args) {
        String property = string(args.get("property")).trim();
        if (property.isEmpty()) {
            return ToolResult.error(ERR_INVALID_PROPERTY, "A non-empty 'property' key is required.");
        }

        String type = node.getTestElement() == null ? null : node.getTestElement().getClass().getSimpleName();
        Optional<String> canonical = ElementPropertyCatalog.resolveStructuredListProperty(type, property);
        if (!canonical.isPresent()) {
            return unsupportedPropertyError(type, property);
        }

        String resolvedProperty = canonical.get();
        List<?> rawEntries = PlanEditArguments.array(args.get("entries"));
        String fields = switch (resolvedProperty) {
            case AUTH_LIST -> "{url, username, password, domain, realm, mechanism}";
            case "UserParameters.thread_values" -> "one object per user, keyed by variable name";
            default -> "{name, value}";
        };
        if (rawEntries == null) {
            return ToolResult.error(ERR_INVALID_ENTRIES, "'entries' must be a JSON array of objects shaped "
                    + fields + "; use [] to clear the list.");
        }
        List<Map<String, String>> entries = new ArrayList<>();
        for (int i = 0; i < rawEntries.size(); i++) {
            if (!(rawEntries.get(i) instanceof Map<?, ?> rawEntry)) {
                return ToolResult.error(ERR_INVALID_ENTRIES, "'entries[" + i + "]' must be an object shaped " + fields + ".");
            }
            Map<String, String> entry = new LinkedHashMap<>();
            for (Map.Entry<?, ?> field : rawEntry.entrySet()) {
                Object value = field.getValue();
                if (value != null && !PlanEditArguments.isScalar(value)) {
                    return ToolResult.error(ERR_INVALID_ENTRIES, "Fields in 'entries[" + i
                            + "]' must be strings, not objects or arrays. Expected fields: " + fields + ".");
                }
                entry.put(String.valueOf(field.getKey()), value == null ? "" : String.valueOf(value));
            }
            if (HeaderManager.HEADERS.equals(resolvedProperty) && entry.getOrDefault("name", "").isBlank()) {
                return ToolResult.error(ERR_INVALID_ENTRIES, "'entries[" + i
                        + "].name' is required for HTTP headers. Supply a non-blank header name, e.g. 'Accept'.");
            }
            if (AUTH_LIST.equals(resolvedProperty) && entry.containsKey("mechanism")) {
                String mechanism = entry.get("mechanism").trim().toUpperCase(Locale.ROOT);
                if (!mechanism.isEmpty() && !MECHANISMS.contains(mechanism)) {
                    return ToolResult.error(ERR_INVALID_ENTRIES, "'entries[" + i + "].mechanism' must be one of: "
                            + String.join(", ", MECHANISMS) + ".");
                }
                entry.put("mechanism", mechanism);
            }
            entries.add(entry);
        }

        if (!updater.update(node, resolvedProperty, entries)) {
            return ToolResult.error(ERR_UPDATE_FAILED,
                    "Could not set '" + resolvedProperty + "' on '" + elementId + "'. Check that each entry has the "
                            + "fields described in get_element_schema for " + type + ".");
        }

        return ToolResult.ok("Set '" + resolvedProperty + "' on '" + elementId + "' with " + entries.size() + " entrie(s).");
    }

    private static ToolResult unsupportedPropertyError(String type, String property) {
        if (ElementPropertyCatalog.resolveFlatStringListProperty(type, property).isPresent()) {
            return ToolResult.error(ERR_UNSUPPORTED_PROPERTY,
                    "'" + property + "' is a flat string-list property for " + type
                            + ". Use set_property_list instead.");
        }
        Optional<String> scalar = ElementPropertyCatalog.resolveScalarProperty(type, property);
        if (scalar.isPresent()) {
            return ToolResult.error(ERR_UNSUPPORTED_PROPERTY,
                    "'" + property + "' is a scalar property for " + type
                            + ". Use update_element_property with '" + scalar.get() + "' instead.");
        }
        List<String> supported = ElementPropertyCatalog.structuredListPropertiesFor(type);
        if (!supported.isEmpty()) {
            return ToolResult.error(ERR_UNSUPPORTED_PROPERTY,
                    "'" + property + "' is not a supported structured list property for " + type
                            + ". Supported structured list properties for " + type + ": "
                            + String.join(", ", supported) + ".");
        }
        return ToolResult.error(ERR_UNSUPPORTED_PROPERTY,
                "'" + property + "' is not a supported structured list property for " + type
                        + ". Check get_element_schema for the properties set_structured_property_list "
                        + "supports on that type.");
    }

    /** Live updater that keeps the open editor panel in sync (mirrors {@code SetPropertyListHandler}). */
    private static StructuredPropertyListUpdater defaultUpdater() {
        JMeterTreeMutator mutator = new JMeterTreeMutator();
        EdtExecutor edt = EdtExecutor.swing();
        return (node, property, entries) -> {
            GuiPackage gui = GuiPackage.getInstance();
            if (gui == null) {
                return false;
            }
            boolean isCurrent = node == currentNode(gui);
            if (isCurrent) {
                edt.run(gui::updateCurrentNode);
            }
            if (!mutator.replaceStructuredPropertyList(gui.getTreeModel(), node, property, entries)) {
                return false;
            }
            edt.run(() -> reloadPanel(gui, node, isCurrent));
            return true;
        };
    }

    private static JMeterTreeNode currentNode(GuiPackage gui) {
        return gui.getTreeListener() == null ? null : gui.getTreeListener().getCurrentNode();
    }

    private static void reloadPanel(GuiPackage gui, JMeterTreeNode node, boolean isCurrent) {
        try {
            if (isCurrent) {
                JMeterGUIComponent comp = gui.getGui(node.getTestElement());
                if (comp != null) {
                    comp.clearGui();
                    comp.configure(node.getTestElement());
                }
            }
            gui.getMainFrame().repaint();
        } catch (RuntimeException e) {
            log.warn("Could not refresh GUI after structured property list update", e);
        }
    }

    private static String string(Object value) {
        return value == null ? "" : String.valueOf(value);
    }
}
