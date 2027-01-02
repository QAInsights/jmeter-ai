package org.qainsights.jmeter.ai.gui;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javax.swing.UIManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.chaos.ChaosFault;
import org.qainsights.jmeter.ai.chaos.ChaosLevels;
import org.qainsights.jmeter.ai.chaos.ChaosPlan;
import org.qainsights.jmeter.ai.chaos.ChaosPreset;
import org.qainsights.jmeter.ai.chaos.ChaosSla;
import org.qainsights.jmeter.ai.chaos.ChaosTarget;
import org.qainsights.jmeter.ai.smoke.RunPhase;
import org.qainsights.jmeter.ai.smoke.RunPhases.Interval;
import org.qainsights.jmeter.ai.smoke.RunPhasesSnapshot;
import org.qainsights.jmeter.ai.smoke.RunPhasesSnapshot.PhaseResult;
import org.qainsights.jmeter.ai.smoke.RunPhasesSnapshot.Stats;
import static org.junit.jupiter.api.Assertions.*;

class ChaosChartTest {

    private final Color origPanel = UIManager.getColor("Panel.background");
    private final Color origPane = UIManager.getColor("TextPane.background");
    private final Color origFg = UIManager.getColor("Label.foreground");

    @AfterEach
    void restoreLaf() {
        UIManager.put("Panel.background", origPanel);
        UIManager.put("TextPane.background", origPane);
        UIManager.put("Label.foreground", origFg);
    }

    private static ChaosLevels sampleLevels() {
        ChaosPlan base = new ChaosPlan(
                "staging",
                new ChaosTarget("shop", Map.of("app", "payment"), 1),
                new ChaosFault.NetworkDelay(100),
                new ChaosSla(800, 1.0, ChaosSla.Scope.REQUESTS),
                Duration.ofSeconds(30),
                Duration.ofSeconds(120),
                Duration.ofSeconds(60),
                Duration.ofSeconds(30),
                50.0);
        return ChaosLevels.search(base, ChaosPreset.DELAY, List.of("web"), new ChaosLevels.Range(100, 100, 500));
    }

    private static List<RunPhasesSnapshot> sampleRuns(Instant origin) {
        Stats empty = new Stats(100, 0, 0, 10, 200, Optional.empty());
        return List.of(new RunPhasesSnapshot(Map.of(
                RunPhase.WARM_UP, new PhaseResult(origin, Duration.ofSeconds(30), empty, Map.of(), Map.of(), 0),
                RunPhase.BASELINE, new PhaseResult(origin.plusSeconds(30), Duration.ofSeconds(120), empty, Map.of(), Map.of(), 0),
                RunPhase.FAULT, new PhaseResult(origin.plusSeconds(150), Duration.ofSeconds(40), empty, Map.of(), Map.of(), 0)
        ), false));
    }

    @Test
    void errorBandCollapsesAtZeroErrorsAndAutoScalesWhenErrorsAppear() {
        ChaosChart chart = new ChaosChart();
        ChaosLevels levels = sampleLevels();
        Instant origin = Instant.now();

        List<Interval> clean = List.of(
                new Interval(Duration.ofSeconds(10), Duration.ofSeconds(5), 200, 0, 150),
                new Interval(Duration.ofSeconds(15), Duration.ofSeconds(5), 200, 0, 180));
        chart.show(levels, clean, sampleRuns(origin), false);
        assertTrue(chart.isErrorBandCollapsed());
        assertEquals(0.0, chart.errorAxisMaxPercent(), 0.001);

        List<Interval> withErrors = List.of(
                new Interval(Duration.ofSeconds(10), Duration.ofSeconds(5), 200, 0, 150),
                new Interval(Duration.ofSeconds(15), Duration.ofSeconds(5), 200, 5, 920)); // 2.5% errors
        chart.show(levels, withErrors, sampleRuns(origin), false);
        assertFalse(chart.isErrorBandCollapsed());
        assertEquals(5.0, chart.errorAxisMaxPercent(), 0.001);
    }

    @Test
    void fitLiveShrinksEmptyFutureTailComparedToFullPlan() {
        ChaosChart chart = new ChaosChart();
        ChaosLevels levels = sampleLevels(); // 600s planned total
        Instant origin = Instant.now();
        List<Interval> timeline = List.of(
                new Interval(Duration.ofSeconds(10), Duration.ofSeconds(5), 200, 0, 160),
                new Interval(Duration.ofSeconds(180), Duration.ofSeconds(5), 200, 2, 420));

        chart.show(levels, timeline, sampleRuns(origin), false);
        assertTrue(chart.isFitLive());
        double fitSec = chart.plottedSeconds();
        assertTrue(fitSec < levels.total().toSeconds(),
                "Fit live should trim unused future time: got " + fitSec + " vs " + levels.total().toSeconds());

        chart.setFitLive(false);
        assertEquals(levels.total().toSeconds(), chart.plottedSeconds(), 0.1);

        // Late intervals past planned duration (e.g. due to cluster waits) must never be clipped in Fit live.
        chart.setFitLive(true);
        List<Interval> extended = List.of(
                new Interval(Duration.ofSeconds(10), Duration.ofSeconds(5), 200, 0, 160),
                new Interval(Duration.ofSeconds(635), Duration.ofSeconds(5), 200, 2, 420));
        chart.show(levels, extended, sampleRuns(origin), false);
        assertTrue(chart.plottedSeconds() >= 640.0,
                "Fit live must expand to cover late samples: got " + chart.plottedSeconds());
    }

    @Test
    void inspectingIntervalUpdatesAccessibleDescription() {
        ChaosChart chart = new ChaosChart();
        ChaosLevels levels = sampleLevels();
        Instant origin = Instant.now();
        List<Interval> timeline = List.of(
                new Interval(Duration.ofSeconds(10), Duration.ofSeconds(5), 200, 0, 160),
                new Interval(Duration.ofSeconds(160), Duration.ofSeconds(5), 200, 6, 950));
        chart.show(levels, timeline, sampleRuns(origin), true);

        chart.inspectInterval(1);
        assertEquals(1, chart.inspectedIndex());
        String desc = chart.getAccessibleContext().getAccessibleDescription();
        assertTrue(desc.contains("2:40"));
        assertTrue(desc.contains("950 ms"));
        assertTrue(desc.contains("6 of 200"));
    }

    @Test
    void paintsCleanlyInDarculaAndLightWithInspectionTooltip() {
        ChaosChart chart = new ChaosChart();
        ChaosLevels levels = sampleLevels();
        Instant origin = Instant.now();
        List<Interval> timeline = List.of(
                new Interval(Duration.ofSeconds(10), Duration.ofSeconds(5), 200, 0, 160),
                new Interval(Duration.ofSeconds(15), Duration.ofSeconds(5), 200, 0, 210),
                new Interval(Duration.ofSeconds(160), Duration.ofSeconds(5), 200, 8, 1040));
        chart.show(levels, timeline, sampleRuns(origin), false);
        chart.inspectInterval(2);
        chart.setSize(640, 220);

        // Darcula
        UIManager.put("Panel.background", new Color(0x2B, 0x2B, 0x2B));
        UIManager.put("TextPane.background", new Color(0x2B, 0x2B, 0x2B));
        UIManager.put("Label.foreground", new Color(0xE6, 0xE8, 0xEB));
        paintOffscreen(chart);

        // Light
        UIManager.put("Panel.background", Color.WHITE);
        UIManager.put("TextPane.background", Color.WHITE);
        UIManager.put("Label.foreground", Color.BLACK);
        paintOffscreen(chart);
    }

    private static void paintOffscreen(ChaosChart chart) {
        BufferedImage image = new BufferedImage(chart.getWidth(), chart.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        try {
            chart.paint(g);
        } finally {
            g.dispose();
        }
    }
}
