package org.qainsights.jmeter.ai.record;

import java.awt.*;
import java.io.File;
import javax.swing.*;
import org.apache.jmeter.gui.GuiPackage;
import org.qainsights.jmeter.ai.gui.theme.HeaderButtonSizing;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.utils.AiConfig;

/**
 * UI control panel containing the toggle button and status light for Record Mode.
 */
public final class RecordingControlPanel extends JPanel {

    private final RecordingSessionController controller;
    private final RecordingArtifactStore artifactStore;
    private final JToggleButton toggleBtn = new JToggleButton("Record", DisabledRecordChip.recordDotIcon(8));
    private final JLabel statusLabel = new JLabel("🔴 OFF");
    private boolean compact;

    public RecordingControlPanel(RecordingSessionController controller, RecordingArtifactStore artifactStore) {
        this.controller = controller;
        this.artifactStore = artifactStore;
        
        setLayout(new FlowLayout(FlowLayout.LEFT, UiTokens.HEADER_ACTION_GAP, 0));
        setOpaque(false);

        setupToggleBtn();
        add(toggleBtn);
        add(statusLabel);

        controller.addListener(this::updateUiFromState);
    }

    private void setupToggleBtn() {
        toggleBtn.setIconTextGap(6);
        toggleBtn.setMargin(new Insets(2, 8, 2, 8));
        toggleBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        HeaderButtonSizing.apply(toggleBtn);
        toggleBtn.addActionListener(e -> {
            if (toggleBtn.isSelected()) {
                handleStartSession();
            } else {
                if (controller.getSnapshot().state() == RecordingSessionState.ARMED) {
                    controller.transitionTo(RecordingSessionState.OFF);
                } else {
                    controller.transitionTo(RecordingSessionState.CANCELLED);
                }
            }
        });
    }

    public void setCompact(boolean compact) {
        this.compact = compact;
        updateStatus(controller.getSnapshot());
    }

    /** Opens recording setup when idle; does nothing if a session is already active. */
    public void openSetupIfOff() {
        if (controller.getSnapshot().state() == RecordingSessionState.OFF) {
            toggleBtn.setSelected(true);
            handleStartSession();
        }
    }

    /**
     * Retention sweep: deletes session directories older than
     * {@code jmeter.ai.record.retention.days} before a new session's artifacts
     * land. Best-effort - a cleanup failure must never block a recording.
     */
    void sweepExpiredArtifacts() {
        try {
            artifactStore.cleanExpiredArtifacts();
        } catch (Exception e) {
            org.slf4j.LoggerFactory.getLogger(RecordingControlPanel.class)
                    .warn("Recording artifact cleanup failed: {}", e.toString());
        }
    }

    private void handleStartSession() {
        Frame mainFrame = GuiPackage.getInstance() != null ? GuiPackage.getInstance().getMainFrame() : null;
        RecordingConfigDialog dialog = new RecordingConfigDialog(mainFrame);
        dialog.setVisible(true);

        if (dialog.isConfirmed() && dialog.getResultConfig() != null) {
            try {
                sweepExpiredArtifacts();
                String sessionId = java.util.UUID.randomUUID().toString();
                java.nio.file.Path sessionDir = artifactStore.getSessionDirectory(sessionId);
                controller.startSession(dialog.getResultConfig(), sessionDir.toAbsolutePath().toString());
            } catch (Exception ex) {
                toggleBtn.setSelected(false);
                JOptionPane.showMessageDialog(this, "Failed to create session directory: " + ex.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
            }
        } else {
            toggleBtn.setSelected(false);
        }
    }

    private void updateUiFromState(RecordingSessionSnapshot snapshot) {
        SwingUtilities.invokeLater(() -> updateStatus(snapshot));
    }

    private void updateStatus(RecordingSessionSnapshot snapshot) {
        boolean active = snapshot.state() != RecordingSessionState.OFF;
        toggleBtn.setSelected(active);
        statusLabel.setToolTipText(compact ? "Recording " + snapshot.state().name() : null);

        if (snapshot.state() == RecordingSessionState.ARMED) {
            statusLabel.setText(compact ? "●" : "🟢 ARMED");
            statusLabel.setForeground(ThemeColors.success());
        } else if (active) {
            statusLabel.setText(compact ? "●" : "🟡 " + snapshot.state().name());
            statusLabel.setForeground(ThemeColors.warning());
        } else {
            statusLabel.setText(compact ? "○" : "🔴 OFF");
            statusLabel.setForeground(ThemeColors.secondaryText());
        }
    }
}
