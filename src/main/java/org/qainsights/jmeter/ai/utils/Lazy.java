package org.qainsights.jmeter.ai.utils;

import java.util.Objects;
import java.util.function.Supplier;

/**
 * A value that is built on first use and then kept. Provider and network clients load a whole
 * library, so the chat panel opens sooner when it only builds the ones that the person uses. Safe to use from
 * several threads.
 */
public final class Lazy<T> implements Supplier<T> {

    private Supplier<? extends T> builder;
    private T value;

    public Lazy(Supplier<? extends T> builder) {
        this.builder = Objects.requireNonNull(builder);
    }

    /** Builds the value now. A builder that throws runs again on the next call. */
    @Override
    public synchronized T get() {
        if (builder != null) {
            value = builder.get();
            builder = null;
        }
        return value;
    }
}
