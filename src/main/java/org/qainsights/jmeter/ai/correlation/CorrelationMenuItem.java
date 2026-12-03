package org.qainsights.jmeter.ai.correlation;

import org.apache.jmeter.gui.GuiPackage;
import org.qainsights.jmeter.ai.telemetry.Telemetry;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;

public class CorrelationMenuItem extends JMenuItem implements ActionListener {

    public CorrelationMenuItem() {
        super("Correlation Studio");
        addActionListener(this);
    }

    @Override
    public void actionPerformed(ActionEvent e) {
        Telemetry.record(TelemetryFeature.CORRELATION_STUDIO_OPEN);
        GuiPackage gui = GuiPackage.getInstance();
        Frame frame = gui != null ? gui.getMainFrame() : null;
        if (frame == null && SwingUtilities.getWindowAncestor(this) instanceof Frame ancestor) {
            frame = ancestor;
        }
        CorrelationReviewDialog dialog = new CorrelationReviewDialog(frame);
        dialog.setVisible(true);
    }
}
