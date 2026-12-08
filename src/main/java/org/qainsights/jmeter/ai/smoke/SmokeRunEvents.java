package org.qainsights.jmeter.ai.smoke;

import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Run completions are delivered on the publishing thread; GUI subscribers must use the EDT. */
public final class SmokeRunEvents {
    private static final Logger log = LoggerFactory.getLogger(SmokeRunEvents.class);
    private static final CopyOnWriteArrayList<Consumer<SmokeRunSnapshot>> listeners = new CopyOnWriteArrayList<>();

    private SmokeRunEvents() { }

    public interface Subscription extends AutoCloseable {
        @Override
        void close();
    }

    public static Subscription subscribe(Consumer<SmokeRunSnapshot> listener) {
        Objects.requireNonNull(listener);
        Consumer<SmokeRunSnapshot> subscriber = listener::accept;
        listeners.add(subscriber);
        return () -> listeners.remove(subscriber);
    }

    public static void publish(SmokeRunSnapshot snapshot) {
        for (Consumer<SmokeRunSnapshot> listener : listeners) {
            try {
                listener.accept(snapshot);
            } catch (RuntimeException e) {
                log.warn("Smoke run result listener failed", e);
            }
        }
    }
}
