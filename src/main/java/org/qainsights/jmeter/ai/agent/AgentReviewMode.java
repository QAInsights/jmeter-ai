package org.qainsights.jmeter.ai.agent;

import org.qainsights.jmeter.ai.utils.AiConfig;

public enum AgentReviewMode {
    REVIEW("review", "Review", "Review test plan changes before applying them"),
    AUTO_EDITS("auto-edits", "Auto-accept edits", "Apply routine edits; review removals and moves"),
    FULL_AUTO("full-auto", "Full auto", "Apply without prompts and review the run summary");

    public static final String KEY = "jmeter.ai.agent.review.mode";

    private final String value;
    private final String label;
    private final String description;

    AgentReviewMode(String value, String label, String description) {
        this.value = value;
        this.label = label;
        this.description = description;
    }

    public String value() {
        return value;
    }

    public String label() {
        return label;
    }

    public String description() {
        return description;
    }

    public boolean confirmsDestructive() {
        return this != FULL_AUTO;
    }

    public static AgentReviewMode configured() {
        return resolve(AiConfig.getProperty(KEY, null),
                AiConfig.getProperty(JMeterAgent.CONFIRM_DESTRUCTIVE_KEY, null));
    }

    static AgentReviewMode resolve(String value, String legacy) {
        if (value == null) {
            return "false".equalsIgnoreCase(legacy) ? FULL_AUTO : REVIEW;
        }
        for (AgentReviewMode mode : values()) {
            if (mode.value.equals(value.trim())) {
                return mode;
            }
        }
        return REVIEW;
    }
}
