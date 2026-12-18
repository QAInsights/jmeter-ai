package org.qainsights.jmeter.ai.connect;

import java.util.Map;
import org.qainsights.jmeter.ai.agent.tool.Tool;
import org.qainsights.jmeter.ai.agent.tool.ToolResult;
import org.qainsights.jmeter.ai.agent.tool.ToolSpec;

/** Tells the Agent when the last test ran, for time-ranged connector queries. */
public final class RunWindowTool implements Tool {

    public static final String NAME = "get_last_run_window";

    private static final ToolSpec SPEC = ToolSpec.builder(NAME)
            .description("Returns the start and end time (UTC and epoch milliseconds) of the most recent JMeter "
                    + "test run in this session. Call it before querying a metrics or logs connector about a "
                    + "test run, and use that exact range.")
            .build();

    @Override
    public ToolSpec getSpec() {
        return SPEC;
    }

    @Override
    public ToolResult execute(Map<String, Object> arguments) {
        return ToolResult.ok(RunWindow.get().describe());
    }
}
