package org.qainsights.jmeter.ai.gui;

import org.qainsights.jmeter.ai.gui.theme.MotionTokens;

final class MotionPreference {
    static final int TRANSITION_MILLIS = MotionTokens.TRANSITION_MILLIS;
    static final String REDUCE_MOTION_KEY = MotionTokens.REDUCE_MOTION_KEY;

    private MotionPreference() {
    }

    static boolean isReduceMotionEnabled() {
        return MotionTokens.isReduceMotionEnabled();
    }
}
