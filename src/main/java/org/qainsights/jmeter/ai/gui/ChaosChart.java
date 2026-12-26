package org.qainsights.jmeter.ai.gui;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javax.swing.JPanel;
import javax.swing.UIManager;
import org.qainsights.jmeter.ai.chaos.ChaosLevels;
import org.qainsights.jmeter.ai.chaos.ChaosPlan;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.smoke.RunPhase;
import org.qainsights.jmeter.ai.smoke.RunPhases.Interval;
import org.qainsights.jmeter.ai.smoke.RunPhasesSnapshot;
import org.qainsights.jmeter.ai.smoke.RunPhasesSnapshot.PhaseResult;

/** p95 of all requests over failed requests on one time axis, with the fault window shaded and the SLA limit dashed. */
final class ChaosChart extends JPanel {

    private static final Map<RunPhase, String> LABELS = Map.of(RunPhase.WARM_UP, "Warm-up",
            RunPhase.BASELINE, "Baseline", RunPhase.FAULT, "Fault", RunPhase.RECOVERY, "Recovery");

    private ChaosLevels levels;
    private boolean finished;
    private List<Interval> timeline = List.of();
    /** One per fault, sharing the warm-up and the baseline. */
    private List<RunPhasesSnapshot> runs = List.of();

    ChaosChart() {
        setOpaque(false);
        getAccessibleContext().setAccessibleName("p95 response time and errors over time");
        setMinimumSize(new Dimension(320, 180));
    }

    @Override
    public Dimension getPreferredSize() {
        return new Dimension(640, Math.round(240 * UiTokens.zoom()));
    }

    void show(ChaosLevels newLevels, List<Interval> newTimeline, List<RunPhasesSnapshot> newRuns, boolean done) {
        levels = newLevels;
        finished = done;
        timeline = newTimeline;
        runs = newRuns;
        timeline.stream().reduce((first, second) -> second).ifPresent(last ->
                getAccessibleContext().setAccessibleDescription("Latest p95 " + last.p95Millis() + " ms, "
                        + last.errors() + " of " + last.samples() + " requests failed"));
        repaint();
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        if (levels == null) {
            return;
        }
        ChaosPlan plan = levels.first();
        Graphics2D g = (Graphics2D) graphics.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        Font font = UiTokens.caption(UIManager.getFont("Label.font"));
        g.setFont(font);
        FontMetrics metrics = g.getFontMetrics();
        int line = metrics.getHeight();

        long slowest = timeline.stream().mapToLong(Interval::p95Millis).max().orElse(0);
        double maxMillis = Math.max(slowest, plan.sla().p95Millis()) * 1.15;
        double seconds = finished && elapsed() > 0 ? elapsed()
                : Math.max(levels.total().toMillis() / 1000.0, elapsed());
        int left = metrics.stringWidth(millis((long) maxMillis)) + UiTokens.SPACE_3;
        double width = Math.max(1, getWidth() - left - UiTokens.SPACE_2);
        int top = line * 2 + UiTokens.SPACE_2;
        int bottom = getHeight() - line - UiTokens.SPACE_2;
        double errorHeight = Math.max(24, (bottom - top) * 0.2);
        double latencyBottom = bottom - errorHeight - UiTokens.SPACE_3;
        double latencyHeight = Math.max(1, latencyBottom - top);

        paintLegend(g, metrics, left);
        paintPhases(g, metrics, left, width, seconds, line * 2, top, bottom);

        g.setColor(ThemeColors.separator());
        g.draw(new Line2D.Double(left, latencyBottom, left + width, latencyBottom));
        g.draw(new Line2D.Double(left, bottom, left + width, bottom));
        g.setColor(ThemeColors.secondaryText(ThemeColors.canvas()));
        drawRight(g, metrics, "0", left - UiTokens.SPACE_1, (float) latencyBottom);
        drawRight(g, metrics, "0%", left - UiTokens.SPACE_1, bottom);
        drawRight(g, metrics, "100%", left - UiTokens.SPACE_1, (float) (bottom - errorHeight) + metrics.getAscent());
        for (int i = 0; i <= 4; i++) {
            String label = clock(Math.round(seconds * i / 4));
            float x = (float) (left + width * i / 4);
            x -= i == 0 ? 0 : i == 4 ? metrics.stringWidth(label) : metrics.stringWidth(label) / 2f;
            g.drawString(label, x, bottom + UiTokens.SPACE_1 + metrics.getAscent());
        }

        double limitY = latencyBottom - latencyHeight * plan.sla().p95Millis() / maxMillis;
        g.setColor(ThemeColors.warning());
        g.setStroke(new BasicStroke(1.2f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_BEVEL, 1f, new float[]{5, 4}, 0));
        g.draw(new Line2D.Double(left, limitY, left + width, limitY));
        g.setColor(ThemeColors.secondaryText(ThemeColors.canvas()));
        drawRight(g, metrics, millis(plan.sla().p95Millis()), left - UiTokens.SPACE_1,
                (float) limitY + metrics.getAscent() / 2f);

        Path2D path = new Path2D.Double();
        double barWidth = Math.max(1.5, width / Math.max(60, seconds) * 0.8);
        // The line breaks where nothing finished, instead of suggesting that all was well.
        Interval previous = null;
        for (Interval interval : timeline) {
            double x = left + width * interval.start().toMillis() / 1000.0 / seconds;
            double y = latencyBottom - latencyHeight * interval.p95Millis() / maxMillis;
            if (previous == null || !interval.continues(previous)) {
                path.moveTo(x, y);
            }
            path.lineTo(x, y);
            previous = interval;
            if (interval.errors() > 0) {
                double height = Math.max(2, errorHeight * interval.errorRate());
                g.setColor(ThemeColors.error());
                g.fill(new Rectangle2D.Double(x, bottom - height, barWidth, height));
            }
        }
        g.setColor(ThemeColors.accent());
        g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(path);
        g.dispose();
    }

    private void paintLegend(Graphics2D g, FontMetrics metrics, int x) {
        x = legend(g, metrics, x, ThemeColors.accent(), "p95 of all requests");
        x = legend(g, metrics, x, ThemeColors.warning(), "SLA limit");
        legend(g, metrics, x, ThemeColors.error(), "Failed requests");
    }

    private static int legend(Graphics2D g, FontMetrics metrics, int x, Color color, String text) {
        g.setColor(color);
        g.fillRoundRect(x, metrics.getHeight() / 2 - 2, UiTokens.SPACE_3, 4, 4, 4);
        g.setColor(ThemeColors.secondaryText(ThemeColors.canvas()));
        int textX = x + UiTokens.SPACE_4 + UiTokens.SPACE_1;
        g.drawString(text, textX, metrics.getAscent());
        return textX + metrics.stringWidth(text) + UiTokens.SPACE_4;
    }

    private void paintPhases(Graphics2D g, FontMetrics metrics, int left, double width, double seconds, int labelY,
                             int top, int bottom) {
        Instant origin = origin().orElse(null);
        if (origin == null) {
            return;
        }
        for (int level = 0; level < runs.size(); level++) {
            for (Map.Entry<RunPhase, PhaseResult> entry : runs.get(level).phases().entrySet()) {
                if (level == 0 || entry.getKey().compareTo(RunPhase.INJECTING) >= 0) {
                    paintPhase(g, metrics, entry, origin, level, left, width, seconds, labelY, top, bottom);
                }
            }
        }
    }

    private void paintPhase(Graphics2D g, FontMetrics metrics, Map.Entry<RunPhase, PhaseResult> entry,
                            Instant origin, int level, int left, double width, double seconds, int labelY, int top,
                            int bottom) {
        double from = Duration.between(origin, entry.getValue().startedAt()).toMillis() / 1000.0;
        double to = from + entry.getValue().duration().toMillis() / 1000.0;
        double x = left + width * from / seconds;
        double phaseWidth = width * (to - from) / seconds;
        if (entry.getKey() == RunPhase.FAULT) {
            g.setColor(ThemeColors.errorSoft());
            g.fill(new Rectangle2D.Double(x, top, phaseWidth, bottom - top));
        } else if (from > 0) {
            g.setColor(ThemeColors.separator());
            g.draw(new Line2D.Double(x, top, x, bottom));
        }
        String label = entry.getKey() == RunPhase.FAULT && levels.isSearch()
                ? levels.plans().get(level).kind().level() : LABELS.get(entry.getKey());
        if (label != null && metrics.stringWidth(label) < phaseWidth) {
            g.setColor(entry.getKey() == RunPhase.FAULT ? ThemeColors.error()
                    : ThemeColors.secondaryText(ThemeColors.canvas()));
            g.drawString(label, (float) x + 2, labelY);
        }
    }

    private Optional<Instant> origin() {
        return runs.stream().flatMap(run -> run.phases().values().stream()).findFirst().map(PhaseResult::startedAt);
    }

    private double elapsed() {
        return runs.stream().flatMap(run -> run.phases().values().stream()).mapToLong(phase ->
                Duration.between(origin().orElseThrow(), phase.startedAt()).plus(phase.duration()).toMillis())
                .max().orElse(0) / 1000.0;
    }

    private static void drawRight(Graphics2D g, FontMetrics metrics, String text, float right, float y) {
        g.drawString(text, right - metrics.stringWidth(text), y);
    }

    private static String millis(long value) {
        return value + " ms";
    }

    static String clock(long seconds) {
        return seconds / 60 + ":" + (seconds % 60 < 10 ? "0" : "") + seconds % 60;
    }
}
