package org.qainsights.jmeter.ai.gui;

import org.qainsights.jmeter.ai.gui.ds.DsCard;

/**
 * Package-private section container backed by {@link DsCard} ({@link DsCard.Variant#FLAT})
 * so existing callers in {@code org.qainsights.jmeter.ai.gui} share the unified
 * design-system typography, spacing, and live theme refresh.
 */
final class SectionCard extends DsCard {

    SectionCard(String title) {
        this(title, null);
    }

    SectionCard(String title, String caption) {
        super(Variant.FLAT, title, caption);
    }

    void refreshFonts() {
        refreshTheme();
    }
}
