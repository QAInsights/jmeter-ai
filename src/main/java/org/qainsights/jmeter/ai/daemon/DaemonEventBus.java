package org.qainsights.jmeter.ai.daemon;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Fan-out SSE event bus for live Agent View updates (chat tokens, reasoning,
 * tool activity, plan review cards, question cards, confirmation prompts,
 * smoke run cards, and test-plan mutations).
 * <p>
 * Each subscriber owns a bounded queue and dedicated daemon writer thread so a
 * slow or stalled SSE client can never block {@link #emit} or daemon shutdown.
 */
public final class DaemonEventBus implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(DaemonEventBus.class);
    private static final byte[] HEARTBEAT = ": ping\n\n".getBytes(StandardCharsets.UTF_8);
    private static final int SUBSCRIBER_QUEUE_CAPACITY = 256;

    private final ObjectMapper json = new ObjectMapper();
    private final List<Subscriber> subscribers = new CopyOnWriteArrayList<>();
    private final ScheduledExecutorService heartbeat;

    private final class Subscriber {
        private final HttpExchange exchange;
        private final OutputStream out;
        private final BlockingQueue<byte[]> queue = new ArrayBlockingQueue<>(SUBSCRIBER_QUEUE_CAPACITY);
        private final AtomicBoolean closed = new AtomicBoolean(false);
        private final Thread writer;

        Subscriber(HttpExchange exchange, OutputStream out) {
            this.exchange = exchange;
            this.out = out;
            this.writer = new Thread(this::drainLoop, "fw-daemon-sse-writer");
            this.writer.setDaemon(true);
            this.writer.start();
        }

        boolean offer(byte[] frame) {
            if (closed.get()) {
                return false;
            }
            if (!queue.offer(frame)) {
                log.debug("Dropping stalled SSE subscriber (queue full)");
                close();
                return false;
            }
            return true;
        }

        private void drainLoop() {
            try {
                while (!closed.get()) {
                    byte[] frame = queue.take();
                    if (closed.get()) {
                        break;
                    }
                    out.write(frame);
                    out.flush();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (IOException | RuntimeException e) {
                // client disconnected or stream closed
            } finally {
                close();
            }
        }

        void close() {
            if (!closed.compareAndSet(false, true)) {
                return;
            }
            subscribers.remove(this);
            queue.clear();
            writer.interrupt();
            try {
                out.close();
            } catch (IOException | RuntimeException ignored) {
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
        if (!subscriber.offer(": connected\n\n".getBytes(StandardCharsets.UTF_8))) {
            subscriber.close();
        }
    }

    /** Broadcasts a typed JSON event to all connected SSE clients without blocking callers. */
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
            subscriber.offer(frame);
        }
    }

    public int subscriberCount() {
        return subscribers.size();
    }

    private void sendHeartbeats() {
        for (Subscriber subscriber : subscribers) {
            subscriber.offer(HEARTBEAT);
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
