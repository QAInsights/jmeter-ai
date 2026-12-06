package org.qainsights.jmeter.ai.gui;

import javax.swing.Timer;

/**
 * Coalesces rapid streaming tokens into smooth live Markdown renders on the
 * EDT so users see formatted headings, bold text, lists, and code blocks as
 * tokens arrive rather than raw Markdown syntax until stream completion.
 */
final class StreamingMarkdownController {

    static final int RENDER_INTERVAL_MS = 60;

    private final Runnable renderAction;
    private Timer coalescingTimer;
    private long lastRenderMillis;

    StreamingMarkdownController(Runnable renderAction) {
        this.renderAction = renderAction;
    }

    /**
     * Notifies the controller that a new token arrived. Renders immediately
     * when enough time has elapsed or the token completes a common Markdown
     * construct; otherwise schedules a coalesced render on the EDT.
     */
    boolean onToken(String token) {
        long now = System.currentTimeMillis();
        if (now - lastRenderMillis >= RENDER_INTERVAL_MS || completesConstruct(token)) {
            renderNow();
            return true;
        }
        if (coalescingTimer == null) {
            coalescingTimer = new Timer(RENDER_INTERVAL_MS, event -> renderNow());
            coalescingTimer.setRepeats(false);
        }
        if (!coalescingTimer.isRunning()) {
            coalescingTimer.start();
        }
        return false;
    }

    /** Cancels any pending scheduled render (called when streaming finishes or card detaches). */
    void stop() {
        if (coalescingTimer != null) {
            coalescingTimer.stop();
        }
        lastRenderMillis = 0L;
    }

    private void renderNow() {
        if (coalescingTimer != null) {
            coalescingTimer.stop();
        }
        lastRenderMillis = System.currentTimeMillis();
        renderAction.run();
    }

    private static boolean completesConstruct(String token) {
        if (token == null || token.isEmpty()) {
            return false;
        }
        return token.indexOf('\n') >= 0
                || token.contains("**")
                || token.indexOf('`') >= 0
                || token.indexOf(']') >= 0;
    }
}
