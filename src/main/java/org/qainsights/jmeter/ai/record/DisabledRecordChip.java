package org.qainsights.jmeter.ai.record;

import javax.swing.JComponent;
import org.qainsights.jmeter.ai.gui.ds.DsToast;

/**
 * Discovery Record control shown when {@code jmeter.ai.record.enabled} is false,
 * styled with normal contrast and the Record icon so recording reads as a
 * feature rather than a broken button. Does not start sessions or touch
 * {@link RecordingSessionController}.
 */
public final class DisabledRecordChip {

    public static final String TOOLTIP =
            "Open setup for recording browser flows into a JMeter test plan.";

    private DisabledRecordChip() {
    }

    /** A discovery Record toggle styled with normal contrast. */
    public static JComponent create() {
        RecordButton button = new RecordButton();
        button.setToolTipText(TOOLTIP);
        button.getAccessibleContext().setAccessibleName("Record browser flow");
        button.addActionListener(e -> {
            button.setSelected(false);
            DsToast.info(button,
                    "To record, set jmeter.ai.record.enabled=true in user.properties and restart JMeter.");
        });
        return button;
    }

}
