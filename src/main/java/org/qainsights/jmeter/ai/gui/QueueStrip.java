package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Font;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JLabel;
import javax.swing.JPanel;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

final class QueueStrip extends JPanel {
    private static final int VISIBLE_ITEMS = 3;

    record Item(String preview, String details, Runnable remove) {}

    private final JLabel status = new JLabel();
    private final JLabel notice = plainLabel("");
    private final QuietButton resume = new QuietButton("Resume").compact();
    private final QuietButton clear = new QuietButton("Clear").compact();
    private final QuietButton more = new QuietButton("").compact();
    private final JPanel rows = new JPanel();
    private List<Item> items = List.of();
    private Font baseFont;
    private int offset;

    QueueStrip(Runnable onResume, Runnable onClear) {
        super(new BorderLayout());
        setOpaque(false);
        getAccessibleContext().setAccessibleName("Message queue");
        status.setToolTipText("Press ↑ in an empty composer to edit the last queued message");
        status.getAccessibleContext().setAccessibleDescription(status.getToolTipText());
        resume.setToolTipText("Resume queue (" + AiChatPanel.shortcutHint("Enter") + ")");
        resume.getAccessibleContext().setAccessibleName("Resume queue");
        resume.addActionListener(event -> onResume.run());
        clear.setToolTipText("Clear queue (" + AiChatPanel.shortcutHint("Backspace") + ")");
        clear.getAccessibleContext().setAccessibleName("Clear queue");
        clear.addActionListener(event -> onClear.run());
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.TRAILING, UiTokens.SPACE_1, 0));
        actions.setOpaque(false);
        actions.add(resume);
        actions.add(clear);
        JPanel header = new JPanel(new BorderLayout(UiTokens.SPACE_1, 0));
        header.setOpaque(false);
        header.add(status, BorderLayout.CENTER);
        header.add(actions, BorderLayout.LINE_END);
        rows.setOpaque(false);
        rows.setLayout(new BoxLayout(rows, BoxLayout.Y_AXIS));
        JPanel body = new JPanel(new BorderLayout());
        body.setOpaque(false);
        body.add(notice, BorderLayout.NORTH);
        notice.setVisible(false);
        body.add(rows, BorderLayout.CENTER);
        add(header, BorderLayout.NORTH);
        add(body, BorderLayout.CENTER);
        JPanel footer = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
        footer.setOpaque(false);
        footer.add(more);
        add(footer, BorderLayout.SOUTH);
        more.addActionListener(event -> {
            offset = offset + VISIBLE_ITEMS < items.size() ? offset + VISIBLE_ITEMS : 0;
            renderRows();
        });
        footer.setVisible(false);
        setVisible(false);
        applyTheme();
    }

    void update(List<Item> items, boolean paused, boolean busy) {
        this.items = items;
        offset = Math.min(offset, Math.max(0, (items.size() - 1) / VISIBLE_ITEMS * VISIBLE_ITEMS));
        status.setText(items.size() + (paused ? " queued · paused" : " queued"));
        resume.setVisible(paused);
        resume.setEnabled(!busy);
        renderRows();
        setVisible(!items.isEmpty());
    }

    void showNotice(String message) {
        notice.setText(message);
        notice.setToolTipText(message.isEmpty() ? null : message);
        notice.setVisible(!message.isEmpty());
    }

    private void renderRows() {
        rows.removeAll();
        int end = Math.min(offset + VISIBLE_ITEMS, items.size());
        for (Item item : items.subList(offset, end)) {
            String preview = item.preview() + (item.details().isEmpty() ? "" : " · " + item.details());
            JLabel label = plainLabel(item.preview());
            label.setToolTipText("Queued: " + preview);
            label.setForeground(ThemeColors.foreground());
            QuietButton remove = new QuietButton("×").iconOnly(UiTokens.CONTROL_HEIGHT - UiTokens.SPACE_2);
            remove.setFont(UiTokens.body(baseFont));
            remove.setToolTipText("Remove queued message");
            remove.getAccessibleContext().setAccessibleName("Remove queued message: " + preview);
            remove.addActionListener(event -> item.remove().run());
            JPanel row = new JPanel(new BorderLayout(UiTokens.SPACE_1, 0));
            row.setOpaque(false);
            row.add(label, BorderLayout.CENTER);
            JPanel trailing = new JPanel(new BorderLayout(UiTokens.SPACE_1, 0));
            trailing.setOpaque(false);
            if (!item.details().isEmpty()) {
                String details = item.details();
                JLabel context = plainLabel(details.length() > 24 ? details.substring(0, 23) + "…" : details);
                context.setForeground(ThemeColors.secondaryText());
                context.setToolTipText("Queued with: " + details);
                trailing.add(context, BorderLayout.CENTER);
            }
            trailing.add(remove, BorderLayout.LINE_END);
            row.add(trailing, BorderLayout.LINE_END);
            rows.add(row);
        }
        int remaining = items.size() - end;
        more.setText(remaining > 0 ? "+" + remaining + " more" : "Show first");
        more.getAccessibleContext().setAccessibleName(
                remaining > 0 ? "Show more queued messages" : "Show first queued messages");
        more.getParent().setVisible(items.size() > VISIBLE_ITEMS);
        revalidate();
        repaint();
    }

    private JLabel plainLabel(String text) {
        JLabel label = new JLabel();
        label.putClientProperty("html.disable", true);
        label.setText(text);
        label.setFont(UiTokens.caption(baseFont));
        return label;
    }

    void applyFont(Font font) {
        baseFont = font;
        status.setFont(UiTokens.label(font));
        notice.setFont(UiTokens.caption(font));
        List.of(resume, clear, more).forEach(button -> button.setFont(UiTokens.caption(font)));
        renderRows();
    }

    void applyTheme() {
        status.setForeground(ThemeColors.foreground());
        notice.setForeground(ThemeColors.secondaryText());
        setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, ThemeColors.separator()),
                BorderFactory.createEmptyBorder(0, UiTokens.SPACE_2, UiTokens.SPACE_1, UiTokens.SPACE_2)));
        renderRows();
    }
}
