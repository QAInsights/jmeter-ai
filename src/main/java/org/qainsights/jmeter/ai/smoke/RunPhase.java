package org.qainsights.jmeter.ai.smoke;

/** Stages of a load test that has a fault injected partway through, in the order they happen. */
public enum RunPhase {
    WARM_UP,
    BASELINE,
    /** The fault was requested but is not confirmed yet. */
    INJECTING,
    FAULT,
    /** Removal of the fault was requested but is not confirmed yet. */
    RECOVERING,
    RECOVERY
}
