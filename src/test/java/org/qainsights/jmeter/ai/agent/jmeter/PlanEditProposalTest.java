package org.qainsights.jmeter.ai.agent.jmeter;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import javax.swing.SwingUtilities;

import org.apache.jmeter.assertions.ResponseAssertion;
import org.apache.jmeter.control.GenericController;
import org.apache.jmeter.control.LoopController;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.protocol.http.control.HeaderManager;
import org.apache.jmeter.protocol.http.sampler.HTTPSamplerBase;
import org.apache.jmeter.protocol.http.sampler.HTTPSamplerProxy;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.testelement.property.BooleanProperty;
import org.apache.jmeter.testelement.property.CollectionProperty;
import org.apache.jmeter.testelement.property.IntegerProperty;
import org.apache.jmeter.timers.gui.ConstantTimerGui;
import org.apache.jmeter.threads.ThreadGroup;
import org.apache.jmeter.util.JMeterUtils;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.qainsights.jmeter.ai.agent.AgentReviewMode;
import org.qainsights.jmeter.ai.agent.jmeter.InteractivePlanReview.Decision;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.Group;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.Kind;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.NodeId;
import org.qainsights.jmeter.ai.agent.jmeter.PlanEditProposal.LivePlan;
import org.qainsights.jmeter.ai.agent.jmeter.PlanEditProposal.Status;
import org.qainsights.jmeter.ai.agent.loop.AgentLoop;
import org.qainsights.jmeter.ai.agent.loop.AssistantTurn;
import org.qainsights.jmeter.ai.agent.loop.ChatModel;
import org.qainsights.jmeter.ai.agent.loop.ToolOutcome;
import org.qainsights.jmeter.ai.agent.tool.ToolExecutor;
import org.qainsights.jmeter.ai.agent.tool.ToolRegistry;
import org.qainsights.jmeter.ai.agent.tool.ToolResult;
import org.qainsights.jmeter.ai.agent.tool.handlers.DuplicateElementHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.RenameElementHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.ToggleElementHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.FindCorrelationCandidatesHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.GetTestResultsHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.RunTestHandler;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

class PlanEditProposalTest {
    private final JMeterTreeModel model = new JMeterTreeModel(new Object());
    private final JMeterTreeNode plan = namedPlan();
    private final JMeterTreeNode users = add(plan, new ThreadGroup(), "Users");
    private final JMeterTreeNode request = add(users, new HTTPSamplerProxy(), "Login");
    private final ElementIdResolver ids = new ElementIdResolver();
    private final AtomicInteger commits = new AtomicInteger();

    @BeforeAll
    static void initJMeter() {
        if (JMeterUtils.getJMeterProperties() == null) {
            JMeterUtils.loadJMeterProperties("nonexistent.properties");
        }
    }

    @Test
    void loopReportsRejectionWithoutDispatchingTheRegisteredLiveTool() {
        final String name = "rename_element";
        ToolRegistry registry = new ToolRegistry();
        registry.register(new RenameElementHandler(() -> (JMeterTreeNode) model.getRoot(), ids,
                (node, label) -> fail("Staged tool must not dispatch the live handler")).tool());
        var reviewer = mock(InteractivePlanReview.Reviewer.class);
        var review = new InteractivePlanReview(AgentReviewMode.REVIEW, reviewer, this::capture,
                ignored -> fail("Rejected proposals must not notify glow"));
        ChatModel chat = new ChatModel() {
            @Override
            public AssistantTurn start(String prompt) {
                return new AssistantTurn("", List.of(new AssistantTurn.ToolCall("rename", name,
                        Map.of("element_id", id(request), "new_name", "Declined"))));
            }

            @Override
            public AssistantTurn next(List<ToolOutcome> outcomes) {
                assertEquals(1, outcomes.size());
                assertTrue(outcomes.get(0).isError());
                assertTrue(outcomes.get(0).getContent().contains("Nothing applied"));
                assertEquals("Login", request.getName());
                return new AssistantTurn("No changes made.", List.of());
            }
        };
        var executor = new ToolExecutor(registry, Set.of(name),
                (tool, args) -> fail("Staged tool must not show the legacy gate"), review);
        assertTrue(new AgentLoop(chat, executor, 2).run("Rename sampler", null).isCompleted());
    }

    @Test
    void loopReviewsOneBatchWithDetachedReadsAndRunsTheBarrierAfterApproval() {
        var registry = new ToolRegistry();
        registry.register(new RenameElementHandler(() -> (JMeterTreeNode) model.getRoot(), ids,
                (node, label) -> fail("Live rename handler dispatched")).tool());
        new org.qainsights.jmeter.ai.agent.tool.handlers.ReadToolHandlers(
                () -> fail("Read did not use the proposal"), ids, null).tools().forEach(registry::register);
        registry.register(new org.qainsights.jmeter.ai.agent.tool.Tool() {
            @Override public org.qainsights.jmeter.ai.agent.tool.ToolSpec getSpec() {
                return org.qainsights.jmeter.ai.agent.tool.ToolSpec.builder("save_plan").description("Save").build();
            }

            @Override public ToolResult execute(Map<String, Object> arguments) {
                assertEquals("Approved", request.getName());
                assertEquals("Users", users.getName());
                return ToolResult.ok("Saved");
            }
        });
        var reviewer = mock(InteractivePlanReview.Reviewer.class);
        when(reviewer.decide(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any())).thenAnswer(invocation -> {
                    assertEquals("Login", request.getName());
                    assertEquals("Users", users.getName());
                    PlanChangeSet changes = invocation.getArgument(1);
                    assertEquals(2, changes.groups().size());
                    return new Decision(changes.groups().stream().filter(group ->
                            group.nodes().get(0).name().equals("Approved")).map(Group::id)
                            .collect(Collectors.toSet()), false);
                });
        var notified = new AtomicReference<PlanEditProposal.CommitResult>();
        var review = new InteractivePlanReview(AgentReviewMode.REVIEW, reviewer, this::capture, notified::set);
        ChatModel chat = new ChatModel() {
            @Override public AssistantTurn start(String prompt) {
                return new AssistantTurn("", List.of(
                        new AssistantTurn.ToolCall("first", "rename_element",
                                Map.of("element_id", id(request), "new_name", "Approved")),
                        new AssistantTurn.ToolCall("second", "rename_element",
                                Map.of("element_id", id(users), "new_name", "Skipped")),
                        new AssistantTurn.ToolCall("inspect", "get_tree_state", Map.of("depth", -1)),
                        new AssistantTurn.ToolCall("save", "save_plan", Map.of())));
            }

            @Override public AssistantTurn next(List<ToolOutcome> outcomes) {
                assertEquals(List.of("first", "second", "inspect", "save"),
                        outcomes.stream().map(ToolOutcome::getToolCallId).toList());
                assertTrue(outcomes.get(0).getContent().contains("Applied 1 of 2 changes"));
                assertTrue(outcomes.get(1).isError());
                assertTrue(outcomes.get(2).getContent().contains("Skipped/Approved"));
                assertEquals("Saved", outcomes.get(3).getContent());
                return new AssistantTurn("Done", List.of());
            }
        };
        assertTrue(new AgentLoop(chat, new ToolExecutor(registry, Set.of(), null, review), 2)
                .run("Batch", null).isCompleted());
        assertFalse(review.appliedWithoutReview());
        assertEquals(List.of(request), List.copyOf(notified.get().survivingNodes().values()));
    }

    @Test
    void rejectedEnableOfDuplicatedDisabledElementIsReportedAsDeclined() {
        request.setEnabled(false);
        JMeterTreeNode other = add(users, new HTTPSamplerProxy(), "Other");
        var registry = new ToolRegistry();
        Supplier<JMeterTreeNode> root = () -> (JMeterTreeNode) model.getRoot();
        registry.register(new DuplicateElementHandler(root, ids,
                node -> fail("Staged duplicate must not dispatch the live handler")).tool());
        registry.register(new ToggleElementHandler(root, ids,
                (node, enabled) -> fail("Staged toggle must not dispatch the live handler")).tool());
        registry.register(new RenameElementHandler(root, ids,
                (node, label) -> fail("Staged rename must not dispatch the live handler")).tool());

        var reviewer = mock(InteractivePlanReview.Reviewer.class);
        when(reviewer.decide(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any())).thenAnswer(invocation -> {
                    PlanChangeSet changes = invocation.getArgument(1);
                    Group approved = changes.groups().stream()
                            .filter(group -> group.nodes().stream()
                                    .anyMatch(node -> node.name().equals("Accepted")))
                            .findFirst().orElseThrow();
                    return new Decision(Set.of(approved.id()), false);
                });
        var review = new InteractivePlanReview(AgentReviewMode.REVIEW, reviewer, this::capture, ignored -> { });
        ChatModel chat = new ChatModel() {
            @Override public AssistantTurn start(String prompt) {
                return new AssistantTurn("", List.of(
                        new AssistantTurn.ToolCall("duplicate", "duplicate_element",
                                Map.of("element_id", id(request))),
                        new AssistantTurn.ToolCall("enable", "toggle_element",
                                Map.of("element_id", id(request) + "[2]", "enabled", true)),
                        new AssistantTurn.ToolCall("rename", "rename_element",
                                Map.of("element_id", id(other), "new_name", "Accepted"))));
            }

            @Override public AssistantTurn next(List<ToolOutcome> outcomes) {
                assertEquals(List.of("duplicate", "enable", "rename"),
                        outcomes.stream().map(ToolOutcome::getToolCallId).toList());
                assertTrue(outcomes.get(1).isError());
                assertTrue(outcomes.get(1).getContent().contains("declined_by_user"));
                assertFalse(outcomes.get(1).getContent().contains("left no test plan changes to apply"));
                assertFalse(outcomes.get(2).isError());
                assertTrue(outcomes.get(2).getContent().contains("This call applied:"));
                assertEquals("Login", request.getName());
                assertEquals("Accepted", other.getName());
                return new AssistantTurn("Done", List.of());
            }
        };

        assertTrue(new AgentLoop(chat, new ToolExecutor(registry, Set.of(), null, review), 2)
                .run("Duplicate, enable, and rename", null).isCompleted());
        assertEquals(2, users.getChildCount());
    }

    @ParameterizedTest
    @ValueSource(strings = { RunTestHandler.RUN_TEST, GetTestResultsHandler.GET_TEST_RESULTS,
            FindCorrelationCandidatesHandler.FIND_CORRELATION_CANDIDATES })
    void rejectedEditsPreventRunningTheTestBeforeTheModelSeesTheDecision(String toolName) {
        var registry = new ToolRegistry();
        registry.register(new RenameElementHandler(() -> (JMeterTreeNode) model.getRoot(), ids,
                (node, label) -> fail("Live rename handler dispatched")).tool());
        var testStarts = new AtomicInteger();
        registry.register(new org.qainsights.jmeter.ai.agent.tool.Tool() {
            @Override public org.qainsights.jmeter.ai.agent.tool.ToolSpec getSpec() {
                return org.qainsights.jmeter.ai.agent.tool.ToolSpec.builder(toolName)
                        .description("Run the test").build();
            }

            @Override public ToolResult execute(Map<String, Object> arguments) {
                testStarts.incrementAndGet();
                return ToolResult.ok("Started the test");
            }
        });
        var review = new InteractivePlanReview(AgentReviewMode.REVIEW,
                mock(InteractivePlanReview.Reviewer.class), this::capture,
                ignored -> fail("Rejected edits must not notify glow"));
        ChatModel chat = new ChatModel() {
            @Override public AssistantTurn start(String prompt) {
                return new AssistantTurn("", List.of(
                        new AssistantTurn.ToolCall("edit", "rename_element",
                                Map.of("element_id", id(request), "new_name", "Rejected")),
                        new AssistantTurn.ToolCall("run", toolName, Map.of())));
            }

            @Override public AssistantTurn next(List<ToolOutcome> outcomes) {
                assertEquals(0, testStarts.get());
                assertEquals("Login", request.getName());
                assertTrue(outcomes.get(0).isError());
                assertTrue(outcomes.get(1).isError());
                assertTrue(outcomes.get(1).getContent().contains("earlier plan edits"));
                return new AssistantTurn("Edits rejected; test not started.", List.of());
            }
        };
        assertTrue(new AgentLoop(chat, new ToolExecutor(registry, Set.of(), null, review), 2)
                .run("Rename and run", null,
                        call -> assertEquals("rename_element", call.getName())).isCompleted());
    }

    @Test
    void undoOnlyRestoresTheApprovedProposalAndRefusesAStalePlan() {
        PlanEditProposal first = capture();
        stage(first, "rename_element", request, "new_name", "Earlier");
        commitAll(first);
        PlanEditProposal second = capture();
        stage(second, "delete_element", request, "force", true);
        commitAll(second);
        assertFalse(first.undo());
        assertTrue(second.undo());
        assertEquals("Earlier", ((JMeterTreeNode) users.getChildAt(0)).getName());
        assertFalse(second.undo());
    }

    @Test
    void interactiveReviewOnlyReportsTheGroupsActuallyApplied() {
        JMeterTreeNode second = add(users, new HTTPSamplerProxy(), "Second");
        PlanEditProposal proposal = capture();
        stage(proposal, "rename_element", second, "new_name", "Skipped");
        var reviewer = mock(InteractivePlanReview.Reviewer.class);
        var stopped = (java.util.function.BooleanSupplier) () -> false;
        when(reviewer.decide(org.mockito.ArgumentMatchers.eq(proposal), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.eq(stopped))).thenAnswer(invocation -> {
                    assertEquals("Login", request.getName());
                    assertEquals("Second", second.getName());
                    PlanChangeSet review = invocation.getArgument(1);
                    return new Decision(Set.of(review.groups().get(0).id()), false);
                });
        var run = new InteractivePlanReview(AgentReviewMode.REVIEW, reviewer, () -> proposal);
        ToolResult result = run.execute("rename_element",
                Map.of("element_id", id(request), "new_name", "Approved"), stopped);
        assertTrue(result.isSuccess());
        assertTrue(result.getData().contains("Applied 1 of 2 changes."));
        assertTrue(result.getData().contains("Applied: [CHANGED] Approved"));
        assertTrue(result.getData().contains("Not applied: [CHANGED] Skipped"));
        assertEquals("Approved", request.getName());
        assertEquals("Second", second.getName());
    }

    @Test
    void interactiveAutoEditsStagesDeletesButAppliesRoutineEditsWithoutPrompt() {
        var reviewer = mock(InteractivePlanReview.Reviewer.class);
        var notified = new java.util.ArrayList<PlanEditProposal.CommitResult>();
        var run = new InteractivePlanReview(AgentReviewMode.AUTO_EDITS, reviewer, this::capture, notified::add);
        assertTrue(run.execute("rename_element", Map.of("element_id", id(request),
                "new_name", "Automatic"), () -> false).isSuccess());
        assertEquals("Automatic", request.getName());
        assertEquals("declined_by_user", run.execute("delete_element",
                Map.of("element_id", id(request), "force", true), () -> false).getErrorCode());
        assertSame(users, request.getParent());
        assertEquals(1, run.appliedGroups());
        assertTrue(run.appliedWithoutReview());
        assertEquals(1, notified.size());
        assertEquals(List.of(request), List.copyOf(notified.get(0).survivingNodes().values()));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void batchDeletesTheExactDuplicateSiblings(boolean hasThird) {
        var second = add(users, new HTTPSamplerProxy(), "Login");
        var third = hasThird ? add(users, new HTTPSamplerProxy(), "Login") : null;
        var run = new InteractivePlanReview(AgentReviewMode.FULL_AUTO, null, this::capture);

        var results = run.execute(List.of(deleteCall(id(request), false), deleteCall(id(second), false)), () -> false);

        assertTrue(results.get(0).isSuccess(), results.get(0)::getMessage);
        assertTrue(results.get(1).isSuccess(), results.get(1)::getMessage);
        assertNull(request.getParent());
        assertNull(second.getParent());
        assertEquals(hasThird ? 1 : 0, users.getChildCount());
        if (hasThird) {
            assertSame(third, users.getChildAt(0));
        }
    }

    @Test
    void batchConfirmRequiredUsesTheShiftedIdForAForcedRetry() {
        var second = add(users, new HTTPSamplerProxy(), "Login");
        add(second, new ResponseAssertion(), "Response");
        var third = add(users, new HTTPSamplerProxy(), "Login");
        var run = new InteractivePlanReview(AgentReviewMode.FULL_AUTO, null, this::capture);
        String originalId = id(second);

        var results = run.execute(List.of(deleteCall(id(request), false), deleteCall(originalId, false)), () -> false);

        assertTrue(results.get(0).isSuccess(), results.get(0)::getMessage);
        assertEquals("confirm_required", results.get(1).getErrorCode());
        assertNull(request.getParent());
        assertEquals(originalId, id(third));
        String shiftedId = id(second);
        assertNotEquals(originalId, shiftedId);
        assertTrue(results.get(1).getMessage().contains("element_id='" + shiftedId + "' and force=true"),
                results.get(1)::getMessage);

        assertTrue(run.execute("delete_element", Map.of("element_id", shiftedId, "force", true),
                () -> false).isSuccess());
        assertNull(second.getParent());
        assertSame(third, users.getChildAt(0));
    }

    @Test
    void batchReportsDescendantAlreadyRemovedWithItsAncestor() {
        var nested = add(request, new ResponseAssertion(), "Response");
        var run = new InteractivePlanReview(AgentReviewMode.FULL_AUTO, null, this::capture);

        var results = run.execute(List.of(deleteCall(id(request), true), deleteCall(id(nested), false)), () -> false);

        assertTrue(results.get(0).isSuccess(), results.get(0)::getMessage);
        assertTrue(results.get(1).isSuccess(), results.get(1)::getMessage);
        assertTrue(results.get(1).getData().contains("already removed from the proposal with its ancestor"));
        assertNull(request.getParent());
    }

    @Test
    void batchPreservesTheLookupErrorForAnUnknownId() {
        var run = new InteractivePlanReview(AgentReviewMode.FULL_AUTO, null, this::capture);

        var results = run.execute(List.of(deleteCall(id(request), false), deleteCall(id(users) + "/Missing", false)),
                () -> false);

        assertTrue(results.get(0).isSuccess(), results.get(0)::getMessage);
        assertEquals("element_not_found", results.get(1).getErrorCode());
    }

    @Test
    void batchDoesNotDeleteASiblingWhoseIdOnlyMatchesAfterAnEarlierDelete() {
        var second = add(users, new HTTPSamplerProxy(), "Login");
        var run = new InteractivePlanReview(AgentReviewMode.FULL_AUTO, null, this::capture);

        var results = run.execute(List.of(deleteCall(id(request), false), deleteCall(id(users) + "/Login", false)),
                () -> false);

        assertTrue(results.get(0).isSuccess(), results.get(0)::getMessage);
        assertEquals("element_not_found", results.get(1).getErrorCode());
        assertNull(request.getParent());
        assertEquals(1, users.getChildCount());
        assertSame(second, users.getChildAt(0));
    }

    @Test
    void batchDeclinesAlreadyRemovedDescendantWhenAncestorRemovalIsDeclined() {
        var nested = add(request, new ResponseAssertion(), "Response");
        var other = add(users, new HTTPSamplerProxy(), "Logout");
        var reviewer = mock(InteractivePlanReview.Reviewer.class);
        when(reviewer.decide(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any())).thenAnswer(invocation -> {
                    PlanChangeSet review = invocation.getArgument(1);
                    NodeId otherGroup = review.groups().stream()
                            .filter(g -> g.nodes().stream().anyMatch(n -> "Logout".equals(n.name())))
                            .map(Group::id)
                            .findFirst()
                            .orElseThrow();
                    return new Decision(Set.of(otherGroup), false);
                });
        var run = new InteractivePlanReview(AgentReviewMode.REVIEW, reviewer, this::capture);

        var results = run.execute(List.of(
                deleteCall(id(request), true),
                deleteCall(id(nested), false),
                deleteCall(id(other), false)), () -> false);

        assertEquals("declined_by_user", results.get(0).getErrorCode());
        assertEquals("declined_by_user", results.get(1).getErrorCode());
        assertTrue(results.get(2).isSuccess(), results.get(2)::getMessage);
        assertSame(users, request.getParent());
        assertSame(request, nested.getParent());
        assertNull(other.getParent());
    }

    @Test
    void batchDeletesResolvedNodesWithoutRetargetingSlashNamedSibling() {
        var container = add(users, new GenericController(), "Container");
        var firstLogin = add(container, new HTTPSamplerProxy(), "Login");
        var secondLogin = add(container, new HTTPSamplerProxy(), "Login");
        var slashSibling = add(users, new HTTPSamplerProxy(), "Container/Login");
        var run = new InteractivePlanReview(AgentReviewMode.FULL_AUTO, null, this::capture);

        var results = run.execute(List.of(
                deleteCall(id(firstLogin), false),
                deleteCall(id(secondLogin), false)), () -> false);

        assertTrue(results.get(0).isSuccess(), results.get(0)::getMessage);
        assertTrue(results.get(1).isSuccess(), results.get(1)::getMessage);
        assertNull(firstLogin.getParent());
        assertNull(secondLogin.getParent());
        assertEquals(0, container.getChildCount());
        assertSame(users, slashSibling.getParent());
    }

    private static AssistantTurn.ToolCall deleteCall(String targetId, boolean force) {
        return new AssistantTurn.ToolCall(targetId, "delete_element", Map.of("element_id", targetId, "force", force));
    }

    @Test
    void batchAttributesSeparateNestedLoopPropertiesToTheirOwnCalls() {
        var loop = new LoopController();
        loop.setLoops(1);
        loop.setContinueForever(false);
        ((ThreadGroup) users.getTestElement()).setSamplerController(loop);
        var run = new InteractivePlanReview(AgentReviewMode.FULL_AUTO, null, this::capture);
        var results = run.execute(List.of(
                new AssistantTurn.ToolCall("count", "update_element_property", Map.of("element_id", id(users),
                        "property", "LoopController.loops", "value", "3")),
                new AssistantTurn.ToolCall("forever", "update_element_property", Map.of("element_id", id(users),
                        "property", "LoopController.continue_forever", "value", "true"))), () -> false);
        assertTrue(results.get(0).getData().contains("This call applied: Test Plan / Users: "
                + "ThreadGroup.main_controller / LoopController.loops"), results.get(0)::getData);
        assertTrue(results.get(1).getData().contains("ThreadGroup.main_controller / LoopController.continue_forever"),
                results.get(1)::getData);
    }

    @Test
    void creditsAnAddedThreadGroupsLoopCountToTheUpdateCall() {
        var run = new InteractivePlanReview(AgentReviewMode.FULL_AUTO, null, this::capture);
        var results = run.execute(List.of(
                new AssistantTurn.ToolCall("add", "add_element", Map.of("element_type", "ThreadGroup",
                        "parent_id", id(plan), "name", "Extra")),
                new AssistantTurn.ToolCall("count", "update_element_property", Map.of(
                        "element_id", id(plan) + "/Extra", "property", "LoopController.loops", "value", "3"))),
                () -> false);
        assertTrue(results.get(0).getData().contains("This call applied: ADDED Test Plan / Extra"),
                results.get(0)::getData);
        assertTrue(results.get(1).getData().contains("This call applied: Test Plan / Extra: "
                + "ThreadGroup.main_controller / LoopController.loops"), results.get(1)::getData);
        assertEquals(3, ((LoopController) ((ThreadGroup) ((JMeterTreeNode) plan.getChildAt(1))
                .getTestElement()).getSamplerController()).getLoops());
    }

    @Test
    void fullAutoAppliesStructuralChangesWithoutAReviewer() {
        var nested = add(request, new ResponseAssertion(), "Response");
        var notified = new AtomicReference<PlanEditProposal.CommitResult>();
        var run = new InteractivePlanReview(AgentReviewMode.FULL_AUTO, null, this::capture, notified::set);
        assertTrue(run.execute("delete_element", Map.of("element_id", id(request), "force", true),
                () -> false).isSuccess());
        assertNull(request.getParent());
        assertEquals(1, run.appliedGroups());
        assertSame(request, nested.getParent());
        assertEquals(List.of(users), List.copyOf(notified.get().survivingNodes().values()));
    }

    @Test
    void interactiveReviewAppliesNothingAfterStopOrAStalePlan() {
        var action = new AtomicReference<Runnable>();
        var stop = new java.util.concurrent.atomic.AtomicBoolean();
        var reviewer = new InteractivePlanReview.Reviewer() {
            @Override
            public Decision decide(PlanEditProposal proposal, PlanChangeSet changes,
                                   java.util.function.BooleanSupplier stopped) {
                action.get().run();
                return new Decision(Set.of(changes.groups().get(0).id()), false);
            }

            @Override
            public void completed(PlanEditProposal.CommitResult result) {
            }
        };
        var run = new InteractivePlanReview(AgentReviewMode.REVIEW, reviewer, this::capture);
        var args = Map.<String, Object>of("element_id", id(request), "new_name", "Proposed");
        action.set(() -> stop.set(true));
        assertEquals("cancelled", run.execute("rename_element", args, stop::get).getErrorCode());
        stop.set(false);
        action.set(() -> request.getTestElement().setComment("External edit"));
        assertEquals("stale_plan", run.execute("rename_element", args, stop::get).getErrorCode());
        assertEquals("Login", request.getName());
        assertEquals("External edit", request.getTestElement().getComment());
        assertEquals(0, run.appliedGroups());
    }

    @Test
    void marksPlanDirtyBeforeUndoHistoryCapturesTheApprovedEdit() {
        GuiPackage gui = mock(GuiPackage.class);
        JMeterTreeModel observedModel = spy(model);
        PlanEditProposal proposal = PlanEditProposal.capture(EdtExecutor.direct(),
                () -> new LivePlan(observedModel, gui, "plan.jmx", () -> { }, gui::refreshCurrentGui));
        stage(proposal, "rename_element", request, "new_name", "Approved");
        assertEquals(1, commitAll(proposal).applied().size());

        var order = inOrder(gui, observedModel);
        order.verify(gui).beginUndoTransaction();
        order.verify(gui).setDirty(true);
        order.verify(observedModel).nodeChanged(request);
        order.verify(gui).endUndoTransaction();
        order.verify(gui).refreshCurrentGui();
    }

    @Test
    void selectedReorderDoesNotAnchorToARejectedReorder() {
        JMeterTreeNode selected = add(users, new HTTPSamplerProxy(), "Selected");
        JMeterTreeNode middle = add(users, new HTTPSamplerProxy(), "Middle");
        JMeterTreeNode last = add(users, new HTTPSamplerProxy(), "Last");
        PlanEditProposal proposal = capture();
        stage(proposal, "reorder_element", selected, "new_index", 3);
        NodeId selectedId = proposal.review().groups().get(0).id();
        stage(proposal, "reorder_element", request, "new_index", 3);
        assertEquals(1, proposal.commit(proposal.review(), Set.of(selectedId)).applied().size());
        assertEquals(List.of(request, middle, last, selected), java.util.Collections.list(users.children()));
    }

    @Test
    void placesApprovedReordersAcrossAllSiblingSelections() {
        List<List<String>> expected = List.of(
                List.of("A", "B", "C", "D"), List.of("A", "C", "D", "B"),
                List.of("D", "A", "B", "C"), List.of("D", "A", "C", "B"),
                List.of("C", "A", "B", "D"), List.of("C", "A", "D", "B"),
                List.of("D", "C", "A", "B"), List.of("D", "C", "A", "B"));
        for (int mask = 0; mask < expected.size(); mask++) {
            JMeterTreeNode siblings = add(users, new GenericController(), "Siblings " + mask);
            add(siblings, new HTTPSamplerProxy(), "A");
            JMeterTreeNode b = add(siblings, new HTTPSamplerProxy(), "B");
            JMeterTreeNode c = add(siblings, new HTTPSamplerProxy(), "C");
            JMeterTreeNode d = add(siblings, new HTTPSamplerProxy(), "D");
            PlanEditProposal proposal = capture();
            stage(proposal, "reorder_element", b, "new_index", 3);
            NodeId bId = proposal.review().groups().get(0).id();
            stage(proposal, "reorder_element", d, "new_index", 0);
            NodeId dId = proposal.review().groups().get(0).id();
            stage(proposal, "reorder_element", c, "new_index", 1);
            PlanChangeSet review = proposal.review();
            assertEquals(3, review.groups().size());
            NodeId cId = review.groups().stream().map(Group::id)
                    .filter(id -> !id.equals(bId) && !id.equals(dId)).findFirst().orElseThrow();
            List<NodeId> candidates = List.of(bId, dId, cId);
            Set<NodeId> selected = new HashSet<>();
            for (int bit = 0; bit < candidates.size(); bit++) {
                if ((mask & (1 << bit)) != 0) {
                    selected.add(candidates.get(bit));
                }
            }
            assertEquals(selected.size(), proposal.commit(review, selected).applied().size());
            List<String> names = Collections.list(siblings.children()).stream()
                    .map(node -> ((JMeterTreeNode) node).getName()).toList();
            assertEquals(expected.get(mask), names, "selection mask " + mask);
        }
    }

    @Test
    void selectsChildPropertyWithoutAcceptingControllersSiblingReorder() {
        JMeterTreeNode controller = add(users, new GenericController(), "Container");
        JMeterTreeNode child = add(controller, new HTTPSamplerProxy(), "Child");
        PlanEditProposal proposal = capture();
        stage(proposal, "reorder_element", controller, "new_index", 0);
        stage(proposal, "update_element_property", child, "property", HTTPSamplerBase.RESPONSE_TIMEOUT, "value", 300);
        PlanChangeSet review = proposal.review();
        Group edit = review.groups().get(1);
        assertEquals(List.of(edit), proposal.commit(review, Set.of(edit.id())).applied());
        assertEquals(300, child.getTestElement().getPropertyAsInt(HTTPSamplerBase.RESPONSE_TIMEOUT));
        assertSame(controller, users.getChildAt(1));
    }

    @Test
    void stagesRenameTypedUpdateAndToggleButAppliesOnlyTheChosenNode() {
        HTTPSamplerBase sampler = (HTTPSamplerBase) request.getTestElement();
        sampler.setProperty(new IntegerProperty(HTTPSamplerBase.RESPONSE_TIMEOUT, 5000));
        JMeterTreeNode other = add(users, new HTTPSamplerProxy(), "Other");
        other.getTestElement().setEnabled(true);
        PlanEditProposal proposal = capture();
        stage(proposal, "rename_element", request, "new_name", "Sign in");
        NodeId stableId = proposal.review().groups().get(0).id();
        stage(proposal, "update_element_property", id(users) + "/Sign in", "property",
                HTTPSamplerBase.RESPONSE_TIMEOUT, "value", 30000);
        stage(proposal, "toggle_element", other, "enabled", false);

        PlanChangeSet review = proposal.review();
        Group changed = review.groups().get(0);
        assertEquals(stableId, changed.id());
        var timeout = changed.nodes().get(0).properties().stream()
                .filter(p -> p.name().equals(HTTPSamplerBase.RESPONSE_TIMEOUT)).findFirst().orElseThrow();
        assertEquals(5000, assertInstanceOf(IntegerProperty.class, timeout.before()).getIntValue());
        assertEquals(30000, assertInstanceOf(IntegerProperty.class, timeout.after()).getIntValue());
        timeout.after().setObjectValue(10);
        assertEquals(30000, timeout.after().getIntValue());
        assertEquals("Login", request.getName());
        assertEquals(5000, sampler.getPropertyAsInt(HTTPSamplerBase.RESPONSE_TIMEOUT));
        assertTrue(other.isEnabled());

        var committed = proposal.commit(review, Set.of(stableId));
        assertEquals(Status.APPLIED, committed.status());
        assertEquals(List.of(changed), committed.applied());
        assertSame(request, committed.survivingNodes().get(stableId));
        assertSame(sampler, request.getTestElement());
        assertEquals("Sign in", request.getName());
        assertEquals(30000, sampler.getPropertyAsInt(HTTPSamplerBase.RESPONSE_TIMEOUT));
        assertTrue(other.isEnabled());
        assertEquals(1, commits.get());
        assertEquals(Status.CLOSED, proposal.commit(review, Set.of(stableId)).status());
    }

    @Test
    void commitsFlatAndStructuredListsAndTogglePreservingTypesAndRedactingDisplay() {
        JMeterTreeNode assertion = add(request, new ResponseAssertion(), "Response");
        ((ResponseAssertion) assertion.getTestElement()).addTestString("previous");
        JMeterTreeNode headers = add(request, new HeaderManager(), "Headers");
        request.getTestElement().setEnabled(true);
        PlanEditProposal proposal = capture();
        stage(proposal, "set_property_list", assertion, "property", "Asserion.test_strings",
                "values", List.of("ok", "next", "token=private", "https://example.test/?key=private"));
        stage(proposal, "set_structured_property_list", headers, "property", HeaderManager.HEADERS,
                "entries", List.of(Map.of("name", "X-Private-Token", "value", "very-sensitive")));
        stage(proposal, "toggle_element", request, "enabled", false);

        PlanChangeSet review = proposal.review();
        var properties = review.groups().stream().flatMap(g -> g.nodes().get(0).properties().stream()).toList();
        var patterns = properties.stream().filter(p -> p.name().equals("Asserion.test_strings"))
                .findFirst().orElseThrow();
        assertEquals("previous", patterns.displayBefore());
        assertEquals("ok\nnext\ntoken=***\nhttps://example.test/?***", patterns.displayAfter());
        var headerChange = properties.stream().filter(p -> p.name().equals(HeaderManager.HEADERS))
                .findFirst().orElseThrow();
        assertFalse(headerChange.displayAfter().contains("very-sensitive"));
        assertInstanceOf(CollectionProperty.class, headerChange.after());
        assertInstanceOf(BooleanProperty.class, properties.stream().filter(p -> p.name().equals(TestElement.ENABLED))
                .findFirst().orElseThrow().after());
        assertEquals(0, ((HeaderManager) headers.getTestElement()).size());
        assertEquals(3, commitAll(proposal).applied().size());
        assertEquals("next", ((ResponseAssertion) assertion.getTestElement()).getTestStrings().get(1).getStringValue());
        assertEquals("very-sensitive", ((HeaderManager) headers.getTestElement()).get(0).getValue());
        assertFalse(request.isEnabled());
    }

    @Test
    void acceptsAddedParentAndChildWithNativeDefaults() {
        try (var gui = mockStatic(GuiPackage.class)) {
            PlanEditProposal proposal = capture();
            stage(proposal, "add_element", Map.of("element_type", "ThreadGroup", "parent_id", id(plan),
                    "name", "Extra"));
            stage(proposal, "add_element", Map.of("element_type", "GenericController", "parent_id", id(plan) + "/Extra",
                    "name", "Container"));
            assertEquals(1, plan.getChildCount());
            var result = commitAll(proposal);
            assertEquals(1, result.applied().size());
            assertEquals(2, result.applied().get(0).nodes().size());
            JMeterTreeNode extra = (JMeterTreeNode) plan.getChildAt(1);
            ThreadGroup group = assertInstanceOf(ThreadGroup.class, extra.getTestElement());
            assertEquals(1, group.getNumThreads());
            assertNotNull(group.getSamplerController());
            assertEquals("Container", ((JMeterTreeNode) extra.getChildAt(0)).getName());
            gui.verifyNoInteractions();
        }
    }

    @Test
    void previewMapsEveryLiveNodeAndAddedChangesToTheirLiveParent() {
        PlanEditProposal proposal = capture();
        stage(proposal, "add_element", Map.of("element_type", "GenericController", "parent_id", id(users),
                "name", "Container"));

        PlanPreview preview = proposal.preview();
        assertNotNull(preview);
        assertEquals(countNodes((JMeterTreeNode) model.getRoot()), preview.liveNodes().size());
        assertTrue(preview.liveNodes().containsValue(plan));
        assertTrue(preview.liveNodes().containsValue(users));
        assertTrue(preview.liveNodes().containsValue(request));

        var added = preview.changes().groups().stream()
                .flatMap(group -> group.nodes().stream())
                .filter(change -> change.kinds().contains(Kind.ADDED))
                .findFirst().orElseThrow();
        assertTrue(preview.liveNodes().containsKey(added.after().parent()));

        proposal.commit(proposal.review(), Set.of());
        assertNull(proposal.preview());
    }

    private static int countNodes(JMeterTreeNode node) {
        int count = 1;
        for (int i = 0; i < node.getChildCount(); i++) {
            count += countNodes((JMeterTreeNode) node.getChildAt(i));
        }
        return count;
    }

    @Test
    void addingGroupingAndDependentMoveDoNotTouchGuiPackage() {
        try (var gui = mockStatic(GuiPackage.class)) {
            PlanEditProposal proposal = capture();
            String container = id(users) + "/Container";
            stage(proposal, "add_element", Map.of("element_type", "GenericController", "parent_id", id(users),
                    "name", "Container"));
            stage(proposal, "add_element", Map.of("element_type", "GenericController", "parent_id", container,
                    "name", "Nested"));
            stage(proposal, "move_element", request, "new_parent_id", container);
            stage(proposal, "add_element", Map.of("element_type", "JSONPostProcessor", "parent_id", container + "/Login",
                    "name", "Extract", "config", Map.of("JSONPostProcessor.referenceNames", "result",
                            "JSONPostProcessor.jsonPathExprs", "$.result")));
            PlanChangeSet review = proposal.review();
            Group parent = review.groups().get(0);
            Group move = review.groups().get(1);
            assertEquals(2, parent.nodes().size());
            assertTrue(move.requires().contains(parent.id()));
            assertEquals(1, users.getChildCount());
            assertTrue(proposal.commit(review, Set.of(parent.nodes().get(1).id(), move.id())).applied().isEmpty());
            assertSame(users, request.getParent());
            assertEquals(0, commits.get());
            gui.verifyNoInteractions();
        }
    }

    @Test
    void acceptsAddedSubtreeReorderedSiblingAndRemovedOriginalSubtree() {
        JMeterTreeNode child = add(request, new ResponseAssertion(), "Response");
        JMeterTreeNode kept = add(users, new HTTPSamplerProxy(), "Kept");
        JMeterTreeNode other = add(users, new HTTPSamplerProxy(), "Other");
        PlanEditProposal proposal = capture();
        stage(proposal, "duplicate_element", request);
        stage(proposal, "reorder_element", other, "new_index", 0);
        stage(proposal, "delete_element", id(users) + "/Login[1]", "force", true);

        PlanChangeSet review = proposal.review();
        assertEquals(3, review.groups().size());
        assertEquals(List.of(1, 2, 2), review.groups().stream().map(g -> g.nodes().size()).toList());
        assertEquals(Set.of(Kind.MOVED), review.groups().get(0).nodes().get(0).kinds());
        assertEquals(2, review.groups().get(0).nodes().get(0).before().index());
        assertEquals(0, review.groups().get(0).nodes().get(0).after().index());
        assertSame(request, users.getChildAt(0));
        assertSame(child, request.getChildAt(0));

        assertEquals(review.groups(), commitAll(proposal).applied());
        assertSame(other, users.getChildAt(0));
        JMeterTreeNode copy = (JMeterTreeNode) users.getChildAt(1);
        assertNotSame(request, copy);
        assertEquals("Login", copy.getName());
        assertNotSame(child, copy.getChildAt(0));
        assertSame(kept, users.getChildAt(2));
        assertNull(request.getParent());
    }

    @Test
    void acceptsMovePreservingIdentityAndAddsExtractorUnderTheMovedNode() {
        JMeterTreeNode container = add(users, new GenericController(), "Container");
        PlanEditProposal proposal = capture();
        stage(proposal, "move_element", request, "new_parent_id", id(container));
        stage(proposal, "add_element", Map.of("element_type", "JSONPostProcessor",
                "parent_id", id(container) + "/Login", "name", "Extract", "config",
                Map.of("JSONPostProcessor.referenceNames", "result", "JSONPostProcessor.jsonPathExprs", "$.result")));
        Group move = proposal.review().groups().get(0);
        assertNotEquals(move.nodes().get(0).before().parent(), move.nodes().get(0).after().parent());
        assertEquals(Set.of(move.id()), proposal.review().groups().get(1).requires());
        var result = commitAll(proposal);
        assertEquals(2, result.applied().size());
        assertSame(request, container.getChildAt(0));
        assertEquals("Extract", ((JMeterTreeNode) request.getChildAt(0)).getName());
        assertEquals(List.of(request, request.getChildAt(0)), List.copyOf(result.survivingNodes().values()));
    }

    @Test
    void refusesIfFlushChangesTheBaselineOrPlanIdentityChanges() {
        AtomicReference<Runnable> flush = new AtomicReference<>(() -> request.getTestElement().setComment("editor"));
        AtomicReference<String> file = new AtomicReference<>("original.jmx");
        PlanEditProposal proposal = PlanEditProposal.capture(EdtExecutor.swing(), () ->
                new LivePlan(model, this, file.get(), () -> {
                    assertTrue(SwingUtilities.isEventDispatchThread());
                    flush.get().run();
                }, () -> fail("stale proposal must not commit")));
        assertEquals("editor", request.getTestElement().getComment());
        stage(proposal, "rename_element", request, "new_name", "New");
        flush.set(() -> request.getTestElement().setComment("new editor value"));
        assertEquals(Status.STALE, commitAll(proposal).status());
        assertEquals("Login", request.getName());

        flush.set(() -> fail("must not flush a different plan"));
        file.set("different.jmx");
        assertEquals(Status.STALE, commitAll(proposal).status());
    }

    @Test
    void canUndoTheSameCommittedPlanAfterItsFirstSave() {
        var file = new AtomicReference<String>();
        PlanEditProposal proposal = PlanEditProposal.capture(EdtExecutor.direct(),
                () -> new LivePlan(model, this, file.get(), () -> { }, commits::incrementAndGet));
        stage(proposal, "rename_element", request, "new_name", "Changed");
        assertEquals(Status.APPLIED, commitAll(proposal).status());
        file.set("first-save.jmx");
        assertTrue(proposal.undo());
        assertEquals("Login", request.getName());
    }

    @Test
    void refusesEqualLookingReplacementAndReviewFromAnEarlierStage() {
        PlanEditProposal proposal = capture();
        stage(proposal, "rename_element", request, "new_name", "New");
        PlanChangeSet earlier = proposal.review();
        stage(proposal, "toggle_element", id(users) + "/New", "enabled", false);
        assertEquals(Status.REVIEW_CHANGED, proposal.commit(earlier, Set.of(earlier.groups().get(0).id())).status());
        JMeterTreeNode replacement = TreeNodeCloner.cloneSubtree(request);
        model.removeNodeFromParent(request);
        model.insertNodeInto(replacement, users, 0);
        assertEquals(Status.STALE, commitAll(proposal).status());
    }

    @Test
    void rejectsFileToolsAndKeepsExistingArgumentValidation() {
        PlanEditProposal proposal = capture();
        for (String tool : List.of("open_plan", "import_plan_content", "parameterize_values")) {
            assertEquals("not_stageable", proposal.stage(tool, Map.of()).getErrorCode());
        }
        assertEquals("missing_parameter", proposal.stage("rename_element", Map.of()).getErrorCode());
        assertTrue(proposal.review().groups().isEmpty());
    }

    @Test
    void acceptsEmptySelectionOnEmptyPlanWithoutChanges() {
        model.removeNodeFromParent(users);
        PlanEditProposal proposal = capture();
        assertTrue(proposal.review().groups().isEmpty());
        assertTrue(commitAll(proposal).applied().isEmpty());
        assertEquals(0, plan.getChildCount());
        assertEquals(0, commits.get());
    }

    @Test
    void deleteAndReaddSameNameProducesTwoIdentitiesAndDoesNotRetargetDuplicateSibling() {
        JMeterTreeNode same = add(users, new HTTPSamplerProxy(), "Login");
        PlanEditProposal proposal = capture();
        stage(proposal, "delete_element", id(request));
        stage(proposal, "add_element", Map.of("element_type", "HTTPSamplerProxy", "parent_id", id(users),
                "name", "Login"));
        PlanChangeSet review = proposal.review();
        Group added = review.groups().get(0);
        Group removed = review.groups().get(1);
        assertNotEquals(added.id(), removed.id());
        assertEquals(List.of(added), proposal.commit(review, Set.of(added.id())).applied());
        assertSame(request, users.getChildAt(0));
        assertSame(same, users.getChildAt(1));
        assertEquals("Login", ((JMeterTreeNode) users.getChildAt(2)).getName());
    }

    @Test
    void rejectsCyclesAndOutOfBoundsReordersButAllowsLastIndex() {
        JMeterTreeNode controller = add(users, new GenericController(), "Outer");
        JMeterTreeNode nested = add(controller, new GenericController(), "Inner");
        PlanEditProposal proposal = capture();
        assertFalse(proposal.stage("move_element", Map.of("element_id", id(controller),
                "new_parent_id", id(nested))).isSuccess());
        assertFalse(proposal.stage("reorder_element", Map.of("element_id", id(request), "new_index", 2)).isSuccess());
        assertTrue(proposal.review().groups().isEmpty());
        stage(proposal, "reorder_element", request, "new_index", 1);
        assertEquals(1, commitAll(proposal).applied().size());
        assertSame(request, users.getChildAt(1));
        assertSame(nested, controller.getChildAt(0));
    }

    @Test
    void preservesLongUnicodeValuesAndDoesNotExposePasswordInDisplay() {
        request.getTestElement().setProperty("example.password", "old-password");
        String comment = "測試 🔐 ".repeat(4000);
        PlanEditProposal proposal = capture();
        stage(proposal, "update_element_property", request, "property", TestElement.COMMENTS, "value", comment);
        stage(proposal, "update_element_property", request, "property", "example.password", "value", "new-password");
        var change = proposal.review().groups().get(0).nodes().get(0);
        var password = change.properties().stream().filter(p -> p.name().equals("example.password"))
                .findFirst().orElseThrow();
        assertEquals("[REDACTED]", password.displayBefore());
        assertEquals("[REDACTED]", password.displayAfter());
        assertEquals("new-password", password.after().getStringValue());
        assertEquals(1, commitAll(proposal).applied().size());
        assertEquals("new-password", request.getTestElement().getPropertyAsString("example.password"));
        assertEquals(comment, request.getTestElement().getComment());
    }

    @Test
    void stageAndCommitKeepDisabledNodeDisabled() {
        request.setEnabled(false);
        PlanEditProposal proposal = capture();
        stage(proposal, "rename_element", request, "new_name", "Disabled");
        assertEquals(1, commitAll(proposal).applied().size());
        assertEquals("Disabled", request.getName());
        assertFalse(request.isEnabled());
    }

    @Test
    void guiOpenLeaveNormalizationDoesNotStaleProposal() {
        JMeterTreeNode timer = addEnabledConstantTimer("Existing timer");
        PlanEditProposal proposal = stageConstantTimerAdd();

        EdtExecutor.swing().run(() -> {
            ConstantTimerGui gui = new ConstantTimerGui();
            gui.configure(timer.getTestElement());
            gui.modifyTestElement(timer.getTestElement());
        });

        assertFalse(PlanTreeSnapshot.properties(timer.getTestElement()).containsKey(TestElement.ENABLED));
        assertTrue(proposal.isCurrent());
        assertEquals(Status.APPLIED, commitAll(proposal).status());
    }

    @Test
    void renamingBaselineNodeMakesProposalNotCurrent() {
        JMeterTreeNode timer = addEnabledConstantTimer("Existing timer");
        PlanEditProposal proposal = stageConstantTimerAdd();

        timer.setName("Renamed timer");

        assertFalse(proposal.isCurrent());
    }

    @Test
    void disablingBaselineNodeMakesProposalNotCurrent() {
        JMeterTreeNode timer = addEnabledConstantTimer("Existing timer");
        PlanEditProposal proposal = stageConstantTimerAdd();

        timer.getTestElement().setEnabled(false);

        assertFalse(proposal.isCurrent());
    }

    @Test
    void importRequestsStagesAThreadGroupWithDefaultsAndSamplers() {
        var source = org.qainsights.jmeter.ai.service.apiimport.ApiSourceParser.parse("shop.har",
                org.qainsights.jmeter.ai.service.apiimport.ApiFixtures.HAR).orElseThrow();
        ToolRegistry registry = new ToolRegistry();
        registry.register(new org.qainsights.jmeter.ai.agent.tool.handlers.ImportRequestsHandler(
                name -> "shop.har".equals(name) ? source : null,
                args -> fail("Staged import must not touch the live plan"),
                () -> (JMeterTreeNode) model.getRoot(), ids).tool());
        var review = new InteractivePlanReview(AgentReviewMode.FULL_AUTO, null, this::capture);
        ToolResult result = new ToolExecutor(registry, Set.of(), null, review)
                .execute("import_requests", Map.of("file", "shop.har"));
        assertTrue(result.isSuccess(), result::toString);
        assertTrue(result.getData().contains("Imported 4 of 4 requests"), result::getData);
        assertTrue(result.getData().contains("${authorization}, ${x_csrf_token}"), result::getData);

        JMeterTreeNode group = (JMeterTreeNode) plan.getChildAt(1);
        assertEquals("Shop", group.getName());
        assertInstanceOf(ThreadGroup.class, group.getTestElement());
        TestElement defaults = ((JMeterTreeNode) group.getChildAt(0)).getTestElement();
        assertEquals("shop.example.com", defaults.getPropertyAsString(HTTPSamplerBase.DOMAIN));
        assertEquals("https", defaults.getPropertyAsString(HTTPSamplerBase.PROTOCOL));
        assertInstanceOf(org.apache.jmeter.protocol.http.control.CookieManager.class,
                ((JMeterTreeNode) group.getChildAt(1)).getTestElement());
        HeaderManager shared = assertInstanceOf(HeaderManager.class,
                ((JMeterTreeNode) group.getChildAt(2)).getTestElement());
        assertEquals("User-Agent", shared.get(0).getName());
        assertEquals(7, group.getChildCount());

        JMeterTreeNode itemsNode = (JMeterTreeNode) group.getChildAt(4);
        HTTPSamplerBase items = (HTTPSamplerBase) itemsNode.getTestElement();
        assertEquals("GET /api/items", itemsNode.getName());
        assertEquals("", items.getDomain());
        assertEquals("/api/items", items.getPath());
        assertEquals("red shoe", items.getArguments().getArgument(0).getValue());
        HeaderManager own = (HeaderManager) ((JMeterTreeNode) itemsNode.getChildAt(0)).getTestElement();
        assertEquals(2, own.size());
        assertEquals("${authorization}", own.get(0).getValue());

        HTTPSamplerBase cart = (HTTPSamplerBase) ((JMeterTreeNode) group.getChildAt(5)).getTestElement();
        assertEquals("POST", cart.getMethod());
        assertEquals("/api/cart?src=web", cart.getPath());
        assertTrue(cart.getPostBodyRaw());
        assertEquals("{\"sku\":\"A1\"}", cart.getArguments().getArgument(0).getValue());

        HTTPSamplerBase login = (HTTPSamplerBase) ((JMeterTreeNode) group.getChildAt(6)).getTestElement();
        assertEquals("auth.example.org", login.getDomain());
        assertFalse(login.getPostBodyRaw());
        assertEquals("pass", login.getArguments().getArgument(1).getName());
    }

    @Test
    void importRequestsIntoAnExistingParentSetsTheHostOnEachSampler() {
        var source = org.qainsights.jmeter.ai.service.apiimport.ApiSourceParser.parse("petstore.yaml",
                org.qainsights.jmeter.ai.service.apiimport.ApiFixtures.OPENAPI_YAML).orElseThrow();
        PlanEditProposal proposal = capture();
        Map<String, Object> args = new HashMap<>();
        args.put("file", "petstore.yaml");
        args.put("_source", source);
        args.put("selection", List.of("2", "getPet"));
        args.put("host", "http://localhost:8080");
        args.put("parent_id", id(users));
        ToolResult result = proposal.stage("import_requests", args);
        assertTrue(result.isSuccess(), result::toString);
        assertTrue(result.getData().contains("Imported 2 of 4 operations"), result::getData);
        assertTrue(result.getData().contains("${petId}"), result::getData);
        assertFalse(result.getData().contains("${api_key}"), result::getData);
        commitAll(proposal);
        assertEquals(3, users.getChildCount());
        HTTPSamplerBase create = (HTTPSamplerBase) ((JMeterTreeNode) users.getChildAt(1)).getTestElement();
        assertEquals("Create a pet", create.getName());
        assertEquals("localhost", create.getDomain());
        assertEquals(8080, create.getPort());
        assertEquals("http", create.getProtocol());
        assertTrue(create.getArguments().getArgument(0).getValue().contains("Rex"));
        HTTPSamplerBase get = (HTTPSamplerBase) ((JMeterTreeNode) users.getChildAt(2)).getTestElement();
        assertEquals("/v1/pets/${petId}", get.getPath());
    }

    private PlanEditProposal capture() {
        return PlanEditProposal.capture(EdtExecutor.direct(),
                () -> new LivePlan(model, this, "plan.jmx", () -> { }, commits::incrementAndGet));
    }

    private static PlanEditProposal.CommitResult commitAll(PlanEditProposal proposal) {
        PlanChangeSet review = proposal.review();
        return proposal.commit(review, review.groups().stream().map(Group::id).collect(Collectors.toSet()));
    }

    private void stage(PlanEditProposal proposal, String tool, JMeterTreeNode node, Object... args) {
        stage(proposal, tool, id(node), args);
    }

    private static void stage(PlanEditProposal proposal, String tool, String id, Object... args) {
        Map<String, Object> arguments = new HashMap<>();
        arguments.put("element_id", id);
        for (int i = 0; i < args.length; i += 2) {
            arguments.put((String) args[i], args[i + 1]);
        }
        stage(proposal, tool, arguments);
    }

    private static void stage(PlanEditProposal proposal, String tool, Map<String, Object> args) {
        ToolResult result = proposal.stage(tool, args);
        assertTrue(result.isSuccess(), () -> String.valueOf(result));
    }

    private String id(JMeterTreeNode node) {
        return ids.idOf(node);
    }

    private JMeterTreeNode add(JMeterTreeNode parent, TestElement element, String name) {
        element.setName(name);
        JMeterTreeNode node = new JMeterTreeNode(element, model);
        model.insertNodeInto(node, parent, parent.getChildCount());
        return node;
    }

    private JMeterTreeNode addEnabledConstantTimer(String name) {
        TestElement element = new ConstantTimerGui().createTestElement();
        element.setEnabled(true);
        return add(users, element, name);
    }

    private PlanEditProposal stageConstantTimerAdd() {
        PlanEditProposal proposal = capture();
        stage(proposal, "add_element", Map.of("element_type", "ConstantTimer", "parent_id", id(users),
                "name", "Agent timer"));
        return proposal;
    }

    private JMeterTreeNode namedPlan() {
        JMeterTreeNode node = (JMeterTreeNode) model.getChild(model.getRoot(), 0);
        node.setName("Test Plan");
        return node;
    }
}
