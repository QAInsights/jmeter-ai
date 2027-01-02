package org.qainsights.jmeter.ai.gui;

import java.awt.Component;
import javax.swing.SwingUtilities;
import org.apache.jmeter.gui.GuiPackage;
import org.qainsights.jmeter.ai.gui.ds.DsMessage;
import org.qainsights.jmeter.ai.load.LoadCommandHandler;
import org.qainsights.jmeter.ai.load.WorkloadApplier;
import org.qainsights.jmeter.ai.load.WorkloadInputs;
import org.qainsights.jmeter.ai.load.WorkloadPlan;
import org.qainsights.jmeter.ai.telemetry.Telemetry;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;

/** Opens the Workload Designer from a menu, header icon or Super Key, without going through the chat. */
final class WorkloadDesignerLauncher {
    private WorkloadDesignerLauncher() {
    }

    static void open() {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(WorkloadDesignerLauncher::open);
            return;
        }
        GuiPackage gui = GuiPackage.getInstance();
        Component owner = gui == null ? null : gui.getMainFrame();
        if (AiMenuItem.isChatWorking()) {
            // An agent run restores its own backup on undo, which would take this workload with it.
            DsMessage.show(owner, "Workload Designer",
                    "Feather Wand is still working in the chat. Open Workload Designer again when it finishes.");
            return;
        }
        Telemetry.record(TelemetryFeature.CMD_LOAD);
        LoadCommandHandler.Preparation preparation = LoadCommandHandler.prepare(
                "@load", LoadCommandHandler.selectedNode(), gui == null ? null : gui.getTreeModel());
        if (preparation.error() != null) {
            DsMessage.show(owner, "Workload Designer", preparation.error());
            return;
        }
        new WorkloadDesignerDialog(preparation, completion -> finished(preparation, completion),
                AiMenuItem.workloadAiCall()).setVisible(true);
    }

    private static void finished(LoadCommandHandler.Preparation preparation,
                                 WorkloadDesignerDialog.Completion completion) {
        if (completion.readOnlyOutcome() != null) {
            AiMenuItem.showWorkloadResult(completion.readOnlyOutcome(), false);
        } else if (completion.cancelled()) {
            Telemetry.record(TelemetryFeature.LOAD_CANCELLED);
        } else {
            recordApplied(preparation, completion);
            // The chat holds the command to run and Undo, as it does for a typed @load.
            AiMenuItem.showWorkloadResult(CommandDispatcher.loadReply(
                    completion.plan(), completion.result(), completion.commandShell()), true);
        }
    }

    /** Counts an applied workload the same way for the chat command and the menu. */
    static void recordApplied(LoadCommandHandler.Preparation preparation,
                              WorkloadDesignerDialog.Completion completion) {
        WorkloadPlan plan = completion.plan();
        WorkloadApplier.ApplyResult result = completion.result();
        Telemetry.record(TelemetryFeature.LOAD_APPLIED);
        switch (plan.shapeConfig().shape()) {
            case ENDURANCE -> Telemetry.record(TelemetryFeature.LOAD_SHAPE_ENDURANCE);
            case STEP -> Telemetry.record(TelemetryFeature.LOAD_SHAPE_STEP);
            case SPIKE -> Telemetry.record(TelemetryFeature.LOAD_SHAPE_SPIKE);
            case STRESS -> Telemetry.record(TelemetryFeature.LOAD_SHAPE_STRESS);
            case CUSTOM -> Telemetry.record(TelemetryFeature.LOAD_SHAPE_CUSTOM);
            case LOAD -> { }
        }
        if (plan.shapeConfig().shape().usesOpenModelThreadGroup()) {
            Telemetry.record(TelemetryFeature.LOAD_OPEN_MODEL_APPLIED);
        }
        if (plan.targetType() == WorkloadInputs.TargetType.USERS) {
            Telemetry.record(TelemetryFeature.LOAD_TARGET_USERS);
        } else if (plan.targetType() == WorkloadInputs.TargetType.MESSAGE_RATE) {
            Telemetry.record(TelemetryFeature.LOAD_TARGET_MESSAGES);
        } else {
            Telemetry.record(TelemetryFeature.LOAD_TARGET_RATE);
        }
        if (plan.agents() > 1) {
            Telemetry.record(TelemetryFeature.LOAD_DISTRIBUTED);
        }
        if (!plan.generatorHosts().isEmpty()) {
            Telemetry.record(TelemetryFeature.LOAD_HOSTS_SET);
        }
        if (plan.generatorVcpus() != null || plan.generatorRamGb() != null) {
            Telemetry.record(TelemetryFeature.LOAD_SPEC_SET);
        }
        if (plan.measuredCapacitySet()) {
            Telemetry.record(TelemetryFeature.LOAD_MEASURED_SET);
        }
        if (preparation.hostsFromProperties()
                && plan.generatorHosts().equals(preparation.generatorHosts())) {
            Telemetry.record(TelemetryFeature.LOAD_HOSTS_FROM_PROPS);
        }
        if (plan.warnings().stream().anyMatch(note -> note.startsWith("JDBC pool \""))) {
            Telemetry.record(TelemetryFeature.LOAD_JDBC_WARNED);
        }
        if (plan.agents() < plan.generatorsNeeded()) {
            Telemetry.record(TelemetryFeature.LOAD_GENERATORS_SHORT);
        }
        if (!plan.warnings().isEmpty() || !result.warnings().isEmpty()) {
            Telemetry.record(TelemetryFeature.LOAD_WARNED);
        }
    }
}
