package org.qainsights.jmeter.ai.daemon;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Fan-out SSE event bus for live Agent View updates (chat tokens, reasoning,
 * tool activity, plan review cards, question cards, confirmation prompts,
 * smoke run cards, and test-plan mutations).
 */
public final class DaemonEventBus implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(DaemonEventBus.class);
    private static final byte[] HEARTBEAT = ": ping\n\n".getBytes(StandardCharsets.UTF_8);

    private final ObjectMapper json = new ObjectMapper();
    private final List<Subscriber> subscribers = new CopyOnWriteArrayList<>();
    private final ScheduledExecutorService heartbeat;

    private static final class Subscriber {
        private final HttpExchange exchange;
        private final OutputStream out;
        private volatile boolean closed;

        Subscriber(HttpExchange exchange, OutputStream out) {
            this.exchange = exchange;
            this.out = out;
        }

        synchronized boolean send(byte[] frame) {
            if (closed) {
                return false;
            }
            try {
                out.write(frame);
                out.flush();
                return true;
            } catch (IOException | RuntimeException e) {
                close();
                return false;
            }
        }

        synchronized void close() {
            if (closed) {
                return;
            }
            closed = true;
            try {
                out.close();
            } catch (IOException ignored) {
                // already closed
            }
            try {
                exchange.close();
            } catch (RuntimeException ignored) {
                // already closed
            }
        }
    }

    public DaemonEventBus() {
        this.heartbeat = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "fw-daemon-sse-heartbeat");
            t.setDaemon(true);
            return t;
        });
        this.heartbeat.scheduleAtFixedRate(this::sendHeartbeats, 15, 15, TimeUnit.SECONDS);
    }

    /** Registers an open HTTP exchange as an SSE subscriber and sends the initial connected comment. */
    public void subscribe(HttpExchange exchange) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", "text/event-stream; charset=utf-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-cache");
        exchange.getResponseHeaders().set("Connection", "keep-alive");
        exchange.getResponseHeaders().set("X-Accel-Buffering", "no");
        exchange.sendResponseHeaders(200, 0);
        Subscriber subscriber = new Subscriber(exchange, exchange.getResponseBody());
        subscribers.add(subscriber);
        if (!subscriber.send(": connected\n\n".getBytes(StandardCharsets.UTF_8))) {
            subscribers.remove(subscriber);
        }
    }

    /** Broadcasts a typed JSON event to all connected SSE clients. */
    public void emit(String eventType, ObjectNode payload) {
        if (subscribers.isEmpty()) {
            return;
        }
        byte[] frame;
        try {
            String data = json.writeValueAsString(payload == null ? json.createObjectNode() : payload);
            frame = ("event: " + eventType + "\ndata: " + data + "\n\n").getBytes(StandardCharsets.UTF_8);
        } catch (IOException e) {
            log.warn("Failed to serialize SSE event '{}'", eventType, e);
            return;
        }
        for (Subscriber subscriber : subscribers) {
            if (!subscriber.send(frame)) {
                subscribers.remove(subscriber);
            }
        }
    }

    public int subscriberCount() {
        return subscribers.size();
    }

    private void sendHeartbeats() {
        for (Subscriber subscriber : subscribers) {
            if (!subscriber.send(HEARTBEAT)) {
                subscribers.remove(subscriber);
            }
        }
    }

    @Override
    public void close() {
        heartbeat.shutdownNow();
        for (Subscriber subscriber : subscribers) {
            subscriber.close();
        }
        subscribers.clear();
    }
}
