package org.qainsights.jmeter.ai.gui;

import java.util.function.LongSupplier;

import javax.swing.Timer;

/**
 * Coalesces rapid streaming tokens into smooth live Markdown renders on the
 * EDT so users see formatted headings, bold text, lists, and code blocks as
 * tokens arrive rather than raw Markdown syntax until stream completion.
 */
final class StreamingMarkdownController {

    static final int RENDER_INTERVAL_MS = 60;
    static final int LARGE_BUFFER_INTERVAL_MS = 250;
    static final int LARGE_BUFFER_CHARS = 8000;

    private final Runnable renderAction;
    private final LongSupplier clock;
    private Timer coalescingTimer;
    private long lastRenderMillis;
    private boolean hasRendered;

    StreamingMarkdownController(Runnable renderAction) {
        this(renderAction, System::currentTimeMillis);
    }

    StreamingMarkdownController(Runnable renderAction, LongSupplier clock) {
        this.renderAction = renderAction;
        this.clock = clock;
    }

    /**
     * Notifies the controller that a new token arrived. Renders immediately
     * when enough time has elapsed; otherwise schedules a trailing render.
     */
    void onToken(int bufferLength) {
        int interval = interval(bufferLength);
        long now = clock.getAsLong();
        if (!hasRendered || now - lastRenderMillis >= interval) {
            renderNow();
        } else {
            if (coalescingTimer == null) {
                coalescingTimer = new Timer(interval, event -> renderNow());
                coalescingTimer.setRepeats(false);
            }
            coalescingTimer.setInitialDelay(interval);
            coalescingTimer.restart();
        }
    }

    /** Cancels any pending scheduled render (called when streaming finishes or card detaches). */
    void stop() {
        if (coalescingTimer != null) {
            coalescingTimer.stop();
        }
        lastRenderMillis = 0L;
        hasRendered = false;
    }

    private static int interval(int bufferLength) {
        return bufferLength <= LARGE_BUFFER_CHARS ? RENDER_INTERVAL_MS : LARGE_BUFFER_INTERVAL_MS;
    }

    private void renderNow() {
        if (coalescingTimer != null) {
            coalescingTimer.stop();
        }
        lastRenderMillis = clock.getAsLong();
        hasRendered = true;
        renderAction.run();
    }
}
