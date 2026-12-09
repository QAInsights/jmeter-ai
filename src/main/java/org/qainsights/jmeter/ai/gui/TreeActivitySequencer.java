package org.qainsights.jmeter.ai.gui;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.function.BinaryOperator;

/**
 * Pure timing/queueing state machine behind the agent-activity tree glow: decides
 * which target is "active" (should be highlighted) at any given instant, enforcing
 * a minimum visible duration per target so fast-firing tool calls stay perceivable,
 * and a fade-out once the whole run is finished.
 * <p>
 * Deterministic and AWT-free - {@code now} is supplied by the caller (typically a
 * {@code javax.swing.Timer} tick) rather than read internally, so this is fully
 * unit-testable without a live Swing environment.
 *
 * @param <T> the highlighted target's identity (e.g. a tree node); compared via
 *            {@code equals}
 */
public final class TreeActivitySequencer<T> {

    /** Minimum time (ms) a target stays visible before advancing to the next queued one. */
    public static final long MIN_VISIBLE_MILLIS = 700;

    /** Duration (ms) of the fade-out once the run finishes. */
    public static final long FADE_MILLIS = MotionPreference.TRANSITION_MILLIS;

    /** Bounds the pending queue so a very long run doesn't trail minutes behind. */
    private static final int MAX_QUEUED = 12;

    private enum State { IDLE, SHOWING, FADING }

    /** Result of a {@link #tick} call: what should be painted right now. */
    public static final class Frame<T> {
        private final T target;
        private final float alpha;
        private final boolean showing;

        private Frame(T target, float alpha, boolean showing) {
            this.target = target;
            this.alpha = alpha;
            this.showing = showing;
        }

        /** The target to highlight, or {@code null} if nothing should be highlighted. */
        public T getTarget() {
            return target;
        }

        /** Opacity to paint the highlight at, from 0f (invisible) to 1f (fully visible). */
        public float getAlpha() {
            return alpha;
        }

        public boolean isIdle() {
            return target == null;
        }

        boolean isShowing() {
            return showing;
        }
    }

    private final Deque<T> pending = new ArrayDeque<>();
    private final boolean pulse;
    private final BinaryOperator<T> mergeOverflow;
    private State state = State.IDLE;
    private T active;
    private long phaseStartedAt;

    public TreeActivitySequencer() {
        this(false);
    }

    TreeActivitySequencer(boolean pulse) {
        this(pulse, null);
    }

    TreeActivitySequencer(boolean pulse, BinaryOperator<T> mergeOverflow) {
        this.pulse = pulse;
        this.mergeOverflow = mergeOverflow;
    }

    /** Convenience overload using {@code System.currentTimeMillis()} as "now". */
    public void enqueue(T target) {
        enqueue(target, System.currentTimeMillis());
    }

    /**
     * Requests that {@code target} be highlighted. If nothing is currently showing,
     * it becomes active immediately; otherwise it is queued behind whatever is
     * currently visible. On overflow, merge with the newest pending entry if a
     * combiner is configured; otherwise drop the oldest queued entry.
     * Re-requesting the currently-active (or already back-of-queue) target is a no-op.
     * Also cancels any in-progress fade-out (see {@link #finish()}), since new activity
     * means the run isn't actually done yet.
     */
    public synchronized void enqueue(T target, long nowMillis) {
        if (target == null) {
            return;
        }
        if (state == State.IDLE || (!pulse && state == State.FADING)) {
            beginShowing(target, nowMillis);
            return;
        }
        if (state == State.SHOWING && target.equals(active)) {
            return;
        }
        if (!pending.isEmpty() && target.equals(pending.peekLast())) {
            return;
        }
        if (pending.size() >= MAX_QUEUED) {
            if (mergeOverflow == null) {
                pending.removeFirst();
            } else {
                target = mergeOverflow.apply(pending.removeLast(), target);
            }
        }
        pending.addLast(target);
    }

    /**
     * Signals that the agent run has finished. Discards queued targets and fades
     * only the currently displayed target.
     */
    public synchronized void finish() {
        finish(System.currentTimeMillis());
    }

    synchronized void finish(long nowMillis) {
        pending.clear();
        if (state == State.SHOWING) {
            state = State.FADING;
            phaseStartedAt = nowMillis;
        }
    }

    /** Resets to idle immediately, discarding any active or queued targets. */
    public synchronized void reset() {
        state = State.IDLE;
        active = null;
        pending.clear();
    }

    /** Convenience overload using {@code System.currentTimeMillis()} as "now". */
    public Frame<T> tick() {
        return tick(System.currentTimeMillis());
    }

    /**
     * Advances the state machine to the given time and reports what should be
     * painted right now.
     *
     * @param nowMillis current time, e.g. {@code System.currentTimeMillis()}
     */
    public synchronized Frame<T> tick(long nowMillis) {
        return tick(nowMillis, true);
    }

    synchronized Frame<T> tick(long nowMillis, boolean fade) {
        if (state == State.SHOWING) {
            if (nowMillis - phaseStartedAt >= MIN_VISIBLE_MILLIS) {
                if (pulse && fade) {
                    state = State.FADING;
                    phaseStartedAt = nowMillis;
                } else if (!pending.isEmpty()) {
                    beginShowing(pending.pollFirst(), nowMillis);
                } else if (pulse) {
                    reset();
                }
            }
        } else if (state == State.FADING) {
            if (!fade || nowMillis - phaseStartedAt >= FADE_MILLIS) {
                if (pending.isEmpty()) {
                    reset();
                } else {
                    beginShowing(pending.pollFirst(), nowMillis);
                }
            }
        }

        if (state == State.IDLE) {
            return new Frame<>(null, 0f, false);
        }
        if (state == State.FADING) {
            long elapsed = nowMillis - phaseStartedAt;
            float alpha = 1f - Math.min(1f, elapsed / (float) FADE_MILLIS);
            return new Frame<>(active, alpha, false);
        }
        return new Frame<>(active, 1f, true);
    }

    private void beginShowing(T target, long nowMillis) {
        state = State.SHOWING;
        active = target;
        phaseStartedAt = nowMillis;
    }
}
