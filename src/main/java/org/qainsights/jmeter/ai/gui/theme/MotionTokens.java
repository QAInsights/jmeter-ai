package org.qainsights.jmeter.ai.gui.theme;

import org.qainsights.jmeter.ai.utils.AiConfig;

/**
 * Shared motion tokens and Reduce Motion preference for all Feather Wand UI surfaces.
 */
public final class MotionTokens {

    public static final int TRANSITION_MILLIS = 150;
    public static final int THINKING_FRAME_MILLIS = 40;
    public static final int COPY_CONFIRMATION_MILLIS = 2000;
    public static final String REDUCE_MOTION_KEY = "jmeter.ai.ui.reduce_motion";

    private MotionTokens() {
    }

    public static boolean isReduceMotionEnabled() {
        return Boolean.parseBoolean(AiConfig.getProperty(REDUCE_MOTION_KEY, "false"));
    }

    /** Returns {@code 0} when Reduce Motion is enabled, otherwise {@code Math.max(0, millis)}. */
    public static int duration(int millis) {
        return isReduceMotionEnabled() ? 0 : Math.max(0, millis);
    }
}
