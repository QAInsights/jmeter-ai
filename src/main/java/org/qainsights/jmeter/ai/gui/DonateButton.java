package org.qainsights.jmeter.ai.gui;

import java.awt.Dimension;
import java.awt.Insets;
import javax.swing.JButton;
import org.qainsights.jmeter.ai.gui.theme.HeaderButtonSizing;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.telemetry.Telemetry;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;

/**
 * The native-chrome Donate action.
 */
class DonateButton extends JButton {

    DonateButton() {
        super("");
        addActionListener(event -> Telemetry.record(TelemetryFeature.DONATE_CLICK));
        setIcon(BrandLogo.actionIcon("coffee", 16));
        if (getIcon() == null) {
            setText("Donate");
            setMargin(new Insets(2, 6, 2, 6));
            HeaderButtonSizing.apply(this);
        } else {
            setMargin(new Insets(0, 0, 0, 0));
            Dimension size = new Dimension(
                    UiTokens.HEADER_CONTROL_HEIGHT, UiTokens.HEADER_CONTROL_HEIGHT);
            setPreferredSize(size);
            setMinimumSize(size);
            setMaximumSize(size);
        }
        setAlignmentY(CENTER_ALIGNMENT);
        setToolTipText("Donate to support Feather Wand");
        getAccessibleContext().setAccessibleName("Donate to support Feather Wand");
    }

    void applyTheme() {
        if (getText() == null || getText().isEmpty()) {
            setIcon(BrandLogo.actionIcon("coffee", 16));
        }
    }

}
