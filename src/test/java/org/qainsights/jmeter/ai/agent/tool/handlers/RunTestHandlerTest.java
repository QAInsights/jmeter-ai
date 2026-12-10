package org.qainsights.jmeter.ai.agent.tool.handlers;

import java.util.Collections;

import org.apache.jmeter.gui.action.ActionNames;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.protocol.http.sampler.HTTPSamplerProxy;
import org.apache.jmeter.testelement.TestPlan;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.agent.jmeter.TestRunController;
import org.qainsights.jmeter.ai.agent.tool.Tool;
import org.qainsights.jmeter.ai.agent.tool.ToolResult;

import static org.junit.jupiter.api.Assertions.*;

/** Unit tests for {@link RunTestHandler} using an in-memory tree and fake controller. */
class RunTestHandlerTest {

    /** Records the last dispatched action and toggles success/running state. */
    private static final class FakeController implements TestRunController {
        String lastAction;
        boolean succeed = true;
        boolean running = false;

        @Override
        public boolean dispatch(String actionName) {
            this.lastAction = actionName;
            return succeed;
        }

        @Override
        public boolean isRunning() {
            return running;
        }
    }

    private JMeterTreeNode root;
    private FakeController controller;
    private Tool tool;

    @BeforeEach
    void setUp() {
        TestPlan rootElement = new TestPlan();
        rootElement.setName("Test Plan");
        root = new JMeterTreeNode(rootElement, null);

        controller = new FakeController();
        tool = new RunTestHandler(() -> root, controller).tool();
    }

    @Test
    void readinessBlocksDispatchButWarningsDoNot() {
        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        sampler.setName("Draft request");
        root.add(new JMeterTreeNode(sampler, null));

        ToolResult blocked = tool.execute(Collections.emptyMap());
        assertEquals(RunTestHandler.ERR_NOT_READY, blocked.getErrorCode());
        assertTrue(blocked.getMessage().contains("Test Plan / Draft request"));
        assertNull(controller.lastAction);

        sampler.setDomain("${providedAtRuntime}");
        ToolResult started = tool.execute(Collections.emptyMap());
        assertTrue(started.isSuccess());
        assertTrue(started.getData().contains("${providedAtRuntime}"));
        assertEquals(ActionNames.ACTION_START, controller.lastAction);
    }

    @Test
    void spec_hasNoRequiredParameters() {
        assertEquals(RunTestHandler.RUN_TEST, tool.getSpec().getName());
        assertTrue(tool.getSpec().getRequiredParameters().isEmpty());
    }

    @Test
    void run_validRequest_dispatchesActionStartAndReportsSuccess() {
        ToolResult r = tool.execute(Collections.emptyMap());

        assertTrue(r.isSuccess());
        assertEquals(ActionNames.ACTION_START, controller.lastAction);
    }

    @Test
    void run_noTestPlan_returnsError() {
        Tool noPlan = new RunTestHandler(() -> null, controller).tool();
        ToolResult r = noPlan.execute(Collections.emptyMap());

        assertFalse(r.isSuccess());
        assertEquals(RunTestHandler.ERR_NO_TEST_PLAN, r.getErrorCode());
        assertNull(controller.lastAction);
    }

    @Test
    void run_whenDispatchFails_returnsDispatchFailedError() {
        controller.succeed = false;
        ToolResult r = tool.execute(Collections.emptyMap());

        assertFalse(r.isSuccess());
        assertEquals(RunTestHandler.ERR_DISPATCH_FAILED, r.getErrorCode());
    }

    @Test
    void run_whenAlreadyRunning_returnsAlreadyRunningErrorWithoutDispatching() {
        controller.running = true;
        ToolResult r = tool.execute(Collections.emptyMap());

        assertFalse(r.isSuccess());
        assertEquals(RunTestHandler.ERR_ALREADY_RUNNING, r.getErrorCode());
        assertNull(controller.lastAction);
    }
}
