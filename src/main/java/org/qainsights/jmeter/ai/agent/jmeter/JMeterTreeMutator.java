package org.qainsights.jmeter.ai.agent.jmeter;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import javax.swing.tree.TreeNode;

import org.apache.jmeter.config.Argument;
import org.apache.jmeter.config.Arguments;
import org.apache.jmeter.control.ModuleController;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.modifiers.UserParameters;
import org.apache.jmeter.protocol.http.control.AuthManager;
import org.apache.jmeter.protocol.http.control.Authorization;
import org.apache.jmeter.protocol.http.control.Header;
import org.apache.jmeter.protocol.http.control.HeaderManager;
import org.apache.jmeter.protocol.http.sampler.HTTPSamplerBase;
import org.apache.jmeter.protocol.http.util.HTTPArgument;
import org.apache.jmeter.protocol.java.sampler.JavaSampler;
import org.apache.jmeter.visualizers.backend.BackendListener;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.testelement.TestElementSchema;
import org.apache.jmeter.testelement.property.CollectionProperty;
import org.apache.jmeter.testelement.property.JMeterProperty;
import org.apache.jmeter.testelement.property.MapProperty;
import org.apache.jmeter.testelement.property.NullProperty;
import org.apache.jmeter.testelement.property.PropertyIterator;
import org.apache.jmeter.testelement.property.StringProperty;
import org.apache.jmeter.testelement.property.TestElementProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Performs structural mutations on the live JMeter tree (property updates,
 * enable/disable, move, delete) and fires the corresponding tree-model events
 * so the GUI refreshes. All mutations run on the EDT via an injected
 * {@link EdtExecutor}; tests pass {@link EdtExecutor#direct()}.
 * <p>
 * Each method returns {@code true} on success and {@code false} when a guard is
 * violated (null inputs, missing element, root operation, unsafe delete) or the
 * underlying JMeter call fails. Callers translate {@code false} into a
 * descriptive tool error for agent self-correction.
 */
public final class JMeterTreeMutator {

    private static final Logger log = LoggerFactory.getLogger(JMeterTreeMutator.class);

    private final EdtExecutor edt;
    private final Consumer<JMeterTreeNode> refresh;
    private final JavaSamplerClients.Configurator configureJava;

    public JMeterTreeMutator() {
        this(EdtExecutor.swing());
    }

    public JMeterTreeMutator(EdtExecutor edt) {
        this(edt, JMeterTreeMutator::refreshIfSelected);
    }

    public JMeterTreeMutator(EdtExecutor edt, Consumer<JMeterTreeNode> refresh) {
        this(edt, refresh, JavaSamplerClients::configure);
    }

    public JMeterTreeMutator(EdtExecutor edt, Consumer<JMeterTreeNode> refresh,
                             JavaSamplerClients.Configurator configureJava) {
        this.edt = edt == null ? EdtExecutor.swing() : edt;
        this.refresh = refresh;
        this.configureJava = configureJava;
    }

    private void nodeChanged(JMeterTreeModel model, JMeterTreeNode node) {
        model.nodeChanged(node);
        refresh.accept(node);
    }

    private static void refreshIfSelected(JMeterTreeNode node) {
        GuiPackage guiPackage = GuiPackage.getInstance();
        if (guiPackage != null && node == guiPackage.getCurrentNode()) {
            guiPackage.refreshCurrentGui();
        }
    }

    /**
     * Sets a scalar property on the node's test element. Refuses to overwrite a
     * property that is currently a collection/map/nested element (e.g. an
     * assertion's pattern list or a header manager's headers) - doing so would
     * replace it with a plain {@code StringProperty} of the same name and
     * corrupt the element, crashing its GUI panel the next time it is opened.
     * <p>
     * If {@code property} isn't owned directly by the node's element but is
     * owned by one of its nested {@code TestElementProperty} children (e.g. a
     * {@code ThreadGroup}'s {@code LoopController.loops}, which lives on the
     * nested {@code main_controller}), the write is delegated to that nested
     * element instead of silently creating an unrelated top-level property of
     * the same name that JMeter never reads.
     */
    public boolean updateProperty(JMeterTreeModel model, JMeterTreeNode node, String property, String value) {
        try {
            return updatePropertyOrThrow(model, node, property, value);
        } catch (InvalidScalarValueException | JavaSamplerClients.InvalidClientException e) {
            return false;
        }
    }

    /** Updates a scalar, distinguishing invalid literals from other mutation failures. */
    public boolean updatePropertyOrThrow(JMeterTreeModel model, JMeterTreeNode node, String property, String value) {
        if (!isValid(model, node) || property == null || property.trim().isEmpty()) {
            return false;
        }
        AtomicReference<IllegalArgumentException> invalidValue = new AtomicReference<>();
        boolean updated = mutate(() -> {
            try {
                String safeValue = value == null ? "" : value;
                if (node.getTestElement() instanceof JavaSampler javaSampler && JavaSampler.CLASSNAME.equals(property)) {
                    if (safeValue.trim().equals(javaSampler.getClassname())) {
                        JavaSamplerClients.validate(node, safeValue);
                        return true;
                    }
                    configureJava.configure(node, javaSampler, safeValue);
                } else if (!applyScalar(node.getTestElement(), property, safeValue)) {
                    return false;
                }
            } catch (InvalidScalarValueException | JavaSamplerClients.InvalidClientException e) {
                invalidValue.set(e);
                return false;
            }
            nodeChanged(model, node);
            return true;
        });
        if (invalidValue.get() != null) {
            throw invalidValue.get();
        }
        return updated;
    }

    public static boolean applyScalar(TestElement element, String property, String value) {
        TestElement target = resolvePropertyOwner(element, property);
        JMeterProperty existing = target.getProperty(property);
        if (isNonScalar(existing)) {
            return false;
        }
        HTTPSamplerBase sampler = target instanceof HTTPSamplerBase http ? http : null;
        boolean wasRaw = sampler != null && HTTPSamplerBase.POST_BODY_RAW.equals(property) && sampler.getPostBodyRaw();
        ScalarPropertyType.resolve(target, property, existing).write(target, property, value);
        if (sampler != null && (sampler.getPostBodyRaw() || wasRaw)) {
            normalizeHttpArgumentEncoding(sampler.getArguments(), sampler.getPostBodyRaw());
        }
        return true;
    }

    public static final class InvalidScalarValueException extends IllegalArgumentException {
        InvalidScalarValueException(String message) {
            super(message);
        }
    }

    /**
     * Resolves a property by its stored value or native schema, including keys
     * absent from a nested element because it is using its default.
     */
    public static TestElement resolvePropertyOwner(TestElement element, String property) {
        if (!(element.getProperty(property) instanceof NullProperty) || declaresProperty(element, property)) {
            return element;
        }
        TestElement declaredOwner = element;
        PropertyIterator it = element.propertyIterator();
        while (it.hasNext()) {
            JMeterProperty candidate = it.next();
            if (candidate instanceof TestElementProperty) {
                TestElement nested = ((TestElementProperty) candidate).getElement();
                if (nested != null) {
                    if (!(nested.getProperty(property) instanceof NullProperty)) {
                        return nested;
                    }
                    if (declaredOwner == element && declaresProperty(nested, property)) {
                        declaredOwner = nested;
                    }
                }
            }
        }
        return declaredOwner;
    }

    private static boolean declaresProperty(TestElement element, String property) {
        TestElementSchema schema = element.getSchema();
        return schema != null && schema.getProperties().containsKey(property);
    }

    /**
     * True when {@code property} is a collection, map or nested test-element
     * property - these are not settable as a plain string via
     * {@code update_element_property} without corrupting the element.
     */
    private static boolean isNonScalar(JMeterProperty property) {
        return property instanceof CollectionProperty
                || property instanceof MapProperty
                || property instanceof TestElementProperty;
    }

    /**
     * Replaces a flat string-list property (e.g. a Response Assertion's
     * patterns) with {@code values} in full. Refuses when the existing property
     * is present but isn't a flat {@code CollectionProperty} of plain strings
     * (e.g. a header/argument list, whose entries are nested test elements) -
     * callers must only invoke this for property keys known to be flat string
     * lists (see {@code ElementPropertyCatalog.isFlatStringListProperty}).
     */
    public boolean replacePropertyList(JMeterTreeModel model, JMeterTreeNode node, String property,
                                        List<String> values) {
        if (!isValid(model, node) || property == null || property.trim().isEmpty() || values == null) {
            return false;
        }
        return mutate(() -> {
            if (!applyPropertyList(node.getTestElement(), property, values)) {
                return false;
            }
            nodeChanged(model, node);
            return true;
        });
    }

    public static boolean applyPropertyList(TestElement element, String property, List<String> values) {
        if (!isFlatStringListOrAbsent(element.getProperty(property))) {
            return false;
        }
        if (element instanceof UserParameters parameters && UserParameters.NAMES.equals(property)) {
            return replaceUserParameterNames(parameters, values);
        }
        clearModuleSelectionForProperty(element, property);
        element.setProperty(new CollectionProperty(property, new ArrayList<>(values)));
        return true;
    }

    static void clearModuleSelectionForProperty(TestElement element, String property) {
        if (element instanceof ModuleController module && "ModuleController.node_path".equals(property)) {
            module.setSelectedNode(null);
        }
    }

    private static boolean replaceUserParameterNames(UserParameters parameters, List<String> names) {
        if (parameters.getProperty(UserParameters.NAMES) instanceof CollectionProperty previous
                && parameters.getProperty(UserParameters.THREAD_VALUES) instanceof CollectionProperty threadValues) {
            List<String> oldNames = new ArrayList<>();
            previous.forEach(name -> oldNames.add(name.getStringValue()));
            if (!oldNames.equals(names) && !oldNames.isEmpty()) {
                Map<String, ArrayDeque<Integer>> oldColumns = new HashMap<>();
                for (int i = 0; i < oldNames.size(); i++) {
                    oldColumns.computeIfAbsent(oldNames.get(i), ignored -> new ArrayDeque<>()).addLast(i);
                }
                var columns = names.stream().map(name -> {
                    var matches = oldColumns.get(name);
                    return matches == null ? null : matches.pollFirst();
                }).toList();
                List<List<String>> rows = new ArrayList<>();
                for (JMeterProperty item : threadValues) {
                    if (!(item instanceof CollectionProperty row)) {
                        return false;
                    }
                    rows.add(columns.stream().map(index -> index != null && index < row.size()
                            ? row.get(index).getStringValue() : "").toList());
                }
                parameters.setThreadLists(rows);
            }
        }
        parameters.setNames(names);
        return true;
    }

    /** True when {@code property} is absent, or is a CollectionProperty made only of plain strings. */
    private static boolean isFlatStringListOrAbsent(JMeterProperty property) {
        if (property == null || property instanceof NullProperty) {
            return true;
        }
        if (!(property instanceof CollectionProperty)) {
            return false;
        }
        PropertyIterator it = ((CollectionProperty) property).iterator();
        while (it.hasNext()) {
            if (!(it.next() instanceof StringProperty)) {
                return false;
            }
        }
        return true;
    }

    /** {@code AuthManager}'s container property key; the JMeter constant for it is package-private. */
    private static final String AUTH_LIST = "AuthManager.auth_list";

    /**
     * Replaces a structured-list property (HTTP headers, User Defined
     * Variables/HTTP parameters, an HTTP Request's own parameters, or HTTP
     * Authorization entries) with {@code entries} in full. Each map's expected
     * keys depend on {@code property}: {@code HeaderManager.headers},
     * {@code Arguments.arguments} and {@code HTTPsampler.Arguments} expect
     * {@code name}/{@code value}; {@code AuthManager.auth_list} expects
     * {@code url}/{@code username}/{@code password}/{@code domain}/
     * {@code realm}/{@code mechanism}. Refuses
     * when the existing property is present but isn't a collection of nested
     * test elements, or when {@code property} isn't one of the three above, or
     * an entry's {@code mechanism} isn't a valid {@code AuthManager.Mechanism} -
     * callers must only invoke this for property keys known to be structured
     * lists (see {@code ElementPropertyCatalog.isStructuredListProperty}).
     */
    public boolean replaceStructuredPropertyList(JMeterTreeModel model, JMeterTreeNode node, String property,
                                                  List<Map<String, String>> entries) {
        if (!isValid(model, node) || property == null || property.trim().isEmpty() || entries == null) {
            return false;
        }
        return mutate(() -> {
            boolean success = applyStructuredPropertyList(node.getTestElement(), property, entries);
            if (success) {
                nodeChanged(model, node);
            }
            return success;
        });
    }

    public static boolean applyStructuredPropertyList(TestElement element, String property,
                                                       List<Map<String, String>> entries) {
        if ("arguments".equals(property) && (element instanceof BackendListener || element instanceof JavaSampler)) {
            Arguments arguments = new Arguments();
            for (var entry : entries) {
                arguments.addArgument(field(entry, "name"), field(entry, "value"));
            }
            if (element instanceof BackendListener listener) {
                listener.setArguments(arguments);
            } else {
                ((JavaSampler) element).setArguments(arguments);
            }
            return true;
        }
        if (element instanceof UserParameters parameters && UserParameters.THREAD_VALUES.equals(property)) {
            List<String> names = new ArrayList<>();
            parameters.getNames().forEach(name -> names.add(name.getStringValue()));
            if (names.isEmpty() || entries.stream().anyMatch(entry -> !entry.keySet().equals(Set.copyOf(names)))) {
                return false;
            }
            List<List<String>> users = new ArrayList<>();
            for (var entry : entries) {
                users.add(names.stream().map(entry::get).toList());
            }
            parameters.setThreadLists(users);
            return true;
        }
        return HTTPSamplerBase.ARGUMENTS.equals(property)
                ? replaceHttpSamplerArguments(element, entries)
                : replaceDirectCollectionProperty(element, property, entries);
    }

    /**
     * Replaces {@code property} where it is stored directly as a {@link CollectionProperty}
     * on the element itself - {@code HeaderManager.headers}, the standalone
     * {@code Arguments.arguments} (User Defined Variables), and {@code AuthManager.auth_list}.
     */
    private static boolean replaceDirectCollectionProperty(TestElement element, String property,
                                                      List<Map<String, String>> entries) {
        if (!isStructuredListOrAbsent(element.getProperty(property))) {
            log.warn("Refusing to replace '{}' on {} - existing property is not a structured list",
                    property, element.getClass().getSimpleName());
            return false;
        }
        List<TestElement> built = buildEntries(property, entries);
        if (built == null) {
            return false;
        }
        element.setProperty(new CollectionProperty(property, built));
        return true;
    }

    /**
     * Replaces {@code HTTPSamplerBase.ARGUMENTS} - unlike the other structured-list
     * properties, an HTTP sampler's own Parameters table is a <em>nested</em>
     * {@link Arguments} test element ({@code TestElementProperty}), not a
     * {@link CollectionProperty} directly on the sampler; the collection to replace is
     * that nested element's own {@code Arguments.arguments}.
     */
    private static boolean replaceHttpSamplerArguments(TestElement element, List<Map<String, String>> entries) {
        if (!(element instanceof HTTPSamplerBase sampler)) {
            log.warn("Refusing to replace '{}' - element is not an HTTPSamplerBase", HTTPSamplerBase.ARGUMENTS);
            return false;
        }
        List<TestElement> built = buildEntries(HTTPSamplerBase.ARGUMENTS, entries);
        if (built == null) {
            return false;
        }
        Arguments arguments = sampler.getArguments();
        if (arguments == null) {
            arguments = new Arguments();
            sampler.setArguments(arguments);
        }
        arguments.setProperty(new CollectionProperty(Arguments.ARGUMENTS, built));
        normalizeHttpArgumentEncoding(arguments, sampler.getPostBodyRaw());
        return true;
    }

    private static void normalizeHttpArgumentEncoding(Arguments arguments, boolean raw) {
        if (arguments == null) {
            return;
        }
        for (JMeterProperty property : arguments.getArguments()) {
            if (property.getObjectValue() instanceof HTTPArgument argument) {
                String name = argument.getName();
                boolean encode = !raw && name != null && !name.isEmpty();
                if (argument.isAlwaysEncoded() != encode) {
                    argument.setAlwaysEncoded(encode);
                }
            }
        }
    }

    /** Builds every entry via {@link #buildStructuredEntry}, or {@code null} if any is invalid. */
    private static List<TestElement> buildEntries(String property, List<Map<String, String>> entries) {
        List<TestElement> built = new ArrayList<>();
        for (Map<String, String> entry : entries) {
            TestElement element = buildStructuredEntry(property, entry);
            if (element == null) {
                log.warn("Refusing to replace '{}' - unsupported property or invalid entry {}", property, entry);
                return null;
            }
            built.add(element);
        }
        return built;
    }

    /** True when {@code property} is absent, or is a CollectionProperty of nested test elements. */
    private static boolean isStructuredListOrAbsent(JMeterProperty property) {
        if (property == null || property instanceof NullProperty) {
            return true;
        }
        if (!(property instanceof CollectionProperty)) {
            return false;
        }
        PropertyIterator it = ((CollectionProperty) property).iterator();
        while (it.hasNext()) {
            if (!(it.next() instanceof TestElementProperty)) {
                return false;
            }
        }
        return true;
    }

    /** Builds the concrete test element an entry represents, or {@code null} if unsupported/invalid. */
    private static TestElement buildStructuredEntry(String property, Map<String, String> entry) {
        if (HeaderManager.HEADERS.equals(property)) {
            return new Header(field(entry, "name"), field(entry, "value"));
        }
        if (Arguments.ARGUMENTS.equals(property)) {
            return new Argument(field(entry, "name"), field(entry, "value"));
        }
        if (HTTPSamplerBase.ARGUMENTS.equals(property)) {
            // HTTPSamplerBase.getQueryString() expects HTTPArgument and logs a warning for plain Argument.
            return new HTTPArgument(field(entry, "name"), field(entry, "value"));
        }
        if (AUTH_LIST.equals(property)) {
            return buildAuthorization(entry);
        }
        return null;
    }

    private static Authorization buildAuthorization(Map<String, String> entry) {
        Authorization auth = new Authorization();
        auth.setURL(field(entry, "url"));
        auth.setUser(field(entry, "username"));
        auth.setPass(field(entry, "password"));
        auth.setDomain(field(entry, "domain"));
        auth.setRealm(field(entry, "realm"));
        String mechanism = field(entry, "mechanism");
        if (!mechanism.isEmpty()) {
            try {
                auth.setMechanism(AuthManager.Mechanism.valueOf(mechanism.toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException e) {
                return null;
            }
        }
        return auth;
    }

    private static String field(Map<String, String> entry, String key) {
        String value = entry.get(key);
        return value == null ? "" : value;
    }

    /** Enables or disables the node and refreshes its display. */
    public boolean setEnabled(JMeterTreeModel model, JMeterTreeNode node, boolean enabled) {
        if (!isValid(model, node)) {
            return false;
        }
        return mutate(() -> {
            node.setEnabled(enabled);
            nodeChanged(model, node);
            return true;
        });
    }

    /** Renames the node's element and refreshes its display. */
    public boolean renameElement(JMeterTreeModel model, JMeterTreeNode node, String newName) {
        if (!isValid(model, node) || newName == null || newName.trim().isEmpty()) {
            return false;
        }
        return mutate(() -> {
            node.setName(newName);
            nodeChanged(model, node);
            return true;
        });
    }

    /**
     * Deletes the node. A node with children is only removed when
     * {@code force} is {@code true}, preventing accidental subtree deletion.
     * The tree root cannot be deleted.
     */
    public boolean deleteElement(JMeterTreeModel model, JMeterTreeNode node, boolean force) {
        if (!isValid(model, node) || node.getParent() == null) {
            return false;
        }
        if (node.getChildCount() > 0 && !force) {
            return false;
        }
        return mutate(() -> {
            model.removeNodeFromParent(node);
            return true;
        });
    }

    /**
     * Moves the node to become the last child of {@code newParent}. The root
     * cannot be moved, and a node cannot be moved under itself or a descendant.
     */
    public boolean moveElement(JMeterTreeModel model, JMeterTreeNode node, JMeterTreeNode newParent) {
        if (!isValid(model, node) || newParent == null || node.getParent() == null) {
            return false;
        }
        if (node == newParent || isAncestor(node, newParent)) {
            return false;
        }
        return mutate(() -> {
            model.removeNodeFromParent(node);
            model.insertNodeInto(node, newParent, newParent.getChildCount());
            return true;
        });
    }

    /**
     * Moves the node to a new position ({@code newIndex}, 0-based) among its
     * current siblings, without changing its parent - a complement to
     * {@link #moveElement}, which always appends as the last child of a
     * (possibly different) parent. The root (a node with no parent) cannot be
     * reordered, and {@code newIndex} must be a valid position among the
     * node's current siblings (i.e. {@code 0 <= newIndex < parent.getChildCount()},
     * counted before the node is removed for the move).
     */
    public boolean reorderElement(JMeterTreeModel model, JMeterTreeNode node, int newIndex) {
        if (!isValid(model, node) || !(node.getParent() instanceof JMeterTreeNode)) {
            return false;
        }
        JMeterTreeNode parent = (JMeterTreeNode) node.getParent();
        if (newIndex < 0 || newIndex >= parent.getChildCount()) {
            return false;
        }
        return mutate(() -> {
            model.removeNodeFromParent(node);
            model.insertNodeInto(node, parent, newIndex);
            return true;
        });
    }

    /**
     * Duplicates the node's subtree - deep-cloning its {@code TestElement} and
     * every descendant's, via {@link TreeNodeCloner} - and inserts the clone as
     * the next sibling immediately after {@code node}, under the same parent.
     * This is the same result as JMeter's own Copy+Paste/Duplicate menu
     * command, without depending on the live tree selection. The root (a node
     * with no parent) cannot be duplicated.
     */
    public JMeterTreeNode duplicateElement(JMeterTreeModel model, JMeterTreeNode node) {
        if (!isValid(model, node) || !(node.getParent() instanceof JMeterTreeNode)) {
            return null;
        }
        JMeterTreeNode parent = (JMeterTreeNode) node.getParent();
        AtomicReference<JMeterTreeNode> result = new AtomicReference<>();
        edt.run(() -> {
            try {
                JMeterTreeNode clone = TreeNodeCloner.cloneSubtree(node);
                model.insertNodeInto(clone, parent, parent.getIndex(node) + 1);
                result.set(clone);
            } catch (RuntimeException e) {
                log.error("Tree mutation failed", e);
                result.set(null);
            }
        });
        return result.get();
    }

    private boolean isValid(JMeterTreeModel model, JMeterTreeNode node) {
        return model != null && node != null && node.getTestElement() != null;
    }

    /** True if {@code maybeDescendant} is {@code node} itself or below it. */
    private boolean isAncestor(JMeterTreeNode node, JMeterTreeNode maybeDescendant) {
        TreeNode current = maybeDescendant;
        while (current != null) {
            if (current == node) {
                return true;
            }
            current = current.getParent();
        }
        return false;
    }

    /** Runs the mutation on the EDT, capturing its result and swallowing failures. */
    private boolean mutate(Mutation mutation) {
        AtomicBoolean result = new AtomicBoolean(false);
        edt.run(() -> {
            try {
                result.set(mutation.apply());
            } catch (RuntimeException e) {
                log.error("Tree mutation failed", e);
                result.set(false);
            }
        });
        return result.get();
    }

    /** A tree mutation that returns whether it succeeded. */
    @FunctionalInterface
    private interface Mutation {
        boolean apply();
    }
}
