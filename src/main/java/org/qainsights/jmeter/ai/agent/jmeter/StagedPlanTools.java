package org.qainsights.jmeter.ai.agent.jmeter;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.protocol.java.sampler.JavaSampler;
import org.apache.jmeter.testelement.TestElement;
import org.qainsights.jmeter.ai.agent.schema.SchemaGrounding;
import org.qainsights.jmeter.ai.agent.tool.Tool;
import org.qainsights.jmeter.ai.agent.tool.ToolExecutor;
import org.qainsights.jmeter.ai.agent.tool.ToolResult;
import org.qainsights.jmeter.ai.agent.tool.handlers.AddElementHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.ImportRequestsHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.DeleteElementHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.DuplicateElementHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.MoveElementHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.ReadToolHandlers;
import org.qainsights.jmeter.ai.agent.tool.handlers.RenameElementHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.ReorderElementHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.SetPropertyListHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.SetStructuredPropertyListHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.ToggleElementHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.UpdateElementPropertyHandler;
import org.qainsights.jmeter.ai.utils.JMeterElementManager;

/** Binds existing tool validation and mutations to an isolated tree. */
final class StagedPlanTools {
    enum Support { NONE, ROUTINE, STRUCTURAL }

    static boolean reads(String name) {
        return ReadToolHandlers.GET_TREE_STATE.equals(name)
                || ReadToolHandlers.GET_ELEMENT_CONFIG.equals(name)
                || ReadToolHandlers.GET_ELEMENT_CHILDREN.equals(name)
                || ReadToolHandlers.LIST_JAVA_SAMPLER_CLIENTS.equals(name)
                || ReadToolHandlers.GET_VARIABLE_DEPENDENCIES.equals(name);
    }

    static Support support(String name) {
        return switch (name == null ? "" : name) {
            case AddElementHandler.ADD_ELEMENT, DuplicateElementHandler.DUPLICATE_ELEMENT,
                    UpdateElementPropertyHandler.UPDATE_ELEMENT_PROPERTY, SetPropertyListHandler.SET_PROPERTY_LIST,
                    SetStructuredPropertyListHandler.SET_STRUCTURED_PROPERTY_LIST, RenameElementHandler.RENAME_ELEMENT,
                    ToggleElementHandler.TOGGLE_ELEMENT, ImportRequestsHandler.IMPORT_REQUESTS -> Support.ROUTINE;
            case DeleteElementHandler.DELETE_ELEMENT, MoveElementHandler.MOVE_ELEMENT,
                    ReorderElementHandler.REORDER_ELEMENT -> Support.STRUCTURAL;
            default -> Support.NONE;
        };
    }

    private final JMeterTreeModel model;
    private final Map<JavaSampler, List<String>> pendingClients;
    private JMeterTreeNode moved;

    StagedPlanTools(JMeterTreeModel model, Map<JavaSampler, List<String>> pendingClients) {
        this.model = model;
        this.pendingClients = pendingClients;
    }

    ToolResult execute(String name, Map<String, Object> arguments) {
        JMeterTreeMutator mutator = new JMeterTreeMutator(EdtExecutor.direct(), node -> { }, this::stageJava);
        ElementIdResolver ids = new ElementIdResolver();
        Supplier<JMeterTreeNode> root = () -> (JMeterTreeNode) model.getRoot();
        Tool tool = switch (name == null ? "" : name) {
            case AddElementHandler.ADD_ELEMENT -> new AddElementHandler(root, ids, new SchemaGrounding(),
                    JMeterElementManager::createDetachedElement, this::insert, this::stageJava,
                    EdtExecutor.direct()).tool();
            case ImportRequestsHandler.IMPORT_REQUESTS -> new ImportRequestsHandler(null,
                    new AddElementHandler(root, ids, new SchemaGrounding(),
                            JMeterElementManager::createDetachedElement, this::insert, this::stageJava,
                            EdtExecutor.direct()).tool()::execute, root, ids).tool();
            case UpdateElementPropertyHandler.UPDATE_ELEMENT_PROPERTY -> new UpdateElementPropertyHandler(root, ids,
                    (node, property, value) -> mutator.updatePropertyOrThrow(model, node, property, value)).tool();
            case SetPropertyListHandler.SET_PROPERTY_LIST -> new SetPropertyListHandler(root, ids,
                    (node, property, values) -> mutator.replacePropertyList(model, node, property, values)).tool();
            case SetStructuredPropertyListHandler.SET_STRUCTURED_PROPERTY_LIST -> new SetStructuredPropertyListHandler(
                    root, ids, (node, property, entries) ->
                    mutator.replaceStructuredPropertyList(model, node, property, entries)).tool();
            case DeleteElementHandler.DELETE_ELEMENT -> new DeleteElementHandler(root, ids,
                    (node, force) -> mutator.deleteElement(model, node, force)).tool();
            case ToggleElementHandler.TOGGLE_ELEMENT -> new ToggleElementHandler(root, ids,
                    (node, enabled) -> mutator.setEnabled(model, node, enabled)).tool();
            case MoveElementHandler.MOVE_ELEMENT -> new MoveElementHandler(root, ids,
                    (node, parent) -> recordMove(node, mutator.moveElement(model, node, parent))).tool();
            case DuplicateElementHandler.DUPLICATE_ELEMENT -> new DuplicateElementHandler(root, ids,
                    node -> {
                        JMeterTreeNode copy = mutator.duplicateElement(model, node);
                        if (copy != null) {
                            copyPendingClients(node, copy);
                        }
                        return copy;
                    }).tool();
            case RenameElementHandler.RENAME_ELEMENT -> new RenameElementHandler(root, ids,
                    (node, label) -> mutator.renameElement(model, node, label)).tool();
            case ReorderElementHandler.REORDER_ELEMENT -> new ReorderElementHandler(root, ids,
                    (node, index) -> recordMove(node, mutator.reorderElement(model, node, index))).tool();
            default -> reads(name) ? new ReadToolHandlers(root::get, ids, new SchemaGrounding()).tools().stream()
                    .filter(read -> read.getSpec().getName().equals(name)).findFirst().orElseThrow() : null;
        };
        if (tool == null) {
            return ToolResult.error("not_stageable", "This tool cannot be staged for plan review.");
        }
        Map<String, Object> args = arguments == null ? Map.of() : arguments;
        ToolResult invalid = ToolExecutor.validateRequiredArguments(tool, args);
        return invalid == null ? tool.execute(args) : invalid;
    }

    ToolResult deleteNode(JMeterTreeNode target, Map<String, Object> arguments) {
        JMeterTreeMutator mutator = new JMeterTreeMutator(EdtExecutor.direct(), node -> { }, this::stageJava);
        ElementIdResolver ids = new ElementIdResolver();
        Supplier<JMeterTreeNode> root = () -> (JMeterTreeNode) model.getRoot();
        DeleteElementHandler handler = new DeleteElementHandler(root, ids,
                (node, force) -> mutator.deleteElement(model, node, force));
        Map<String, Object> args = arguments == null ? Map.of() : arguments;
        ToolResult invalid = ToolExecutor.validateRequiredArguments(handler.tool(), args);
        return invalid == null ? handler.deleteResolved(target, args) : invalid;
    }

    JMeterTreeNode movedNode() {
        return moved;
    }

    private void stageJava(JMeterTreeNode node, JavaSampler sampler, String classname) {
        JavaSamplerClients.validate(node, classname);
        String name = classname.trim();
        sampler.setClassname(name);
        pendingClients.computeIfAbsent(sampler, ignored -> new ArrayList<>()).add(name);
    }

    private void copyPendingClients(JMeterTreeNode source, JMeterTreeNode copy) {
        if (source.getTestElement() instanceof JavaSampler sampler && pendingClients.containsKey(sampler)) {
            pendingClients.put((JavaSampler) copy.getTestElement(), new ArrayList<>(pendingClients.get(sampler)));
        }
        for (int i = 0; i < source.getChildCount(); i++) {
            copyPendingClients((JMeterTreeNode) source.getChildAt(i), (JMeterTreeNode) copy.getChildAt(i));
        }
    }

    private boolean recordMove(JMeterTreeNode node, boolean success) {
        if (success) {
            moved = node;
        }
        return success;
    }

    private JMeterTreeNode insert(JMeterTreeNode parent, TestElement element) {
        JMeterTreeNode created = new JMeterTreeNode(element, model);
        model.insertNodeInto(created, parent, parent.getChildCount());
        return created;
    }
}
