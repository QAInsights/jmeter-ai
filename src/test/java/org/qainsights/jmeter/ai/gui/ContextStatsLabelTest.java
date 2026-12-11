package org.qainsights.jmeter.ai.gui;

import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.service.usage.UsageStats;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for {@link ContextStatsLabel}: ring indicator, humanised tooltip
 * headline ("2.9k of 1M tokens used"), estimate marker, and formatting helpers.
 */
class ContextStatsLabelTest {

    private static UsageStats.Snapshot stats(long in, long out, double cost, boolean costKnown, int calls) {
        return new UsageStats.Snapshot(in, out, cost, costKnown, in, calls);
    }

    @Test
    void blankBeforeAnyActivity() {
        ContextStatsLabel label = new ContextStatsLabel();
        label.showStats(12_345, false, 400_000, stats(45_210, 3_122, 0.0412, true, 2));
        label.showStats(0, true, 400_000, stats(0, 0, 0, false, 0));
        assertEquals("", label.getText());
        assertNull(label.getIcon());
        assertNull(label.getToolTipText());
        assertFalse(label.hasStats());
        assertEquals("Context usage", label.getAccessibleContext().getAccessibleName());
    }

    @Test
    void fullRenderingShowsRingAndHumanisedTooltip() {
        ContextStatsLabel label = new ContextStatsLabel();
        label.showStats(12_345, false, 400_000, stats(45_210, 3_122, 0.0412, true, 2));
        assertEquals("3%", label.getText());
        assertNotNull(label.getIcon());
        assertTrue(label.hasStats());
        assertEquals(12_345 / 400_000.0, label.usageRatio(), 1e-9);

        String tip = label.getToolTipText();
        assertTrue(tip.contains("12.3k of 400k tokens used"));
        assertTrue(tip.contains("12,345 / 400,000"));
        assertTrue(tip.contains("45,210 in · 3,122 out"));
        assertTrue(tip.contains("$0.04"));
        assertTrue(tip.contains("Estimated cost (priced responses)"));
        assertFalse(tip.contains("models.dev"));
        assertFalse(tip.contains("estimated"));
    }

    @Test
    void estimateIsMarkedInTooltip() {
        ContextStatsLabel label = new ContextStatsLabel();
        label.showStats(2_900, true, 1_000_000, stats(0, 0, 0, false, 0));
        assertNotNull(label.getIcon());
        assertEquals("<1%", label.getText());
        String tip = label.getToolTipText();
        assertTrue(tip.contains("~2.9k of 1M tokens used"));
        assertTrue(tip.contains("estimated"));
    }

    @Test
    void denominatorHiddenForUnknownModel() {
        ContextStatsLabel label = new ContextStatsLabel();
        label.showStats(800, false, 0, stats(800, 100, 0, false, 1));
        assertNotNull(label.getIcon());
        assertEquals("800", label.getText());
        assertTrue(label.getToolTipText().contains("800 tokens used"));
    }

    @Test
    void costHiddenWhenPricingUnknown() {
        ContextStatsLabel label = new ContextStatsLabel();
        label.showStats(1_000, false, 128_000, stats(1_000, 100, 0, false, 1));
        assertNotNull(label.getIcon());
        assertTrue(label.getToolTipText().contains("1k of 128k tokens used"));
        assertFalse(label.getToolTipText().contains("Estimated cost (priced responses)"));
    }

    @Test
    void tokenAndCostFormatting() {
        assertEquals("999", ContextStatsLabel.formatTokens(999));
        assertEquals("2.5k", ContextStatsLabel.formatTokens(2_500));
        assertEquals("12k", ContextStatsLabel.formatTokens(12_000));
        assertEquals("1.5M", ContextStatsLabel.formatTokens(1_500_000));
        assertEquals("1M", ContextStatsLabel.formatTokens(1_000_000));

        assertEquals("0.04", ContextStatsLabel.formatUsd(0.0412));
        assertEquals("1.25", ContextStatsLabel.formatUsd(1.25));
        assertEquals("0.0042", ContextStatsLabel.formatUsd(0.00421));
        assertEquals("0.005", ContextStatsLabel.formatUsd(0.005));
        assertEquals("0.00", ContextStatsLabel.formatUsd(0));
        assertEquals("0.00", ContextStatsLabel.formatUsd(0.00001));
    }
}
