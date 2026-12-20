package org.qainsights.jmeter.ai.gui;

import java.awt.Component;
import java.awt.FlowLayout;
import javax.swing.Box;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JSeparator;
import javax.swing.JPanel;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/** Draft tools, interaction mode and delivery actions inside the composer. */
final class InputOptionsRow extends ComposerRow {
    private final JPanel tools;
    private final JPanel actions;
    private final InteractionModeSelector mode;
    private final QuietButton attach = new QuietButton("");
    private final QuietButton mention = new QuietButton("");
    private final Component dividerGap = Box.createHorizontalStrut(UiTokens.SPACE_2);
    private final JSeparator divider = divider(UiTokens.SPACE_4);
    private boolean compact;
    private final QuietButton send = new QuietButton("", QuietButton.Kind.PRIMARY).iconOnly();
    private final Component actionGap = Box.createHorizontalStrut(UiTokens.SPACE_1);
    private StopButton stop;
    private boolean keepSend;
    private boolean hasDraft;

    InputOptionsRow(Component popupParent, AttachmentBar attachments, InteractionModeSelector mode,
                    Runnable onMention, Runnable onSend) {
        this(new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0)), mode,
                new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0)));
        attach.setToolTipText("Attach a file (jmeter.log, results, or any text file)");
        attach.getAccessibleContext().setAccessibleName("Attach file");
        attach.addActionListener(event -> new AttachMenu(popupParent, attachments)
                .show(attach, 0, attach.getHeight()));

        mention.setToolTipText("Insert a command or test plan element (@)");
        mention.getAccessibleContext().setAccessibleName(mention.getToolTipText());
        mention.addActionListener(event -> onMention.run());
        tools.add(attach);
        tools.add(mention);
        tools.add(dividerGap);
        tools.add(divider);
        send.addActionListener(event -> onSend.run());
    }

    private InputOptionsRow(JPanel tools, InteractionModeSelector mode, JPanel actions) {
        super(tools, mode, actions);
        this.tools = tools;
        this.mode = mode;
        this.actions = actions;
        int inset = UiTokens.COMPOSER_INSET - UiTokens.SPACE_2 + 1;
        setBorder(BorderFactory.createEmptyBorder(UiTokens.SPACE_3, inset,
                UiTokens.SPACE_2, inset));
        tools.setOpaque(false);
        actions.setOpaque(false);
        actions.add(send);
        send.round();
        setQueueHint(false);
        applyTheme();
    }

    void setCompact(boolean compact) {
        if (this.compact != compact) {
            this.compact = compact;
            mode.setCompact(compact);
            applyTheme();
        }
    }

    void showStop(Runnable onStop, boolean keepSend) {
        if (stop == null) {
            stop = new StopButton(onStop);
            actions.add(stop, 0);
            actions.add(actionGap, 1);
        }
        this.keepSend = keepSend;
        stop.setVisible(true);
        updateTools();
        updateDeliveryActions();
        revalidate();
        repaint();
    }

    void hideStop() {
        if (stop != null) {
            stop.setVisible(false);
            updateTools();
        }
        updateDeliveryActions();
        revalidate();
        repaint();
    }

    boolean isStopShowing() {
        return stop != null && stop.isVisible();
    }

    void applyTheme() {
        updateTools();
        repaint();
    }

    private void updateTools() {
        boolean tight = compact && isStopShowing();
        int size = compact ? UiTokens.SPACE_4 : UiTokens.COMPOSER_TOOL_ICON;
        int width = compact ? UiTokens.COMPOSER_COMPACT_TOOL_WIDTH : UiTokens.COMPOSER_TOOL_WIDTH;
        if (tight) {
            width = UiTokens.MESSAGE_ACTION_SIZE;
        }
        attach.iconOnly(width).setIcon(BrandLogo.actionIcon("paperclip", size, ThemeColors.secondaryText()));
        mention.iconOnly(width).setIcon(BrandLogo.actionIcon("atsign", size, ThemeColors.secondaryText()));
        divider.setVisible(!tight);
        dividerGap.setVisible(!compact);
    }

    void setDraftState(boolean editable, boolean hasDraft) {
        this.hasDraft = hasDraft;
        mention.setEnabled(editable);
        send.setEnabled(editable && hasDraft);
        updateDeliveryActions();
    }

    private void updateDeliveryActions() {
        boolean queueVisible = isStopShowing() && keepSend && hasDraft;
        send.setVisible(!isStopShowing() || queueVisible);
        actionGap.setVisible(queueVisible);
    }

    void setQueueHint(boolean queue) {
        String action = queue ? "Queue message" : "Send message";
        send.setIcon(queue ? ActionIcons.queue(UiTokens.SPACE_4) : ActionIcons.send(UiTokens.SPACE_5));
        send.setToolTipText(action);
        send.getAccessibleContext().setAccessibleName(action);
        send.getAccessibleContext().setAccessibleDescription(action + " with Enter. Shift+Enter for newline.");
    }

    JButton sendButton() {
        return send;
    }
}
