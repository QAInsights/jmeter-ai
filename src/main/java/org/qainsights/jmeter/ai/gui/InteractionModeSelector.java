package org.qainsights.jmeter.ai.gui;

import java.awt.Container;
import java.awt.Dimension;
import java.awt.FlowLayout;
import javax.swing.AbstractButton;
import javax.swing.JComboBox;
import javax.swing.JPanel;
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
    private boolean agentWasSelected;

    InteractionModeSelector(boolean agentAvailable) {
        super(new FlowLayout(FlowLayout.LEFT, 0, 0));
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

        add(segmentedControl);
        getAccessibleContext().setAccessibleName("Interaction mode");
        getAccessibleContext().setAccessibleDescription(
                "Choose Chat for conversation or Agent to allow JMeter tools");
        applyTheme();
    }

    boolean isAgentSelected() {
        return model.getSelectedItem() == Mode.AGENT;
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
