package org.qainsights.jmeter.ai.gui;

import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;

import javax.swing.JMenuItem;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class WorkloadDesignerMenuItem extends JMenuItem implements ActionListener {
    private static final Logger log = LoggerFactory.getLogger(WorkloadDesignerMenuItem.class);

    public WorkloadDesignerMenuItem() {
        super("Workload Designer...", SettingsIcon.WORKLOAD.small());
        addActionListener(this);
    }

    @Override
    public void actionPerformed(ActionEvent event) {
        try {
            AiMenuItem.runInChat("@load");
        } catch (RuntimeException e) {
            log.error("Could not open Workload Designer", e);
        }
    }
}
