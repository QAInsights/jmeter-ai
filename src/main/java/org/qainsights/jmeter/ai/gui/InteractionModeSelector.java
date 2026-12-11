package org.qainsights.jmeter.ai.gui;

import java.awt.Container;
import java.awt.Dimension;
import java.awt.FlowLayout;
import javax.swing.AbstractButton;
import javax.swing.JComboBox;
import javax.swing.JPanel;
import javax.swing.ButtonGroup;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButtonMenuItem;
import org.qainsights.jmeter.ai.agent.AgentReviewMode;
import org.qainsights.jmeter.ai.telemetry.Telemetry;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;
import org.qainsights.jmeter.ai.gui.ds.DsButton;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

final class InteractionModeSelector extends JPanel {

    enum Mode {
        CHAT("Chat"),
        AGENT("Agent");

        private final String label;

        Mode(String label) {
            this.label = label;
        }

        String label() {
            return label;
        }
    }

    private final JComboBox<Mode> model = new JComboBox<>(Mode.values());
    private final SegmentedControl<Mode> segmentedControl;
    private final boolean agentAvailable;
    private final DsButton approval = new DsButton("", DsButton.Kind.TONAL).compact().bodyFont();
    private AgentReviewMode override;
    private boolean busy;
    private boolean agentWasSelected;

    InteractionModeSelector(boolean agentAvailable) {
        super(new FlowLayout(FlowLayout.LEFT, UiTokens.SPACE_1, 0));
        this.agentAvailable = agentAvailable;
        setOpaque(false);

        model.setSelectedItem(agentAvailable ? Mode.AGENT : Mode.CHAT);
        segmentedControl = new SegmentedControl<>(
                model, Mode::label, FlowLayout.LEFT, UiTokens.SPACE_2, 2, UiTokens.CONTROL_HEIGHT - 4);
        segmentedControl.setItemToolTipText(Mode.CHAT, "Use plain chat without JMeter tools");
        segmentedControl.setItemToolTipText(Mode.AGENT, agentAvailable
                ? "Allow the AI to use JMeter tools"
                : "Agent mode is turned off. Use Chat to ask about your test plan.");
        segmentedControl.setItemEnabled(Mode.AGENT, agentAvailable);
        chatButton().getAccessibleContext().setAccessibleName("Chat mode");
        agentButton().getAccessibleContext().setAccessibleName("Agent mode");
        chatButton().addActionListener(event -> recordModeSwitch(Mode.CHAT));
        agentButton().addActionListener(event -> recordModeSwitch(Mode.AGENT));

        add(segmentedControl);
        approval.setIcon(ChevronIcons.down(10));
        approval.setHorizontalTextPosition(javax.swing.SwingConstants.LEADING);
        approval.setIconTextGap(UiTokens.SPACE_1);
        add(approval);
        model.addActionListener(event -> refreshApproval());
        approval.addActionListener(event -> showApprovalMenu());
        refreshApproval();
        getAccessibleContext().setAccessibleName("Interaction mode");
        getAccessibleContext().setAccessibleDescription(
                "Choose Chat for conversation or Agent to allow JMeter tools");
        applyTheme();
    }

    boolean isAgentSelected() {
        return model.getSelectedItem() == Mode.AGENT;
    }

    void addModeChangeListener(Runnable listener) {
        model.addActionListener(event -> listener.run());
    }

    private void recordModeSwitch(Mode target) {
        if (model.getSelectedItem() != target) {
            Telemetry.record(target == Mode.CHAT ? TelemetryFeature.MODE_SWITCH_CHAT
                    : TelemetryFeature.MODE_SWITCH_AGENT);
        }
    }

    AgentReviewMode reviewMode() {
        return override == null ? AgentReviewMode.configured() : override;
    }

    void resetReviewMode() {
        override = null;
        refreshApproval();
    }

    void setBusy(boolean busy) {
        this.busy = busy;
        refreshApproval();
    }

    private void refreshApproval() {
        AgentReviewMode mode = reviewMode();
        approval.setText(mode.label());
        approval.setEnabled(isAgentSelected() && !busy);
        approval.setToolTipText(isAgentSelected() ? mode.description() : "Approval modes apply to Agent mode");
        approval.getAccessibleContext().setAccessibleName("Agent approval mode: " + mode.label());
    }

    private void showApprovalMenu() {
        JPopupMenu menu = new JPopupMenu();
        ButtonGroup group = new ButtonGroup();
        for (AgentReviewMode mode : AgentReviewMode.values()) {
            JRadioButtonMenuItem item = new JRadioButtonMenuItem(mode.label(), mode == reviewMode());
            item.setToolTipText(mode.description());
            item.getAccessibleContext().setAccessibleDescription(mode.description());
            group.add(item);
            menu.add(item);
            item.addActionListener(event -> {
                if (mode != reviewMode()) {
                    Telemetry.record(switch (mode) {
                        case REVIEW -> TelemetryFeature.REVIEW_MODE_CHIP_REVIEW;
                        case AUTO_EDITS -> TelemetryFeature.REVIEW_MODE_CHIP_AUTO_EDITS;
                        case FULL_AUTO -> TelemetryFeature.REVIEW_MODE_CHIP_FULL_AUTO;
                    });
                }
                override = mode;
                refreshApproval();
            });
        }
        org.qainsights.jmeter.ai.gui.ds.DsPopup.styleMenu(menu);
        menu.show(approval, 0, approval.getHeight());
    }

    void setModelSupportsAgent(boolean supported) {
        if (!agentAvailable) {
            return;
        }
        if (supported) {
            segmentedControl.setItemEnabled(Mode.AGENT, true);
            segmentedControl.setItemToolTipText(Mode.AGENT, "Allow the AI to use JMeter tools");
            if (agentWasSelected) {
                model.setSelectedItem(Mode.AGENT);
                agentWasSelected = false;
            }
        } else {
            if (isAgentSelected()) {
                agentWasSelected = true;
            }
            model.setSelectedItem(Mode.CHAT);
            segmentedControl.setItemEnabled(Mode.AGENT, false);
            segmentedControl.setItemToolTipText(Mode.AGENT,
                    "Choose a model that supports tools to use Agent mode.");
        }
        applyTheme();
    }

    void selectAgentIfSupported() {
        if (agentAvailable && agentButton().isEnabled()) {
            model.setSelectedItem(Mode.AGENT);
            agentWasSelected = false;
            applyTheme();
        }
    }

    AbstractButton chatButton() {
        return segmentedControl.buttonFor(Mode.CHAT);
    }

    AbstractButton agentButton() {
        return segmentedControl.buttonFor(Mode.AGENT);
    }

    void applyTheme() {
        segmentedControl.refreshTheme();
        refreshApproval();
        repaint();
    }

    @Override
    public Dimension getPreferredSize() {
        Dimension natural = super.getPreferredSize();
        Container optionsStrip = getParent();
        Container actionRow = optionsStrip == null ? null : optionsStrip.getParent();
        if (actionRow != null && actionRow.getWidth() > 0) {
            int maxWidth = Math.max(80, actionRow.getWidth() - 96);
            if (natural.width > maxWidth) {
                return new Dimension(maxWidth, natural.height);
            }
        }
        return natural;
    }
}
