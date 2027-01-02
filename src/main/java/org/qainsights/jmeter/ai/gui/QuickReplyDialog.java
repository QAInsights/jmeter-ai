package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Window;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import org.qainsights.jmeter.ai.gui.ds.DsCheckBox;
import org.qainsights.jmeter.ai.gui.ds.DsDialog;
import org.qainsights.jmeter.ai.gui.ds.DsField;
import org.qainsights.jmeter.ai.gui.ds.DsScrollPane;
import org.qainsights.jmeter.ai.gui.ds.DsToast;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/** Edit a private copy. Saving updates both new and already rendered replies. */
final class QuickReplyDialog extends DsDialog {
    private final List<QuickReply> replies;
    private final JPanel choices = row();
    private final JTextField label = new JTextField(18);
    private final JComboBox<QuickReply.Symbol> icon = new JComboBox<>(QuickReply.Symbol.values());
    private final JTextArea message = new JTextArea(4, 32);
    private final QuietButton earlier = new QuietButton("Earlier");
    private final QuietButton later = new QuietButton("Later");
    private final QuietButton remove = new QuietButton("Remove");
    private final JLabel error = new JLabel(" ");
    private int selected;

    QuickReplyDialog(Window owner, Font font, QuickReplyStore store, Consumer<QuickReplyStore.Settings> onSave) {
        super(owner, "Quick replies", "Choose up to seven shortcuts for your answers.", null, true, true);
        var settings = store.load();
        replies = new ArrayList<>(settings.replies());
        JPanel body = panel();
        body.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_4, UiTokens.SPACE_4, UiTokens.SPACE_4, UiTokens.SPACE_4));
        bodyPanel().add(body, BorderLayout.CENTER);

        JPanel header = panel();
        header.add(choices, BorderLayout.NORTH);
        JPanel fields = panel();
        icon.setRenderer((list, value, index, active, focus) -> {
            JLabel item = (JLabel) new DefaultListCellRenderer().getListCellRendererComponent(
                    list, value.title, index, active, focus);
            item.setIcon(value.icon(UiTokens.MESSAGE_ACTION_ICON_SIZE));
            return item;
        });
        icon.setFont(UiTokens.body(font));
        label.setFont(UiTokens.body(font));
        fields.add(field("Icon", icon, new DsField(icon)), BorderLayout.WEST);
        fields.add(field("Label (20 characters max)", label, new DsField(label)), BorderLayout.CENTER);
        header.add(fields, BorderLayout.CENTER);
        body.add(header, BorderLayout.NORTH);
        message.setFont(UiTokens.body(font));
        message.setLineWrap(true);
        message.setWrapStyleWord(true);
        message.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_2, UiTokens.SPACE_2, UiTokens.SPACE_2, UiTokens.SPACE_2));
        body.add(field("Message to send (280 characters max)", message, DsScrollPane.style(new JScrollPane(message))),
                BorderLayout.CENTER);

        JPanel footer = panel();
        JPanel order = row();
        earlier.setIcon(SettingsIcon.EARLIER);
        later.setIcon(SettingsIcon.LATER);
        remove.setIcon(SettingsIcon.REMOVE);
        earlier.addActionListener(e -> moveBy(-1));
        later.addActionListener(e -> moveBy(1));
        remove.addActionListener(e -> {
            replies.remove(selected);
            select(Math.min(selected, replies.size() - 1));
        });
        order.add(earlier);
        order.add(later);
        order.add(remove);
        DsCheckBox sendImmediately = new DsCheckBox("Send immediately", settings.sendImmediately());
        sendImmediately.setFont(UiTokens.body(font));
        JLabel hint = new JLabel();
        hint.setFont(UiTokens.caption(font));
        Runnable updateHint = () -> {
            String text = sendImmediately.isSelected()
                    ? "Click or press Space to send. Shift-click or Shift+Space to edit."
                    : "Click or press Space to add the reply to your draft.";
            hint.setText(text);
            sendImmediately.getAccessibleContext().setAccessibleDescription(text);
        };
        sendImmediately.addItemListener(e -> updateHint.run());
        updateHint.run();
        JPanel options = panel();
        options.add(order, BorderLayout.NORTH);
        options.add(sendImmediately, BorderLayout.CENTER);
        options.add(hint, BorderLayout.SOUTH);
        footer.add(options, BorderLayout.NORTH);
        error.setForeground(ThemeColors.error());
        footer.add(error, BorderLayout.CENTER);

        JPanel actions = panel();
        QuietButton reset = new QuietButton("Restore defaults");
        reset.setIcon(SettingsIcon.RESTORE);
        reset.addActionListener(e -> {
            replies.clear();
            replies.addAll(QuickReply.DEFAULTS);
            sendImmediately.setSelected(QuickReplyStore.Settings.DEFAULTS.sendImmediately());
            select(0);
        });
        actions.add(reset, BorderLayout.WEST);
        JPanel buttons = row();
        QuietButton cancel = new QuietButton("Cancel");
        cancel.addActionListener(e -> dispose());
        QuietButton save = new QuietButton("Save", QuietButton.Kind.PRIMARY);
        save.setIcon(ActionIcons.check(Math.round(UiTokens.COMPOSER_TOOL_ICON * UiTokens.zoom())));
        save.addActionListener(e -> {
            if (!commitEditor()) {
                return;
            }
            try {
                var updated = new QuickReplyStore.Settings(replies, sendImmediately.isSelected());
                store.save(updated);
                onSave.accept(updated);
                dispose();
            } catch (IOException ex) {
                DsToast.error(this, "Could not save quick replies. Check your home folder permissions.");
            }
        });
        buttons.add(cancel);
        buttons.add(save);
        actions.add(buttons, BorderLayout.EAST);
        footer.add(actions, BorderLayout.SOUTH);
        body.add(footer, BorderLayout.SOUTH);

        select(0);
        getRootPane().setDefaultButton(save);
        pack();
        setMinimumSize(new Dimension(Math.max(getWidth(), UiTokens.PROMPT_DIALOG_MIN_WIDTH), getHeight()));
        setLocationRelativeTo(owner);
    }

    private void moveBy(int offset) {
        if (commitEditor()) {
            Collections.swap(replies, selected, selected + offset);
            select(selected + offset);
        }
    }

    private boolean commitEditor() {
        try {
            replies.set(selected, new QuickReply((QuickReply.Symbol) icon.getSelectedItem(),
                    label.getText(), message.getText()));
            return true;
        } catch (IllegalArgumentException ex) {
            error.setText(ex.getMessage());
            return false;
        }
    }

    private void select(int index) {
        selected = index;
        QuickReply current = replies.get(index);
        label.setText(current.label());
        icon.setSelectedItem(current.symbol());
        message.setText(current.message());
        error.setText(" ");
        earlier.setEnabled(index > 0);
        later.setEnabled(index < replies.size() - 1);
        remove.setEnabled(replies.size() > 1);
        choices.removeAll();
        for (int i = 0; i < replies.size(); i++) {
            QuickReply reply = replies.get(i);
            QuietButton option = new QuietButton("", i == index ? QuietButton.Kind.TONAL : QuietButton.Kind.GHOST);
            option.iconOnly();
            option.setIcon(reply.symbol().icon(UiTokens.SPACE_4));
            option.setToolTipText("<html>" + WelcomeCardSpec.escapeHtml(reply.label()) + "</html>");
            option.getAccessibleContext().setAccessibleName("Edit " + reply.label());
            int position = i;
            option.addActionListener(e -> {
                if (commitEditor()) {
                    select(position);
                }
            });
            choices.add(option);
        }
        QuietButton add = new QuietButton("Add");
        add.setIcon(ActionIcons.plus(Math.round(UiTokens.COMPOSER_TOOL_ICON * UiTokens.zoom())));
        add.setEnabled(replies.size() < QuickReply.LIMIT);
        add.addActionListener(e -> {
            if (commitEditor()) {
                replies.add(new QuickReply(QuickReply.Symbol.ASSERT, "Assertions",
                        "Which JMeter assertions should I use here?"));
                select(replies.size() - 1);
                label.requestFocusInWindow();
                label.selectAll();
            }
        });
        choices.add(add);
        choices.add(new JLabel(replies.size() + " of " + QuickReply.LIMIT));
        choices.revalidate();
        choices.repaint();
    }

    private static JPanel field(String text, Component input, Component field) {
        JPanel group = panel();
        JLabel title = new JLabel(text);
        title.setLabelFor(input);
        group.add(title, BorderLayout.NORTH);
        group.add(field, BorderLayout.CENTER);
        return group;
    }

    private static JPanel row() {
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, UiTokens.SPACE_1, 0));
        row.setOpaque(false);
        return row;
    }

    private static JPanel panel() {
        JPanel panel = new JPanel(new BorderLayout(UiTokens.SPACE_3, UiTokens.SPACE_2));
        panel.setOpaque(false);
        return panel;
    }
}
