package org.qainsights.jmeter.ai.record;

import java.awt.*;
import java.io.File;
import javax.swing.*;
import org.apache.jmeter.gui.GuiPackage;
import org.qainsights.jmeter.ai.gui.ActionIcons;
import org.qainsights.jmeter.ai.gui.theme.HeaderButtonSizing;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.utils.AiConfig;

/**
 * UI control panel containing the toggle button and status light for Record Mode.
 */
public final class RecordingControlPanel extends JPanel {

    private static final int STATUS_ICON_WIDTH = 8;
    private final RecordingSessionController controller;
    private final RecordingArtifactStore artifactStore;
    private final JToggleButton toggleBtn =
            new JToggleButton("Record", ActionIcons.statusDot(8, ThemeColors::error));
    private final JLabel statusLabel = new JLabel();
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
        updateStatus(controller.getSnapshot());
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
        if (this.compact == compact) {
            return;
        }
        this.compact = compact;
        updateStatus(controller.getSnapshot());
    }

    public int compactPreferredWidth() {
        Insets insets = getInsets();
        return insets.left + insets.right + toggleBtn.getPreferredSize().width
                + STATUS_ICON_WIDTH + 3 * ((FlowLayout) getLayout()).getHgap();
    }

    public int expandedPreferredWidth() {
        String status = statusLabel.getAccessibleContext().getAccessibleName();
        return getPreferredSize().width + (compact && status != null
                ? statusLabel.getFontMetrics(statusLabel.getFont()).stringWidth(status) + statusLabel.getIconTextGap()
                : 0);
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
        String previousStatus = statusLabel.getAccessibleContext().getAccessibleName();
        RecordingSessionState state = snapshot.state();
        toggleBtn.setSelected(state != RecordingSessionState.OFF);
        String status = switch (state) {
            case ARMED -> "Armed";
            case PREFLIGHT -> "Checking setup";
            case PLANNING -> "Planning";
            case EXECUTING -> "Recording";
            case AWAITING_CORRELATION -> "Awaiting correlation";
            case REVIEWING_CORRELATION -> "Reviewing correlation";
            case SAVING -> "Saving";
            case OFF, DONE, FAILED, CANCELLED -> null;
        };
        statusLabel.setVisible(status != null);
        statusLabel.setText(compact ? null : status);
        statusLabel.setToolTipText(compact ? status : null);
        statusLabel.getAccessibleContext().setAccessibleName(status);
        statusLabel.setIcon(status == null ? null : ActionIcons.statusDot(STATUS_ICON_WIDTH,
                state == RecordingSessionState.ARMED ? ThemeColors::success : ThemeColors::warning));
        firePropertyChange("recordingStatus", previousStatus, status);
    }
}
