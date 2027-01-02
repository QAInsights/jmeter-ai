package org.qainsights.jmeter.ai.gui;

import org.qainsights.jmeter.ai.utils.AiConfig;

/** The view Feather Wand opens in. */
enum OpenView {
    CHAT("chat", "Chat panel"),
    AGENT("agent", "Agent view");

    static final String KEY = "jmeter.ai.panel.open.view";

    final String value;
    final String label;

    OpenView(String value, String label) {
        this.value = value;
        this.label = label;
    }

    static OpenView configured() {
        return AGENT.value.equalsIgnoreCase(AiConfig.getProperty(KEY, CHAT.value).trim()) ? AGENT : CHAT;
    }
}
