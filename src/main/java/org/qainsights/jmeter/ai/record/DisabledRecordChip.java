package org.qainsights.jmeter.ai.record;

import java.awt.Component;
import java.awt.Cursor;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.RenderingHints;
import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.JOptionPane;
import javax.swing.JToggleButton;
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
            "Record browser flows into a JMeter test plan. Set jmeter.ai.record.enabled=true in user.properties and restart JMeter.";

    private DisabledRecordChip() {
    }

    /** A discovery Record toggle styled with normal contrast and a red dot icon. */
    public static JComponent create() {
        JToggleButton button = new JToggleButton("Record", recordDotIcon(8));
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

    /** Crisp anti-aliased red dot icon used on the Record button. */
    public static Icon recordDotIcon(int size) {
        return new Icon() {
            @Override
            public void paintIcon(Component c, Graphics g, int x, int y) {
                Graphics2D g2 = (Graphics2D) g.create();
                try {
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g2.setColor(ThemeColors.error());
                    g2.fillOval(x, y, size, size);
                } finally {
                    g2.dispose();
                }
            }

            @Override
            public int getIconWidth() {
                return size;
            }

            @Override
            public int getIconHeight() {
                return size;
            }
        };
    }
}
