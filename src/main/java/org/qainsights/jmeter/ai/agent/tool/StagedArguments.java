package org.qainsights.jmeter.ai.agent.tool;

import java.util.Map;

/**
 * Implemented by a {@link Tool} whose arguments refer to something only the live run can
 * reach (for example an attached file). Plan review stages edits on an isolated copy of the
 * plan with a fresh tool instance, so the executor asks the registered tool to resolve such
 * references into the arguments first.
 */
public interface StagedArguments {

    /** Returns the arguments to stage with; return {@code arguments} unchanged when nothing resolves. */
    Map<String, Object> forStaging(Map<String, Object> arguments);
}
