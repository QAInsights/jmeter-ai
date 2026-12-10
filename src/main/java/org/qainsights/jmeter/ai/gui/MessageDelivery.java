package org.qainsights.jmeter.ai.gui;

import org.qainsights.jmeter.ai.utils.AiConfig;

enum MessageDelivery {
    QUEUE("queue", "Queue messages"),
    WAIT("wait", "Wait for the current response"),
    IMMEDIATE("immediate", "Send immediately");

    static final String KEY = "jmeter.ai.message.delivery";

    final String value;
    final String label;

    MessageDelivery(String value, String label) {
        this.value = value;
        this.label = label;
    }

    static MessageDelivery configured() {
        String value = AiConfig.getProperty(KEY, QUEUE.value).trim();
        for (MessageDelivery mode : values()) {
            if (mode.value.equalsIgnoreCase(value)) {
                return mode;
            }
        }
        return QUEUE;
    }
}
