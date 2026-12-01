package org.qainsights.jmeter.ai.gui;

import javax.swing.Icon;
import org.qainsights.jmeter.ai.gui.theme.HeaderButtonSizing;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.telemetry.Telemetry;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;

/** Compact header action for opening the Feather Wand changelog. */
class WhatsNewButton extends QuietButton {

    WhatsNewButton() {
        super("");
        Icon changelog = BrandLogo.actionIcon("changelog", 16);
        if (changelog == null) {
            setText("New");
            compact();
            HeaderButtonSizing.apply(this);
        } else {
            setIcon(changelog);
            iconOnly(UiTokens.HEADER_CONTROL_HEIGHT);
        }
        addActionListener(event -> Telemetry.record(TelemetryFeature.WHATS_NEW_CLICK));
        setToolTipText("What's new in Feather Wand");
        getAccessibleContext().setAccessibleName("What's new in Feather Wand");
    }

    void applyTheme() {
        if (getText() == null || getText().isEmpty()) {
            setIcon(BrandLogo.actionIcon("changelog", 16));
        }
    }
}
