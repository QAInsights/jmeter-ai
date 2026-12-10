package org.qainsights.jmeter.ai.gui;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/** Owned by the Swing event dispatch thread. */
final class SubmissionQueue<T> {
    static final int LIMIT = 10;

    private final Deque<T> pending = new ArrayDeque<>();
    private T active;
    private boolean paused;

    T active() {
        return active;
    }

    List<T> pending() {
        return List.copyOf(pending);
    }

    boolean isFull() {
        return pending.size() >= LIMIT;
    }

    boolean hasPending() {
        return !pending.isEmpty();
    }

    boolean isPaused() {
        return paused;
    }

    void enqueue(T item) {
        if (isFull()) {
            throw new IllegalStateException("Message queue is full");
        }
        pending.addLast(item);
    }

    T next() {
        if (active == null && !paused) {
            active = pending.pollFirst();
            return active;
        }
        return null;
    }

    void begin(T item) {
        if (active != null || (hasPending() && !paused)) {
            throw new IllegalStateException("Another submission is active or ready to run");
        }
        active = item;
    }

    boolean finish(T item, boolean successful) {
        if (active == null || active != item) {
            return false;
        }
        active = null;
        paused = (paused || !successful) && hasPending();
        return true;
    }

    void remove(T item) {
        for (var iterator = pending.iterator(); iterator.hasNext();) {
            if (iterator.next() == item) {
                iterator.remove();
                break;
            }
        }
        if (!hasPending()) {
            paused = false;
        }
    }

    void resume() {
        paused = false;
    }

    void pause() {
        paused = hasPending();
    }

    void clear() {
        pending.clear();
        paused = false;
    }
}
