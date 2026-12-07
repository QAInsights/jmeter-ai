package org.qainsights.jmeter.ai.record;

import java.awt.Cursor;
import java.awt.Insets;
import javax.swing.JComponent;
import javax.swing.JOptionPane;
import javax.swing.JToggleButton;
import org.qainsights.jmeter.ai.gui.ActionIcons;
import org.qainsights.jmeter.ai.gui.theme.HeaderButtonSizing;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;

/**
 * Discovery Record control shown when {@code jmeter.ai.record.enabled} is false,
 * styled with normal contrast and a red dot icon so recording reads as a real
 * feature rather than a broken button. Does not start sessions or touch
 * {@link RecordingSessionController}.
 */
public final class DisabledRecordChip {

    public static final String TOOLTIP =
            "Open setup for recording browser flows into a JMeter test plan.";

    private DisabledRecordChip() {
    }

    /** A discovery Record toggle styled with normal contrast and a red dot icon. */
    public static JComponent create() {
        JToggleButton button = new JToggleButton("Record", ActionIcons.statusDot(8, ThemeColors::error));
        button.setSelected(false);
        button.setIconTextGap(6);
        button.setForeground(ThemeColors.foreground());
        button.setMargin(new Insets(2, 8, 2, 8));
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        HeaderButtonSizing.apply(button);
        button.setToolTipText(TOOLTIP);
        button.getAccessibleContext().setAccessibleName("Record browser flow");
        button.addActionListener(e -> {
            button.setSelected(false);
            JOptionPane.showMessageDialog(
                    button,
                    "To enable browser recording, add:\n\n"
                            + "jmeter.ai.record.enabled=true\n\n"
                            + "to your JMeter user.properties and restart JMeter.",
                    "Record Mode",
                    JOptionPane.INFORMATION_MESSAGE);
        });
        return button;
    }

}
