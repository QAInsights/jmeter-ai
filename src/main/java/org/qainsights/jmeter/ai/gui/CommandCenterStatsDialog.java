package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.datatransfer.StringSelection;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import org.qainsights.jmeter.ai.gui.ds.DsButton;
import org.qainsights.jmeter.ai.gui.ds.DsCard;
import org.qainsights.jmeter.ai.gui.ds.DsDescription;
import org.qainsights.jmeter.ai.gui.ds.DsDialog;
import org.qainsights.jmeter.ai.gui.ds.DsToast;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/**
 * Design-System dashboard displaying measured Super Key time saved, speedup factor,
 * estimated mouse clicks avoided, and per-category breakdown.
 */
final class CommandCenterStatsDialog extends DsDialog {

    private final CommandCenterStats stats;
    private final Runnable onStatsChanged;
    private final JPanel bodyHost = new JPanel(new BorderLayout(0, UiTokens.SPACE_3));

    CommandCenterStatsDialog(Window owner) {
        this(owner, CommandCenterStats.shared(), null);
    }

    CommandCenterStatsDialog(Window owner, CommandCenterStats stats, Runnable onStatsChanged) {
        super(owner, "Super Key Stats", "Measured time saved and speedup across your JMeter sessions",
                SettingsIcon.SEARCH, false, false);
        this.stats = stats != null ? stats : CommandCenterStats.shared();
        this.onStatsChanged = onStatsChanged;

        bodyHost.setOpaque(false);
        bodyHost.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_4, UiTokens.SPACE_4, UiTokens.SPACE_3, UiTokens.SPACE_4));
        rebuildContent();

        bodyPanel().add(bodyHost, BorderLayout.CENTER);
        setMinimumSize(new Dimension(480, 380));
        pack();
        int maxW = Math.round(560 * UiTokens.zoom());
        if (getWidth() > maxW) {
            setSize(maxW, getHeight());
        }
        setLocationRelativeTo(owner);
    }

    private void rebuildContent() {
        bodyHost.removeAll();
        CommandCenterStats.Snapshot snap = stats.snapshot();

        // 1. 3-tile KPI strip
        JPanel kpiGrid = new JPanel(new GridLayout(1, 3, UiTokens.SPACE_2, 0));
        kpiGrid.setOpaque(false);
        kpiGrid.add(kpiCard(
                "Time saved",
                CommandCenterStats.formatDuration(snap.totalSavedMs()),
                "Session: " + CommandCenterStats.formatDuration(snap.sessionSavedMs()),
                ThemeColors.foreground()));
        String avgSub = snap.totalRuns() > 0
                ? String.format(java.util.Locale.US, "%.1fs avg per action", snap.avgActualMs() / 1000.0)
                : "Run an action to measure";
        kpiGrid.add(kpiCard(
                "Speedup",
                CommandCenterStats.formatSpeedup(snap.speedupFactor()),
                avgSub,
                ThemeColors.accent()));
        kpiGrid.add(kpiCard(
                "Actions",
                Long.toString(snap.totalRuns()),
                "~" + snap.totalClicksSaved() + " clicks avoided",
                ThemeColors.foreground()));

        // 2. Category breakdown card
        DsCard breakdownCard = new DsCard(DsCard.Variant.SUBTLE, "Breakdown by category",
                snap.totalUnits() > 0 ? snap.totalUnits() + " total items" : "No activity yet");
        JPanel rows = new JPanel();
        rows.setLayout(new BoxLayout(rows, BoxLayout.Y_AXIS));
        rows.setOpaque(false);

        long maxSaved = 1L;
        for (CommandCenterStats.Category c : CommandCenterStats.Category.values()) {
            CommandCenterStats.CategorySnapshot cs = snap.byCategory().get(c);
            if (cs != null && cs.savedMs() > maxSaved) {
                maxSaved = cs.savedMs();
            }
        }
        CommandCenterStats.Category[] categories = CommandCenterStats.Category.values();
        for (int i = 0; i < categories.length; i++) {
            CommandCenterStats.Category c = categories[i];
            CommandCenterStats.CategorySnapshot cs = snap.byCategory().get(c);
            rows.add(categoryRow(c, cs, maxSaved));
            if (i < categories.length - 1) {
                rows.add(Box.createVerticalStrut(UiTokens.SPACE_2));
            }
        }
        breakdownCard.body().add(rows, BorderLayout.CENTER);

        // 3. Transparent methodology note
        JLabel note = new JLabel(
                "Baselines: 4.5s/element \u00B7 3.0s/action \u00B7 3.5s/plan jump \u00B7 8.0s/git vs actual time (stored locally).");
        note.setFont(UiTokens.caption(note.getFont()));
        note.setForeground(ThemeColors.secondaryText(ThemeColors.surface()));

        JPanel center = new JPanel();
        center.setLayout(new BoxLayout(center, BoxLayout.Y_AXIS));
        center.setOpaque(false);
        kpiGrid.setAlignmentX(Component.LEFT_ALIGNMENT);
        breakdownCard.setAlignmentX(Component.LEFT_ALIGNMENT);
        note.setAlignmentX(Component.LEFT_ALIGNMENT);
        center.add(kpiGrid);
        center.add(Box.createVerticalStrut(UiTokens.SPACE_3));
        center.add(breakdownCard);
        center.add(Box.createVerticalStrut(UiTokens.SPACE_2));
        center.add(note);

        // 4. Footer actions
        DsButton resetBtn = new DsButton("Reset stats", DsButton.Kind.OUTLINED).compact();
        resetBtn.setEnabled(snap.totalRuns() > 0);
        resetBtn.addActionListener(e -> confirmAndReset());

        DsButton copyBtn = new DsButton("Copy summary", DsButton.Kind.OUTLINED).compact();
        copyBtn.setEnabled(snap.totalRuns() > 0);
        copyBtn.addActionListener(e -> copySummary(snap));

        DsButton closeBtn = new DsButton("Close", DsButton.Kind.PRIMARY).compact();
        closeBtn.addActionListener(e -> dispose());

        JPanel rightActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, UiTokens.SPACE_2, 0));
        rightActions.setOpaque(false);
        rightActions.add(copyBtn);
        rightActions.add(closeBtn);

        JPanel footer = new JPanel(new BorderLayout());
        footer.setOpaque(false);
        footer.add(resetBtn, BorderLayout.WEST);
        footer.add(rightActions, BorderLayout.EAST);

        bodyHost.add(center, BorderLayout.CENTER);
        bodyHost.add(footer, BorderLayout.SOUTH);
        getRootPane().setDefaultButton(closeBtn);
        bodyHost.revalidate();
        bodyHost.repaint();
    }

    private static DsCard kpiCard(String labelText, String valueText, String subText, Color valueColor) {
        DsCard card = new DsCard(DsCard.Variant.SUBTLE);
        JPanel content = new JPanel();
        content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
        content.setOpaque(false);

        JLabel label = new JLabel(labelText);
        label.setFont(UiTokens.caption(label.getFont()));
        label.setForeground(ThemeColors.secondaryText(ThemeColors.surface()));

        JLabel value = new JLabel(valueText);
        value.setFont(UiTokens.title(value.getFont()).deriveFont(UiTokens.title(value.getFont()).getSize2D() + 3f));
        value.setForeground(valueColor);

        JLabel sub = new JLabel(subText);
        sub.setFont(UiTokens.caption(sub.getFont()));
        sub.setForeground(ThemeColors.secondaryText(ThemeColors.surface()));

        content.add(label);
        content.add(Box.createVerticalStrut(UiTokens.SPACE_1));
        content.add(value);
        content.add(Box.createVerticalStrut(UiTokens.SPACE_1));
        content.add(sub);
        card.body().add(content, BorderLayout.CENTER);
        return card;
    }

    private static JComponent categoryRow(
            CommandCenterStats.Category category,
            CommandCenterStats.CategorySnapshot cs,
            long maxSavedMs) {
        long runs = cs != null ? cs.runs() : 0L;
        long savedMs = cs != null ? cs.savedMs() : 0L;
        double ratio = maxSavedMs > 0 ? Math.min(1.0, (double) savedMs / (double) maxSavedMs) : 0.0;

        JPanel row = new JPanel(new BorderLayout(0, UiTokens.SPACE_1));
        row.setOpaque(false);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel name = new JLabel(category.label);
        name.setFont(UiTokens.body(name.getFont()));
        name.setForeground(ThemeColors.foreground());

        String detailText = runs > 0
                ? runs + (runs == 1 ? " run \u00B7 " : " runs \u00B7 ") + CommandCenterStats.formatDuration(savedMs)
                : "0 runs";
        JLabel detail = new JLabel(detailText);
        detail.setFont(UiTokens.mono(detail.getFont()));
        detail.setForeground(ThemeColors.secondaryText(ThemeColors.surface()));

        JPanel top = new JPanel(new BorderLayout(UiTokens.SPACE_2, 0));
        top.setOpaque(false);
        top.add(name, BorderLayout.WEST);
        top.add(detail, BorderLayout.EAST);

        row.add(top, BorderLayout.NORTH);
        row.add(new ProgressBarTrack(ratio, barColor(category)), BorderLayout.SOUTH);
        return row;
    }

    private static Color barColor(CommandCenterStats.Category category) {
        return switch (category) {
            case ELEMENTS -> ThemeColors.success();
            case GIT -> ThemeColors.accent();
            case PLAN_JUMPS -> ThemeColors.warning();
            case ACTIONS, FEATHER_WAND -> ThemeColors.accent();
        };
    }

    private void copySummary(CommandCenterStats.Snapshot snap) {
        try {
            StringSelection sel = new StringSelection(snap.shareableSummary());
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(sel, null);
            DsToast.success(this, "Copied Super Key stats summary to clipboard.");
        } catch (Exception ex) {
            DsToast.error(this, "Could not copy summary: " + ex.getMessage());
        }
    }

    private void confirmAndReset() {
        int choice = JOptionPane.showConfirmDialog(
                this,
                "Reset all recorded Super Key time-saved statistics?",
                "Reset Super Key Stats",
                JOptionPane.YES_NO_OPTION,
                JOptionPane.WARNING_MESSAGE);
        if (choice == JOptionPane.YES_OPTION) {
            stats.reset();
            rebuildContent();
            if (onStatsChanged != null) {
                onStatsChanged.run();
            }
            DsToast.info(this, "Super Key statistics reset.");
        }
    }

    private static final class ProgressBarTrack extends JComponent {
        private final double ratio;
        private final Color fill;

        ProgressBarTrack(double ratio, Color fill) {
            this.ratio = Math.max(0.0, Math.min(1.0, ratio));
            this.fill = fill;
            setPreferredSize(new Dimension(200, 6));
            setMinimumSize(new Dimension(80, 6));
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 6));
            setOpaque(false);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                int w = getWidth();
                int h = getHeight();
                int arc = h;
                g2.setColor(ThemeColors.border());
                g2.fillRoundRect(0, 0, w, h, arc, arc);
                if (ratio > 0.0) {
                    int fillW = Math.max(h, (int) Math.round(w * ratio));
                    g2.setColor(fill);
                    g2.fillRoundRect(0, 0, Math.min(w, fillW), h, arc, arc);
                }
            } finally {
                g2.dispose();
            }
        }
    }
}
