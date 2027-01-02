package org.qainsights.jmeter.ai.gui;

import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.Objects;

import javax.swing.ImageIcon;
import javax.swing.JMenuItem;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class WorkloadDesignerMenuItem extends JMenuItem implements ActionListener {
    private static final Logger log = LoggerFactory.getLogger(WorkloadDesignerMenuItem.class);

    public WorkloadDesignerMenuItem() {
        super("Workload Designer...", getLoadIcon(16));
        addActionListener(this);
    }

    public static ImageIcon getLoadIcon(int size) {
        String path = String.format(
                "/org/qainsights/jmeter/ai/featherwand-load-%dx%d.png", size, size);
        return new ImageIcon(Objects.requireNonNull(
                WorkloadDesignerMenuItem.class.getResource(path), "Missing workload icon: " + path));
    }

    @Override
    public void actionPerformed(ActionEvent event) {
        try {
            WorkloadDesignerLauncher.open();
        } catch (RuntimeException e) {
            log.error("Could not open Workload Designer", e);
        }
    }
}
