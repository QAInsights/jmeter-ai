package org.qainsights.jmeter.ai.connect;

import java.util.Map;

/** Asked before a connector tool that can change the external system runs. */
@FunctionalInterface
public interface ConnectorApproval {

    enum Decision { ALLOW_ONCE, ALWAYS_ALLOW, DENY }

    Decision ask(ConnectorConfig connector, String toolName, Map<String, Object> arguments);
}
