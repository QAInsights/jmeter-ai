package org.qainsights.jmeter.ai.gui;

import javax.swing.Icon;
import org.qainsights.jmeter.ai.gui.theme.HeaderButtonSizing;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.telemetry.Telemetry;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;

/** Compact header action for sharing a public testimonial. */
class TestimonialButton extends QuietButton {

    TestimonialButton() {
        super("");
        Icon feedback = BrandLogo.actionIcon("feedback", 16);
        if (feedback == null) {
            setText("Feedback");
            compact();
            HeaderButtonSizing.apply(this);
        } else {
            setIcon(feedback);
            iconOnly(UiTokens.HEADER_CONTROL_HEIGHT);
        }
        addActionListener(event -> Telemetry.record(TelemetryFeature.TESTIMONIAL_CLICK));
        setToolTipText("Share a testimonial (enter a raffle to win a free 1-year JetBrains license)");
        getAccessibleContext().setAccessibleName("Share a testimonial");
    }

    void applyTheme() {
        if (getText() == null || getText().isEmpty()) {
            setIcon(BrandLogo.actionIcon("feedback", 16));
        }
    }
}
