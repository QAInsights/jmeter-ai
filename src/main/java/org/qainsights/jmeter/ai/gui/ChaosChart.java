package org.qainsights.jmeter.ai.gui;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.ActionEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import javax.swing.AbstractAction;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import javax.swing.UIManager;
import org.qainsights.jmeter.ai.chaos.ChaosLevels;
import org.qainsights.jmeter.ai.chaos.ChaosPlan;
import org.qainsights.jmeter.ai.chaos.ChaosReview;
import org.qainsights.jmeter.ai.chaos.ChaosVerdict;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.smoke.RunPhase;
import org.qainsights.jmeter.ai.smoke.RunPhases.Interval;
import org.qainsights.jmeter.ai.smoke.RunPhasesSnapshot;
import org.qainsights.jmeter.ai.smoke.RunPhasesSnapshot.PhaseResult;

/**
 * Space-optimized p95 latency and error-rate chart for Chaos Test runs.
 * <p>
 * Keeps the legend in the enclosing card header, integrates phase labels into a compact top ribbon,
 * collapses the error band when error rate is 0%, auto-scales active error rates, supports live-fit
 * vs. full-plan time windows, and provides hover crosshair tooltips plus keyboard interval scrubbing.
 */
final class ChaosChart extends JPanel {

    private static final Map<RunPhase, String> LABELS = Map.of(
            RunPhase.WARM_UP, "Warm-up",
            RunPhase.BASELINE, "Baseline",
            RunPhase.FAULT, "Fault",
            RunPhase.RECOVERY, "Recovery");
    private static final Map<RunPhase, String> SHORT_LABELS = Map.of(
            RunPhase.WARM_UP, "WU",
            RunPhase.BASELINE, "Base",
            RunPhase.FAULT, "Fault",
            RunPhase.RECOVERY, "Rec");

    private ChaosLevels levels;
    private boolean finished;
    private boolean fitLive = true;
    private List<Interval> timeline = List.of();
    /** One per fault, sharing the warm-up and the baseline. */
    private List<RunPhasesSnapshot> runs = List.of();
    private int inspectedIndex = -1;
    private boolean keyboardFocus;

    /** Last painted plot geometry for hit-testing hover/click coordinates. */
    private int lastPlotLeft;
    private double lastPlotWidth;
    private double lastPlottedSeconds;

    ChaosChart() {
        setOpaque(false);
        setFocusable(true);
        setCursor(Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR));
        getAccessibleContext().setAccessibleName("p95 response time and error rate chart");
        getAccessibleContext().setAccessibleDescription(
                "Use Left and Right arrow keys to inspect intervals across the chaos run.");
        setMinimumSize(new Dimension(320, 170));
        installInteractions();
    }

    /** Compact legend strip designed to sit in the enclosing {@code DsCard} header trailing slot. */
    static JComponent legendBar() {
        JPanel legend = new JPanel(new FlowLayout(FlowLayout.RIGHT, UiTokens.SPACE_3, 0));
        legend.setOpaque(false);
        legend.add(legendItem("p95 (red > SLA)", LegendSwatch.LINE));
        legend.add(legendItem("SLA limit", LegendSwatch.DASHED));
        legend.add(legendItem("Errors", LegendSwatch.BAR));
        return legend;
    }

    private enum LegendSwatch { LINE, DASHED, BAR }

    private static JComponent legendItem(String text, LegendSwatch swatch) {
        JLabel label = new JLabel(text) {
            @Override
            public void updateUI() {
                super.updateUI();
                setFont(UiTokens.caption(UIManager.getFont("Label.font")));
                setForeground(ThemeColors.secondaryText(ThemeColors.surface()));
            }
        };
        LabelUtils.disableHtml(label);
        label.setFont(UiTokens.caption(UIManager.getFont("Label.font")));
        label.setForeground(ThemeColors.secondaryText(ThemeColors.surface()));
        label.setIconTextGap(UiTokens.SPACE_1);
        label.setIcon(new javax.swing.Icon() {
            @Override
            public int getIconWidth() {
                return swatch == LegendSwatch.BAR ? 9 : 14;
            }

            @Override
            public int getIconHeight() {
                return 10;
            }

            @Override
            public void paintIcon(java.awt.Component c, Graphics graphics, int x, int y) {
                Graphics2D g = (Graphics2D) graphics.create();
                try {
                    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    if (swatch == LegendSwatch.LINE) {
                        g.setColor(ThemeColors.accent());
                        g.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                        g.drawLine(x + 1, y + 5, x + 12, y + 5);
                    } else if (swatch == LegendSwatch.DASHED) {
                        g.setColor(ThemeColors.warning());
                        g.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_BEVEL,
                                1f, new float[]{4f, 2.5f}, 0f));
                        g.drawLine(x + 1, y + 5, x + 13, y + 5);
                    } else {
                        g.setColor(ThemeColors.error());
                        g.fillRoundRect(x + 1, y + 1, 7, 8, 2, 2);
                    }
                } finally {
                    g.dispose();
                }
            }
        });
        return label;
    }

    @Override
    public Dimension getPreferredSize() {
        return new Dimension(640, Math.round(210 * UiTokens.zoom()));
    }

    void setFitLive(boolean fitLive) {
        if (this.fitLive != fitLive) {
            this.fitLive = fitLive;
            repaint();
        }
    }

    boolean isFitLive() {
        return fitLive;
    }

    boolean isErrorBandCollapsed() {
        return peakErrorPercent() <= 0.0;
    }

    double errorAxisMaxPercent() {
        double peak = peakErrorPercent();
        if (peak <= 0.0) {
            return 0.0;
        }
        return Math.min(100.0, Math.max(5.0, Math.ceil(peak * 1.35 / 5.0) * 5.0));
    }

    int inspectedIndex() {
        return inspectedIndex;
    }

    void inspectInterval(int index) {
        int clamped = (index < 0 || timeline.isEmpty()) ? -1 : Math.min(index, timeline.size() - 1);
        if (inspectedIndex != clamped) {
            inspectedIndex = clamped;
            updateAccessibleDescription();
            repaint();
        }
    }

    double plottedSeconds() {
        if (levels == null) {
            return 0.0;
        }
        double elapsed = elapsed();
        double planned = Math.max(1.0, levels.total().toMillis() / 1000.0);
        if (finished && elapsed > 0) {
            return Math.max(elapsed, lastIntervalEnd());
        }
        if (fitLive) {
            double active = Math.max(elapsed, lastIntervalEnd());
            // Keep a modest lead ahead of live data without clipping intervals past planned duration.
            double padded = Math.max(30.0, active * 1.12);
            return Math.max(active, Math.min(planned, padded));
        }
        return Math.max(planned, elapsed);
    }

    void show(ChaosLevels newLevels, List<Interval> newTimeline, List<RunPhasesSnapshot> newRuns, boolean done) {
        levels = newLevels;
        finished = done;
        timeline = newTimeline == null ? List.of() : List.copyOf(newTimeline);
        runs = newRuns == null ? List.of() : List.copyOf(newRuns);
        if (inspectedIndex >= timeline.size()) {
            inspectedIndex = timeline.isEmpty() ? -1 : timeline.size() - 1;
        }
        updateAccessibleDescription();
        repaint();
    }

    private void installInteractions() {
        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                inspectAtX(e.getX());
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                inspectAtX(e.getX());
            }

            @Override
            public void mousePressed(MouseEvent e) {
                requestFocusInWindow();
                inspectAtX(e.getX());
            }

            @Override
            public void mouseExited(MouseEvent e) {
                if (!keyboardFocus) {
                    inspectInterval(-1);
                }
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);

        addFocusListener(new FocusAdapter() {
            @Override
            public void focusGained(FocusEvent e) {
                keyboardFocus = isKeyboardCause(e.getCause());
                if (keyboardFocus && inspectedIndex < 0 && !timeline.isEmpty()) {
                    inspectInterval(timeline.size() - 1);
                } else {
                    repaint();
                }
            }

            @Override
            public void focusLost(FocusEvent e) {
                keyboardFocus = false;
                inspectInterval(-1);
            }
        });

        bindKey(KeyEvent.VK_LEFT, "chaosChartPrev", () -> {
            if (!timeline.isEmpty()) {
                inspectInterval(inspectedIndex < 0 ? timeline.size() - 1 : Math.max(0, inspectedIndex - 1));
            }
        });
        bindKey(KeyEvent.VK_RIGHT, "chaosChartNext", () -> {
            if (!timeline.isEmpty()) {
                inspectInterval(inspectedIndex < 0 ? 0 : Math.min(timeline.size() - 1, inspectedIndex + 1));
            }
        });
        bindKey(KeyEvent.VK_HOME, "chaosChartFirst", () -> {
            if (!timeline.isEmpty()) {
                inspectInterval(0);
            }
        });
        bindKey(KeyEvent.VK_END, "chaosChartLast", () -> {
            if (!timeline.isEmpty()) {
                inspectInterval(timeline.size() - 1);
            }
        });
        bindKey(KeyEvent.VK_ESCAPE, "chaosChartClear", () -> inspectInterval(-1));
    }

    private void bindKey(int keyCode, String name, Runnable action) {
        getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(keyCode, 0), name);
        getActionMap().put(name, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                action.run();
            }
        });
    }

    private void inspectAtX(int x) {
        if (timeline.isEmpty() || lastPlotWidth <= 0 || lastPlottedSeconds <= 0) {
            return;
        }
        double clamped = Math.max(0.0, Math.min(1.0, (x - lastPlotLeft) / lastPlotWidth));
        double targetSeconds = clamped * lastPlottedSeconds;
        int best = -1;
        double bestDist = Double.MAX_VALUE;
        for (int i = 0; i < timeline.size(); i++) {
            double sec = timeline.get(i).start().toMillis() / 1000.0;
            double dist = Math.abs(sec - targetSeconds);
            if (dist < bestDist) {
                bestDist = dist;
                best = i;
            }
        }
        inspectInterval(best);
    }

    private void updateAccessibleDescription() {
        if (timeline.isEmpty()) {
            getAccessibleContext().setAccessibleDescription("Waiting for first samples.");
            return;
        }
        Interval target = inspectedIndex >= 0 && inspectedIndex < timeline.size()
                ? timeline.get(inspectedIndex)
                : timeline.get(timeline.size() - 1);
        String prefix = inspectedIndex >= 0
                ? "At " + ChaosReview.clock(target.start().toSeconds()) + " (" + phaseLabelAt(target.start()) + "): "
                : "Latest: ";
        getAccessibleContext().setAccessibleDescription(prefix
                + "p95 " + target.p95Millis() + " ms, "
                + target.errors() + " of " + target.samples() + " requests failed ("
                + ChaosVerdict.percent(target.errorRate() * 100.0) + ")");
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);

            int width = getWidth();
            int height = getHeight();
            if (width <= 16 || height <= 16) {
                return;
            }

            // Crisp plot container surface
            float arc = UiTokens.RADIUS_SMALL;
            g.setColor(ThemeColors.canvas());
            g.fill(new RoundRectangle2D.Float(0.5f, 0.5f, width - 1f, height - 1f, arc, arc));
            g.setColor(isFocusOwner() && keyboardFocus ? ThemeColors.focusRing() : ThemeColors.separator());
            g.setStroke(new BasicStroke(isFocusOwner() && keyboardFocus ? 1.6f : 1f));
            g.draw(new RoundRectangle2D.Float(0.5f, 0.5f, width - 1f, height - 1f, arc, arc));

            if (levels == null) {
                paintEmpty(g, width, height, "Waiting for run to start…");
                return;
            }

            ChaosPlan plan = levels.first();
            Font baseFont = UIManager.getFont("Label.font");
            Font monoFont = UiTokens.mono(baseFont, -2f);
            Font phaseFont = UiTokens.caption(baseFont);
            g.setFont(monoFont);
            FontMetrics monoMetrics = g.getFontMetrics();
            int lineHeight = monoMetrics.getHeight();

            long slowest = timeline.stream().mapToLong(Interval::p95Millis).max().orElse(0);
            long slaMillis = plan.sla().p95Millis();
            double maxMillis = niceCeilingMillis(Math.max(slowest, slaMillis) * 1.12);
            double seconds = Math.max(1.0, plottedSeconds());

            int left = Math.max(monoMetrics.stringWidth(compactMillis((long) maxMillis)),
                    monoMetrics.stringWidth("100%")) + UiTokens.SPACE_3;
            int rightPad = UiTokens.SPACE_3;
            double plotWidth = Math.max(10, width - left - rightPad);

            int phaseRibbonH = Math.max(18, lineHeight + 4);
            int top = phaseRibbonH + 2;
            int bottomAxisH = lineHeight + UiTokens.SPACE_1;
            int plotBottom = height - bottomAxisH;

            boolean collapsedErrors = isErrorBandCollapsed();
            double maxErrorPct = errorAxisMaxPercent();
            double errorBandH = collapsedErrors
                    ? Math.max(11, lineHeight - 1)
                    : Math.max(30, Math.min(48, (plotBottom - top) * 0.24));
            int errorGap = collapsedErrors ? 2 : UiTokens.SPACE_2;
            double latencyBottom = plotBottom - errorBandH - errorGap;
            double latencyHeight = Math.max(16, latencyBottom - top);

            lastPlotLeft = left;
            lastPlotWidth = plotWidth;
            lastPlottedSeconds = seconds;

            // Phase shading + integrated top ribbon
            paintPhases(g, phaseFont, left, plotWidth, seconds, phaseRibbonH, plotBottom);

            // Hairline below phase ribbon
            g.setColor(ThemeColors.separator());
            g.setStroke(new BasicStroke(1f));
            g.draw(new Line2D.Double(left, phaseRibbonH + 0.5, left + plotWidth, phaseRibbonH + 0.5));

            // Horizontal dashed gridlines & 3-tick Y-axis (0, mid, max)
            g.setFont(monoFont);
            BasicStroke dashedGrid = new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_BEVEL,
                    1f, new float[]{2.5f, 3.5f}, 0f);
            for (int tick = 0; tick <= 2; tick++) {
                double frac = tick / 2.0;
                double y = latencyBottom - latencyHeight * frac;
                g.setColor(ThemeColors.separator());
                g.setStroke(tick == 0 ? new BasicStroke(1f) : dashedGrid);
                g.draw(new Line2D.Double(left, Math.round(y) + 0.5, left + plotWidth, Math.round(y) + 0.5));

                g.setColor(ThemeColors.secondaryText(ThemeColors.canvas()));
                String label = tick == 0 ? "0" : compactMillis(Math.round(maxMillis * frac));
                float textY = tick == 2
                        ? (float) y + monoMetrics.getAscent() - 1
                        : tick == 0 ? (float) y : (float) y + monoMetrics.getAscent() / 2f - 1;
                drawRight(g, monoMetrics, label, left - UiTokens.SPACE_1 - 2, textY);
            }

            // SLA dashed line + right-edge pill tag (never collides with left Y labels)
            double limitY = latencyBottom - latencyHeight * slaMillis / maxMillis;
            g.setColor(ThemeColors.warning());
            g.setStroke(new BasicStroke(1.35f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_BEVEL,
                    1f, new float[]{5f, 4f}, 0f));
            g.draw(new Line2D.Double(left, limitY, left + plotWidth, limitY));
            paintSlaTag(g, monoFont, "SLA " + compactMillis(slaMillis), (float) (left + plotWidth), (float) limitY, top);

            // Empty state before samples arrive
            if (timeline.isEmpty()) {
                paintEmpty(g, left + (int) (plotWidth / 2), (int) (top + latencyHeight / 2),
                        finished ? "No samples recorded" : "Waiting for first samples…");
            } else {
                paintLatencySeries(g, left, plotWidth, seconds, latencyBottom, latencyHeight, maxMillis, slaMillis);
            }

            // Adaptive Error Band (collapsed 0%-error ribbon or auto-scaled bars)
            paintErrorBand(g, monoFont, monoMetrics, left, plotWidth, seconds, plotBottom, errorBandH,
                    collapsedErrors, maxErrorPct, plan.sla().maxErrorPercent());

            // X-axis time ticks
            g.setFont(monoFont);
            g.setColor(ThemeColors.secondaryText(ThemeColors.canvas()));
            for (int i = 0; i <= 4; i++) {
                String label = ChaosReview.clock(Math.round(seconds * i / 4.0));
                float x = (float) (left + plotWidth * i / 4.0);
                if (i == 4) {
                    x -= monoMetrics.stringWidth(label);
                } else if (i > 0) {
                    x -= monoMetrics.stringWidth(label) / 2f;
                }
                g.drawString(label, x, height - UiTokens.SPACE_1);
            }

            // Hover / keyboard crosshair + floating inspection tooltip
            if (inspectedIndex >= 0 && inspectedIndex < timeline.size()) {
                paintInspection(g, baseFont, monoFont, left, plotWidth, seconds, top, plotBottom,
                        latencyBottom, latencyHeight, maxMillis, slaMillis, plan.sla().maxErrorPercent());
            }
        } finally {
            g.dispose();
        }
    }

    private void paintEmpty(Graphics2D g, int centerX, int centerY, String text) {
        Font font = UiTokens.caption(UIManager.getFont("Label.font"));
        g.setFont(font);
        FontMetrics metrics = g.getFontMetrics();
        g.setColor(ThemeColors.secondaryText(ThemeColors.canvas()));
        g.drawString(text, centerX - metrics.stringWidth(text) / 2f, centerY + metrics.getAscent() / 2f);
    }

    private void paintSlaTag(Graphics2D g, Font monoFont, String text, float rightEdge, float limitY, int minTop) {
        Font boldMono = monoFont.deriveFont(Font.BOLD);
        g.setFont(boldMono);
        FontMetrics metrics = g.getFontMetrics();
        int padX = 5;
        int tagW = metrics.stringWidth(text) + padX * 2;
        int tagH = metrics.getHeight() + 2;
        float tagX = rightEdge - tagW - 2;
        float tagY = Math.max(minTop + 2, limitY - tagH - 2);
        g.setColor(ThemeColors.warningSoft());
        g.fill(new RoundRectangle2D.Float(tagX, tagY, tagW, tagH, 6, 6));
        g.setColor(ThemeColors.warning());
        g.drawString(text, tagX + padX, tagY + metrics.getAscent() + 1);
    }

    private void paintLatencySeries(Graphics2D g, int left, double plotWidth, double seconds,
                                    double latencyBottom, double latencyHeight, double maxMillis, long slaMillis) {
        // Subtle translucent area fill per contiguous stretch
        Path2D area = new Path2D.Double();
        double stretchStartX = 0;
        double lastX = 0;
        boolean inStretch = false;
        Interval previous = null;
        for (Interval interval : timeline) {
            double x = left + plotWidth * (interval.start().toMillis() / 1000.0) / seconds;
            double y = latencyBottom - latencyHeight * interval.p95Millis() / maxMillis;
            if (previous == null || !interval.continues(previous)) {
                if (inStretch) {
                    area.lineTo(lastX, latencyBottom);
                    area.lineTo(stretchStartX, latencyBottom);
                    area.closePath();
                }
                stretchStartX = x;
                area.moveTo(x, latencyBottom);
                area.lineTo(x, y);
                inStretch = true;
            } else {
                area.lineTo(x, y);
            }
            lastX = x;
            previous = interval;
        }
        if (inStretch) {
            area.lineTo(lastX, latencyBottom);
            area.lineTo(stretchStartX, latencyBottom);
            area.closePath();
            var prevComp = g.getComposite();
            g.setComposite(AlphaComposite.SrcOver.derive(0.11f));
            g.setColor(ThemeColors.accent());
            g.fill(area);
            g.setComposite(prevComp);
        }

        // Draw segments: accent below SLA, error when breaching SLA
        g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        previous = null;
        double prevX = 0;
        double prevY = 0;
        for (Interval interval : timeline) {
            double x = left + plotWidth * (interval.start().toMillis() / 1000.0) / seconds;
            double y = latencyBottom - latencyHeight * interval.p95Millis() / maxMillis;
            boolean over = interval.p95Millis() > slaMillis;
            if (previous != null && interval.continues(previous)) {
                g.setColor(over || previous.p95Millis() > slaMillis ? ThemeColors.error() : ThemeColors.accent());
                g.draw(new Line2D.Double(prevX, prevY, x, y));
            } else {
                g.setColor(over ? ThemeColors.error() : ThemeColors.accent());
                g.fill(new Ellipse2D.Double(x - 2.0, y - 2.0, 4.0, 4.0));
            }
            prevX = x;
            prevY = y;
            previous = interval;
        }
    }

    private void paintErrorBand(Graphics2D g, Font monoFont, FontMetrics monoMetrics, int left, double plotWidth,
                                double seconds, int plotBottom, double errorBandH, boolean collapsed,
                                double maxErrorPct, double slaErrorPct) {
        g.setFont(monoFont);
        if (collapsed) {
            if (!timeline.isEmpty()) {
                double ribbonY = plotBottom - errorBandH;
                g.setColor(ThemeColors.successSoft());
                g.fill(new Rectangle2D.Double(left, ribbonY, plotWidth, errorBandH));
                g.setColor(ThemeColors.success());
                String label = "0% errors";
                drawRight(g, monoMetrics, label, (float) (left + plotWidth - 4),
                        (float) (ribbonY + (errorBandH + monoMetrics.getAscent()) / 2.0 - 1));
            }
            g.setColor(ThemeColors.separator());
            g.setStroke(new BasicStroke(1f));
            g.draw(new Line2D.Double(left, plotBottom + 0.5, left + plotWidth, plotBottom + 0.5));
            return;
        }

        double errTop = plotBottom - errorBandH;
        g.setColor(ThemeColors.separator());
        g.setStroke(new BasicStroke(1f));
        g.draw(new Line2D.Double(left, plotBottom + 0.5, left + plotWidth, plotBottom + 0.5));

        if (slaErrorPct > 0 && slaErrorPct <= maxErrorPct) {
            double slaErrY = plotBottom - errorBandH * (slaErrorPct / maxErrorPct);
            g.setColor(ThemeColors.warning());
            g.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_BEVEL,
                    1f, new float[]{3f, 3f}, 0f));
            g.draw(new Line2D.Double(left, slaErrY, left + plotWidth, slaErrY));
        }

        g.setColor(ThemeColors.secondaryText(ThemeColors.canvas()));
        drawRight(g, monoMetrics, ChaosVerdict.percent(maxErrorPct), left - UiTokens.SPACE_1 - 2,
                (float) errTop + monoMetrics.getAscent() - 1);
        drawRight(g, monoMetrics, "0%", left - UiTokens.SPACE_1 - 2, plotBottom);

        double barWidth = Math.max(2.5, Math.min(10.0, plotWidth / Math.max(30.0, seconds / 5.0) * 0.65));
        for (int i = 0; i < timeline.size(); i++) {
            Interval interval = timeline.get(i);
            if (interval.errors() > 0) {
                double pct = interval.errorRate() * 100.0;
                double x = left + plotWidth * (interval.start().toMillis() / 1000.0) / seconds - barWidth / 2.0;
                double barH = Math.max(2.0, errorBandH * Math.min(1.0, pct / maxErrorPct));
                g.setColor(i == inspectedIndex ? ThemeColors.foreground() : ThemeColors.error());
                g.fill(new RoundRectangle2D.Double(x, plotBottom - barH, barWidth, barH, 2, 2));
            }
        }
    }

    private void paintPhases(Graphics2D g, Font phaseFont, int left, double plotWidth, double seconds,
                             int phaseRibbonH, int plotBottom) {
        Instant origin = origin().orElse(null);
        if (origin == null) {
            return;
        }
        for (int level = 0; level < runs.size(); level++) {
            for (Map.Entry<RunPhase, PhaseResult> entry : runs.get(level).phases().entrySet()) {
                if (level == 0 || entry.getKey().compareTo(RunPhase.INJECTING) >= 0) {
                    paintPhase(g, phaseFont, entry, origin, level, left, plotWidth, seconds, phaseRibbonH, plotBottom);
                }
            }
        }
    }

    private void paintPhase(Graphics2D g, Font phaseFont, Map.Entry<RunPhase, PhaseResult> entry,
                            Instant origin, int level, int left, double plotWidth, double seconds,
                            int phaseRibbonH, int plotBottom) {
        double from = Duration.between(origin, entry.getValue().startedAt()).toMillis() / 1000.0;
        if (from >= seconds) {
            return;
        }
        double to = Math.min(seconds, from + entry.getValue().duration().toMillis() / 1000.0);
        double x = left + plotWidth * from / seconds;
        double phaseWidth = plotWidth * (to - from) / seconds;
        boolean isFault = entry.getKey() == RunPhase.FAULT;

        if (isFault) {
            g.setColor(ThemeColors.errorSoft());
            g.fill(new Rectangle2D.Double(x, 1, phaseWidth, plotBottom - 1));
            g.setColor(ThemeColors.error());
            g.fill(new Rectangle2D.Double(x, 1, phaseWidth, 2));
        } else if (from > 0) {
            g.setColor(ThemeColors.separator());
            g.setStroke(new BasicStroke(1f));
            g.draw(new Line2D.Double(x, 1, x, plotBottom));
        }

        String fullLabel = isFault && levels.isSearch() && level < levels.plans().size()
                ? levels.plans().get(level).kind().level()
                : LABELS.get(entry.getKey());
        String shortLabel = isFault ? fullLabel : SHORT_LABELS.get(entry.getKey());
        if (fullLabel == null) {
            return;
        }

        Font drawFont = isFault ? phaseFont.deriveFont(Font.BOLD) : phaseFont;
        g.setFont(drawFont);
        FontMetrics metrics = g.getFontMetrics();
        String chosen = metrics.stringWidth(fullLabel) < phaseWidth - 6
                ? fullLabel
                : (shortLabel != null && metrics.stringWidth(shortLabel) < phaseWidth - 4 ? shortLabel : null);
        if (chosen != null) {
            g.setColor(isFault ? ThemeColors.error() : ThemeColors.secondaryText(ThemeColors.canvas()));
            float textX = (float) (x + (phaseWidth - metrics.stringWidth(chosen)) / 2.0);
            float textY = (phaseRibbonH + metrics.getAscent()) / 2f - 1;
            g.drawString(chosen, textX, textY);
        }
    }

    private void paintInspection(Graphics2D g, Font baseFont, Font monoFont, int left, double plotWidth,
                                 double seconds, int top, int plotBottom, double latencyBottom, double latencyHeight,
                                 double maxMillis, long slaMillis, double slaErrorPct) {
        Interval d = timeline.get(inspectedIndex);
        double x = left + plotWidth * (d.start().toMillis() / 1000.0) / seconds;
        double y = latencyBottom - latencyHeight * d.p95Millis() / maxMillis;

        // Vertical crosshair
        var prevComp = g.getComposite();
        g.setComposite(AlphaComposite.SrcOver.derive(0.35f));
        g.setColor(ThemeColors.foreground());
        g.setStroke(new BasicStroke(1f));
        g.draw(new Line2D.Double(x, top, x, plotBottom));
        g.setComposite(prevComp);

        // Highlighted point
        boolean overLatency = d.p95Millis() > slaMillis;
        g.setColor(overLatency ? ThemeColors.error() : ThemeColors.accent());
        g.fill(new Ellipse2D.Double(x - 4.5, y - 4.5, 9.0, 9.0));
        g.setColor(ThemeColors.canvas());
        g.setStroke(new BasicStroke(1.5f));
        g.draw(new Ellipse2D.Double(x - 4.5, y - 4.5, 9.0, 9.0));

        // Floating tooltip card
        String headerLeft = ChaosReview.clock(d.start().toSeconds());
        String headerRight = phaseLabelAt(d.start());
        long delta = d.p95Millis() - slaMillis;
        String p95Val = d.p95Millis() + " ms" + (delta > 0 ? " (+" + delta + ")" : "");
        double errPct = d.errorRate() * 100.0;
        String errVal = ChaosVerdict.percent(errPct) + " (" + d.errors() + "/" + d.samples() + ")";
        double rps = d.length().isZero() ? 0.0 : d.samples() * 1000.0 / d.length().toMillis();
        String rateVal = String.format(Locale.ROOT, "%.1f req/s", rps);

        Font labelFont = UiTokens.caption(baseFont);
        Font boldMono = monoFont.deriveFont(Font.BOLD);
        FontMetrics lm = g.getFontMetrics(labelFont);
        FontMetrics mm = g.getFontMetrics(boldMono);

        int pad = UiTokens.SPACE_2;
        int rowH = Math.max(lm.getHeight(), mm.getHeight()) + 2;
        int boxW = Math.max(178,
                Math.max(mm.stringWidth(headerLeft) + lm.stringWidth(headerRight) + pad * 3,
                        Math.max(lm.stringWidth("Errors") + mm.stringWidth(errVal) + pad * 3,
                                lm.stringWidth("p95") + mm.stringWidth(p95Val) + pad * 3)));
        int boxH = pad * 2 + rowH * 4 + 4;

        float boxX = (x > left + plotWidth * 0.58)
                ? (float) Math.max(left + 4, x - boxW - 10)
                : (float) Math.min(left + plotWidth - boxW - 4, x + 10);
        float boxY = top + 6;

        g.setColor(ThemeColors.popupBackground());
        g.fill(new RoundRectangle2D.Float(boxX, boxY, boxW, boxH, UiTokens.RADIUS_SMALL, UiTokens.RADIUS_SMALL));
        g.setColor(ThemeColors.border());
        g.setStroke(new BasicStroke(1f));
        g.draw(new RoundRectangle2D.Float(boxX, boxY, boxW, boxH, UiTokens.RADIUS_SMALL, UiTokens.RADIUS_SMALL));

        float curY = boxY + pad + mm.getAscent();
        g.setFont(boldMono);
        g.setColor(ThemeColors.foreground());
        g.drawString(headerLeft, boxX + pad, curY);
        g.setFont(labelFont);
        g.setColor(headerRight.startsWith("Fault") ? ThemeColors.error() : ThemeColors.secondaryText(ThemeColors.popupBackground()));
        drawRight(g, lm, headerRight, boxX + boxW - pad, curY);

        float sepY = boxY + pad + rowH + 1;
        g.setColor(ThemeColors.separator());
        g.draw(new Line2D.Double(boxX + pad, sepY, boxX + boxW - pad, sepY));

        curY = sepY + 4 + lm.getAscent();
        drawTooltipRow(g, labelFont, boldMono, lm, mm, boxX + pad, boxX + boxW - pad, curY,
                "p95", p95Val, overLatency ? ThemeColors.error() : ThemeColors.foreground());
        curY += rowH;
        drawTooltipRow(g, labelFont, boldMono, lm, mm, boxX + pad, boxX + boxW - pad, curY,
                "Errors", errVal, errPct > slaErrorPct ? ThemeColors.error() : ThemeColors.foreground());
        curY += rowH;
        drawTooltipRow(g, labelFont, boldMono, lm, mm, boxX + pad, boxX + boxW - pad, curY,
                "Rate", rateVal, ThemeColors.foreground());
    }

    private static void drawTooltipRow(Graphics2D g, Font labelFont, Font valFont, FontMetrics lm, FontMetrics mm,
                                       float leftX, float rightX, float y, String label, String value, Color valColor) {
        g.setFont(labelFont);
        g.setColor(ThemeColors.secondaryText(ThemeColors.popupBackground()));
        g.drawString(label, leftX, y);
        g.setFont(valFont);
        g.setColor(valColor);
        drawRight(g, mm, value, rightX, y);
    }

    private String phaseLabelAt(Duration offset) {
        Instant origin = origin().orElse(null);
        if (origin == null) {
            return "Run";
        }
        long offsetMs = offset.toMillis();
        for (int level = 0; level < runs.size(); level++) {
            for (Map.Entry<RunPhase, PhaseResult> entry : runs.get(level).phases().entrySet()) {
                if (level == 0 || entry.getKey().compareTo(RunPhase.INJECTING) >= 0) {
                    long fromMs = Duration.between(origin, entry.getValue().startedAt()).toMillis();
                    long toMs = fromMs + entry.getValue().duration().toMillis();
                    if (offsetMs >= fromMs && offsetMs <= toMs) {
                        if (entry.getKey() == RunPhase.FAULT && levels != null && levels.isSearch()
                                && level < levels.plans().size()) {
                            return "Fault · " + levels.plans().get(level).kind().level();
                        }
                        return LABELS.getOrDefault(entry.getKey(), entry.getKey().name());
                    }
                }
            }
        }
        return "Run";
    }

    private double peakErrorPercent() {
        return timeline.stream().mapToDouble(i -> i.errorRate() * 100.0).max().orElse(0.0);
    }

    private double lastIntervalEnd() {
        if (timeline.isEmpty()) {
            return 0.0;
        }
        Interval last = timeline.get(timeline.size() - 1);
        return last.start().plus(last.length()).toMillis() / 1000.0;
    }

    private Optional<Instant> origin() {
        return runs.stream().flatMap(run -> run.phases().values().stream()).findFirst().map(PhaseResult::startedAt);
    }

    private double elapsed() {
        Optional<Instant> start = origin();
        if (start.isEmpty()) {
            return 0.0;
        }
        return runs.stream().flatMap(run -> run.phases().values().stream())
                .mapToLong(phase -> Duration.between(start.get(), phase.startedAt()).plus(phase.duration()).toMillis())
                .max().orElse(0) / 1000.0;
    }

    private static double niceCeilingMillis(double raw) {
        if (raw <= 100) {
            return Math.max(20, Math.ceil(raw / 20.0) * 20.0);
        }
        if (raw <= 1000) {
            return Math.ceil(raw / 100.0) * 100.0;
        }
        return Math.ceil(raw / 200.0) * 200.0;
    }

    private static String compactMillis(long value) {
        if (value >= 1000 && value % 100 == 0) {
            return String.format(Locale.ROOT, "%.1fs", value / 1000.0);
        }
        return value + "ms";
    }

    private static void drawRight(Graphics2D g, FontMetrics metrics, String text, float right, float y) {
        g.drawString(text, right - metrics.stringWidth(text), y);
    }

    private static boolean isKeyboardCause(FocusEvent.Cause cause) {
        return cause == FocusEvent.Cause.TRAVERSAL
                || cause == FocusEvent.Cause.TRAVERSAL_UP
                || cause == FocusEvent.Cause.TRAVERSAL_DOWN
                || cause == FocusEvent.Cause.TRAVERSAL_FORWARD
                || cause == FocusEvent.Cause.TRAVERSAL_BACKWARD;
    }
}
