package org.qainsights.jmeter.ai.gui;

import org.qainsights.jmeter.ai.utils.AiConfig;

final class MotionPreference {
    static final int TRANSITION_MILLIS = 150;
    static final String REDUCE_MOTION_KEY = "jmeter.ai.ui.reduce_motion";

    private MotionPreference() {
    }

    static boolean isReduceMotionEnabled() {
        return Boolean.parseBoolean(AiConfig.getProperty(REDUCE_MOTION_KEY, "false"));
    }
}
