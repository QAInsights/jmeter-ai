package org.qainsights.jmeter.ai.agent.tool.handlers;

import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.action.ActionNames;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.qainsights.jmeter.ai.agent.jmeter.EdtExecutor;
import org.qainsights.jmeter.ai.agent.jmeter.PlanReadiness;
import org.qainsights.jmeter.ai.agent.jmeter.TestRunController;
import org.qainsights.jmeter.ai.agent.tool.Tool;
import org.qainsights.jmeter.ai.agent.tool.ToolResult;
import org.qainsights.jmeter.ai.agent.tool.ToolSpec;

/**
 * The {@code run_test} agent tool. Triggers the exact same
 * {@code ActionNames.ACTION_START} that JMeter's own "Start" toolbar button
 * uses, so the test runs with whatever listeners (View Results Tree, Summary
 * Report, ...) are already in the plan. This dispatches the action and
 * returns immediately - it does not wait for the test to finish or collect
 * results itself; check the plan's listeners for outcomes, and use
 * {@code stop_test} to stop it.
 */
public final class RunTestHandler {

    public static final String RUN_TEST = "run_test";

    public static final String ERR_NO_TEST_PLAN = "no_test_plan";
    public static final String ERR_ALREADY_RUNNING = "already_running";
    public static final String ERR_DISPATCH_FAILED = "dispatch_failed";
    public static final String ERR_NOT_READY = "plan_not_ready";

    private final Supplier<JMeterTreeNode> rootSupplier;
    private final TestRunController controller;
    private final Runnable commitEditor;
    private final EdtExecutor edt;

    /** Production constructor wiring the live JMeter tree and {@code ActionRouter}. */
    public RunTestHandler() {
        this(TestRunController.live());
    }

    public RunTestHandler(TestRunController controller) {
        this(ReadToolHandlers.guiPackageTree()::getRoot, controller, () -> {
            GuiPackage gui = GuiPackage.getInstance();
            if (gui != null) {
                gui.updateCurrentGui();
            }
        }, EdtExecutor.swing());
    }

    public RunTestHandler(Supplier<JMeterTreeNode> rootSupplier, TestRunController controller) {
        this(rootSupplier, controller, () -> { }, EdtExecutor.swing());
    }

    public RunTestHandler(Supplier<JMeterTreeNode> rootSupplier, TestRunController controller, EdtExecutor edt) {
        this(rootSupplier, controller, () -> { }, edt == null ? EdtExecutor.direct() : edt);
    }

    private RunTestHandler(Supplier<JMeterTreeNode> rootSupplier, TestRunController controller, Runnable commitEditor,
                           EdtExecutor edt) {
        this.rootSupplier = rootSupplier;
        this.controller = controller;
        this.commitEditor = commitEditor;
        this.edt = edt;
    }

    public Tool tool() {
        ToolSpec spec = ToolSpec.builder(RUN_TEST)
                .description("Starts running the current test plan - the same action as JMeter's own 'Start' "
                        + "toolbar button. Returns immediately once the run is triggered; it does not wait for "
                        + "the test to finish or report pass/fail results itself. Check whatever listeners "
                        + "(View Results Tree, Summary Report, ...) are in the plan for outcomes, and use "
                        + "stop_test to stop it. Fails if a test is already running - call stop_test first. "
                        + "There is no wait/sleep tool: do NOT call stop_test right after this to fake a fixed "
                        + "duration - it will stop the test within milliseconds, before anything meaningful "
                        + "runs. For a timed run, set the Thread Group's 'ThreadGroup.scheduler'=true and "
                        + "'ThreadGroup.duration'=<seconds> via update_element_property before calling "
                        + "run_test, and let JMeter stop it itself.")
                .addPrecondition("A test plan must be open (see get_tree_state)")
                .build();

        return new Tool() {
            @Override
            public ToolSpec getSpec() {
                return spec;
            }

            @Override
            public ToolResult execute(Map<String, Object> arguments) {
                return handle();
            }
        };
    }

    private ToolResult handle() {
        AtomicReference<ToolResult> result = new AtomicReference<>();
        edt.run(() -> result.set(startIfReady()));
        return result.get();
    }

    private ToolResult startIfReady() {
        JMeterTreeNode root = rootSupplier.get();
        if (root == null) {
            return ToolResult.error(ERR_NO_TEST_PLAN, "No test plan is currently open.");
        }
        if (controller.isRunning()) {
            return ToolResult.error(ERR_ALREADY_RUNNING,
                    "A test is already running. Use stop_test to stop it before starting a new run.");
        }
        commitEditor.run();
        PlanReadiness.Result readiness = PlanReadiness.inspect(root);
        if (!readiness.blockers().isEmpty()) {
            return ToolResult.error(ERR_NOT_READY, readiness.blockedMessage());
        }
        if (!controller.dispatch(ActionNames.ACTION_START)) {
            return ToolResult.error(ERR_DISPATCH_FAILED, "Could not start the test - no live JMeter GUI available.");
        }
        return ToolResult.ok("Test started. Check the plan's listeners (View Results Tree, Summary Report, ...) "
                + "for results; use stop_test to stop it." + readiness.warningText());
    }
}
