package org.qainsights.jmeter.ai.chaos;

/** Carries a message that is safe and useful to show in the UI. */
public class ChaosException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public ChaosException(String message) {
        super(message);
    }

    public ChaosException(String message, Throwable cause) {
        super(message, cause);
    }
}
