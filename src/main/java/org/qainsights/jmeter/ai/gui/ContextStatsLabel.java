package org.qainsights.jmeter.ai.gui;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.util.Locale;
import javax.swing.Icon;
import javax.swing.JLabel;

import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.service.usage.SpendGuard;
import org.qainsights.jmeter.ai.service.usage.UsageStats;

/**
 * Compact context usage ring with its percentage, rendered right-aligned next to Send. Hovering
 * reveals a human-readable summary ("2.9k of 1M tokens used") along with the
 * exact token counts, session totals, and estimated cost.
 */
class ContextStatsLabel extends JLabel {

    private static final int RING_SIZE = 16;
    private double usageRatio;
    private boolean hasStats;
    private boolean contextWindowKnown;

    ContextStatsLabel() {
        setForeground(ThemeColors.secondaryText());
        setFont(UiTokens.caption(getFont()));
        getAccessibleContext().setAccessibleName("Context usage");
        setText("");
        setIcon(null);
    }

    /**
     * Renders the current stats. Call on the EDT.
     *
     * @param contextTokens prompt size of the last request (or estimate)
     * @param estimated     true when {@code contextTokens} is heuristic, not server-reported
     * @param contextWindow the selected model's context window (0 = unknown)
     * @param stats         session totals from {@link UsageStats}
     */
    void showStats(long contextTokens, boolean estimated, long contextWindow, UsageStats.Snapshot stats) {
        showStats(contextTokens, estimated, contextWindow, stats, null);
    }

    /** @param spend the spend limit closest to being reached; null or scope-less when no limit is set */
    void showStats(long contextTokens, boolean estimated, long contextWindow, UsageStats.Snapshot stats,
                   SpendGuard.Verdict spend) {
        boolean limited = spend != null && spend.scope() != null;
        if (limited && spend.spentUsd() > 0 && contextTokens <= 0 && stats.calls() == 0) {
            hasStats = true;
            contextWindowKnown = false;
            usageRatio = 0.0;
            setIcon(null);
            setText(spendText(spend));
            setForeground(spendColor(spend));
            getAccessibleContext().setAccessibleName("Estimated spend " + spend.describe());
            setToolTipText("<html>Estimated spend: " + spend.describe() + "</html>");
            return;
        }
        if (contextTokens <= 0 && stats.calls() == 0) {
            hasStats = false;
            usageRatio = 0.0;
            contextWindowKnown = false;
            setText("");
            setIcon(null);
            setToolTipText(null);
            getAccessibleContext().setAccessibleName("Context usage");
            return;
        }
        hasStats = true;
        contextWindowKnown = contextWindow > 0;
        usageRatio = contextWindow > 0
                ? Math.min(1.0, Math.max(0.0, (double) contextTokens / contextWindow))
                : 0.0;
        // A bare ring reads as a stalled spinner; the figure beside it says what it measures.
        String context = contextWindow > 0 ? formatPercent(usageRatio) : formatTokens(contextTokens);
        setText(limited ? context + " \u00b7 " + spendText(spend) : context);
        setForeground(limited ? spendColor(spend) : ThemeColors.secondaryText());
        setIconTextGap(UiTokens.SPACE_1);
        setIcon(new ContextRingIcon());

        String summary = formatHeadline(contextTokens, estimated, contextWindow);
        getAccessibleContext().setAccessibleName(limited ? summary + ", estimated spend " + spend.describe() : summary);
        String tip = buildTooltip(summary, contextTokens, estimated, contextWindow, stats);
        setToolTipText(limited
                ? tip.replace("</html>", "<br>Estimated spend: " + spend.describe() + "</html>") : tip);
        repaint();
    }

    /** "$0.42 / $5.00 today". */
    static String spendText(SpendGuard.Verdict spend) {
        String scope = switch (spend.scope()) {
            case CONVERSATION -> "chat";
            case DAY -> "today";
            case MONTH -> "month";
        };
        return "$" + formatUsd(spend.spentUsd()) + " / $" + formatUsd(spend.limitUsd()) + " " + scope;
    }

    private static java.awt.Color spendColor(SpendGuard.Verdict spend) {
        return switch (spend.level()) {
            case BLOCK -> ThemeColors.error();
            case WARN -> ThemeColors.warning();
            case OK -> ThemeColors.secondaryText();
        };
    }

    boolean hasStats() {
        return hasStats;
    }

    double usageRatio() {
        return usageRatio;
    }

    private static String formatHeadline(long contextTokens, boolean estimated, long contextWindow) {
        String marker = estimated ? "~" : "";
        String used = marker + formatTokens(contextTokens);
        if (contextWindow > 0) {
            return used + " of " + ModelPickerRenderer.formatContext(contextWindow) + " tokens used";
        }
        return used + " tokens used";
    }

    private static String buildTooltip(
            String headline, long contextTokens, boolean estimated,
            long contextWindow, UsageStats.Snapshot stats) {
        StringBuilder tip = new StringBuilder("<html>");
        tip.append("<b>").append(headline).append("</b>");
        tip.append("<br>Context: ").append(formatExact(contextTokens));
        if (contextWindow > 0) {
            tip.append(" / ").append(formatExact(contextWindow))
                    .append(String.format(Locale.ROOT, " (%.1f%%)", contextTokens * 100.0 / contextWindow));
        }
        if (estimated) {
            tip.append(" (estimated)");
        }
        if (stats.calls() > 0) {
            tip.append("<br>Session: ").append(formatExact(stats.totalInput())).append(" in · ")
                    .append(formatExact(stats.totalOutput())).append(" out over ")
                    .append(stats.calls()).append(stats.calls() == 1 ? " response" : " responses");
        }
        if (stats.costKnown()) {
            tip.append("<br>Estimated cost (priced responses): $").append(formatUsd(stats.costUsd()));
        }
        return tip.append("</html>").toString();
    }

    /** Whole-number share of the context window: 0.031 → "3%", anything below 1% → "<1%". */
    static String formatPercent(double ratio) {
        long percent = Math.round(ratio * 100.0);
        return ratio > 0 && percent < 1 ? "<1%" : percent + "%";
    }

    /** Compact token count with one decimal: 12345 → "12.3k", 1500000 → "1.5M". */
    static String formatTokens(long tokens) {
        if (tokens >= 1_000_000) {
            return trimZero(tokens / 1_000_000.0) + "M";
        }
        if (tokens >= 1_000) {
            return trimZero(tokens / 1_000.0) + "k";
        }
        return Long.toString(tokens);
    }

    private static String trimZero(double value) {
        return String.format(Locale.ROOT, "%.1f", value).replaceAll("\\.0$", "");
    }

    /** USD with cents normally, mils for sub-cent amounts: 0.0412 → "0.04", 0.0042 → "0.0042". */
    static String formatUsd(double usd) {
        if (usd >= 0.01 || usd == 0) {
            return String.format(Locale.ROOT, "%.2f", usd);
        }
        String tiny = String.format(Locale.ROOT, "%.4f", usd).replaceAll("0+$", "");
        return tiny.endsWith(".") ? "0.00" : tiny;
    }

    private static String formatExact(long tokens) {
        return String.format(Locale.ROOT, "%,d", tokens);
    }

    private final class ContextRingIcon implements Icon {
        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                int pad = 2;
                int diameter = RING_SIZE - pad * 2;
                g2.setStroke(contextWindowKnown
                        ? new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
                        : new BasicStroke(2f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND,
                                10f, new float[] { 2f, 2f }, 0f));
                g2.setColor(ThemeColors.blend(ThemeColors.secondaryText(), ThemeColors.elevatedSurface(), 0.55f));
                g2.drawOval(x + pad, y + pad, diameter, diameter);

                int angle = Math.max(usageRatio > 0 ? 12 : 0, (int) Math.round(usageRatio * 360.0));
                if (contextWindowKnown && angle > 0) {
                    g2.setColor(ringColor(usageRatio));
                    g2.drawArc(x + pad, y + pad, diameter, diameter, 90, -angle);
                }
            } finally {
                g2.dispose();
            }
        }

        private Color ringColor(double ratio) {
            if (ratio >= 0.90) {
                return ThemeColors.error();
            }
            if (ratio >= 0.75) {
                return ThemeColors.warning();
            }
            return ThemeColors.accent();
        }

        @Override
        public int getIconWidth() {
            return RING_SIZE;
        }

        @Override
        public int getIconHeight() {
            return RING_SIZE;
        }
    }
}
