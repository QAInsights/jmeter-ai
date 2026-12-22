package org.qainsights.jmeter.ai.gui;

import java.awt.Container;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.util.function.BiConsumer;
import java.util.function.Function;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/** Reserve the same space at rest and on hover, including when the action row wraps. */
final class QuickReplyStrip extends JPanel {
    static final KeyStroke EDIT_KEY = KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, KeyEvent.SHIFT_DOWN_MASK);
    private boolean revealed;

    QuickReplyStrip(QuickReplyStore.Settings settings, Function<QuickReply, String> prompt,
                    BiConsumer<String, Boolean> submit, Font font) {
        super(new WrapLayout(FlowLayout.LEFT, 0, 0));
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(1, 1, 1, 1));
        for (QuickReply reply : settings.replies()) {
            ReplyButton button = new ReplyButton(reply, prompt, settings.sendImmediately(),
                    () -> submit.accept(prompt.apply(reply), true));
            button.addActionListener(event -> submit.accept(prompt.apply(reply),
                    !settings.sendImmediately() || (event.getModifiers() & ActionEvent.SHIFT_MASK) != 0));
            button.getInputMap().put(EDIT_KEY, "editReply");
            button.getActionMap().put("editReply", new AbstractAction() {
                @Override
                public void actionPerformed(ActionEvent event) {
                    button.edit.run();
                }
            });
            add(button);
        }
        applyFont(font);
    }

    static boolean editAt(Container transcript, Point pointer) {
        if (pointer == null || !(SwingUtilities.getDeepestComponentAt(transcript, pointer.x, pointer.y)
                instanceof ReplyButton button) || !button.isEnabled()) {
            return false;
        }
        button.edit.run();
        return true;
    }

    void applyFont(Font font) {
        for (var child : getComponents()) {
            ((ReplyButton) child).applyFont(font);
        }
    }

    void refreshIcons() {
        for (var child : getComponents()) {
            ((ReplyButton) child).refreshIcon();
        }
    }

    void setRevealed(boolean revealed) {
        this.revealed = revealed;
        repaint();
    }

    @Override
    public Dimension getPreferredSize() {
        int width = getParent() == null ? 0 : getParent().getWidth();
        return width > 0 ? ((WrapLayout) getLayout()).preferredLayoutSizeForWidth(this, width)
                : super.getPreferredSize();
    }

    @Override
    public boolean contains(int x, int y) {
        return revealed && super.contains(x, y);
    }

    @Override
    public void paint(Graphics graphics) {
        if (revealed) {
            super.paint(graphics);
        }
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int arc = UiTokens.COMPACT_CONTROL_HEIGHT;
            g.setColor(ThemeColors.pillBackground());
            g.fillRoundRect(0, 0, getWidth(), getHeight(), arc, arc);
            g.setColor(ThemeColors.border());
            g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
            if (getComponentCount() > 2 && getComponent(2).getY() == getComponent(0).getY()
                    && "Yes".equals(((ReplyButton) getComponent(0)).getText())
                    && "No".equals(((ReplyButton) getComponent(1)).getText())) {
                int x = getComponent(2).getX();
                g.drawLine(x, UiTokens.SPACE_2, x, arc - UiTokens.SPACE_1);
            }
        } finally {
            g.dispose();
        }
    }

    private static final class ReplyButton extends QuietButton {
        private final QuickReply reply;
        private final Function<QuickReply, String> prompt;

        private final boolean sendImmediately;
        private final Runnable edit;

        ReplyButton(QuickReply reply, Function<QuickReply, String> prompt, boolean sendImmediately, Runnable edit) {
            super(reply.label().equals("Yes") || reply.label().equals("No") ? reply.label() : "");
            this.reply = reply;
            this.prompt = prompt;
            this.sendImmediately = sendImmediately;
            this.edit = edit;
            compact();
            setBorder(BorderFactory.createEmptyBorder());
            round();
            setIconTextGap(UiTokens.SPACE_1);
            String action = sendImmediately ? "Send quick reply: " : "Add to draft: ";
            getAccessibleContext().setAccessibleName(action + reply.label());
            getAccessibleContext().setAccessibleDescription(reply.message()
                    + (sendImmediately ? " Shift-click or Shift+Space to edit." : ""));
            // Register with ToolTipManager. The quote depends on whether newer turns exist.
            javax.swing.ToolTipManager.sharedInstance().registerComponent(this);
        }

        @Override
        public String getToolTipText() {
            if (reply == null) {
                return null;
            }
            String text = prompt.apply(reply);
            String width = text.length() > 50 ? " width='260'" : "";
            return "<html><body" + width + "><b>" + WelcomeCardSpec.escapeHtml(reply.label())
                    + (sendImmediately ? "</b> · Shift-click or Shift+Space to edit<br>Send: "
                            : "</b><br>Add to draft: ")
                    + WelcomeCardSpec.escapeHtml(text).replace("\n", "<br>") + "</body></html>";
        }

        void applyFont(Font font) {
            setFont(UiTokens.caption(font));
            refreshIcon();
        }

        void refreshIcon() {
            int size = Math.max(UiTokens.MESSAGE_ACTION_ICON_SIZE, getFont().getSize());
            setIcon(reply.symbol().icon(size));
            if (getIcon() == null) {
                setText(reply.label().substring(0, reply.label().offsetByCodePoints(0, 1)));
            }
        }

        @Override
        public Dimension getPreferredSize() {
            int icon = getIcon() == null ? UiTokens.MESSAGE_ACTION_ICON_SIZE : getIcon().getIconWidth();
            int height = Math.max(UiTokens.MESSAGE_ACTION_SIZE, icon + UiTokens.SPACE_2);
            int label = getText().isEmpty() ? 0 : getFontMetrics(getFont()).stringWidth(getText()) + getIconTextGap();
            return new Dimension(height + label, height);
        }

        @Override
        public void updateUI() {
            super.updateUI();
            setBorder(BorderFactory.createEmptyBorder());
        }
    }
}
