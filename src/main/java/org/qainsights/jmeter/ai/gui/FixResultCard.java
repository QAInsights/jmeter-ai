package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;

import org.qainsights.jmeter.ai.agent.jmeter.TestRunSummary.Failure;
import org.qainsights.jmeter.ai.fix.FixResult;
import org.qainsights.jmeter.ai.gui.ds.DsCard;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/** Transcript result card for a Make it pass run. */
final class FixResultCard extends DsCard {
    private final FixResult.Status status;
    private final JLabel titleLabel;
    private final JLabel resolutionLabel = new JLabel();
    private final List<JLabel> bodyLabels = new ArrayList<>();
    private final JPanel actions = new JPanel();

    FixResultCard(FixResult result, BooleanSupplier undo, Runnable saveAs, Runnable keepAction) {
        this(result, undo, saveAs, keepAction, ignored -> { }, null);
    }

    FixResultCard(FixResult result, BooleanSupplier undo, Runnable saveAs, Runnable keepAction,
                  Consumer<String> reportFallback) {
        this(result, undo, saveAs, keepAction, reportFallback, null);
    }

    FixResultCard(FixResult result, BooleanSupplier undo, Runnable saveAs, Runnable keepAction,
                  Consumer<String> reportFallback, Runnable connectProvider) {
        super(Variant.SUBTLE);
        this.status = result.status();
        setAlignmentX(Component.LEFT_ALIGNMENT);
        JPanel content = new JPanel();
        content.setOpaque(false);
        content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
        String resolvedTitle = result.customTitle().isBlank() ? title(result.status()) : result.customTitle();
        titleLabel = new JLabel(resolvedTitle);
        titleLabel.putClientProperty("html.disable", Boolean.TRUE);
        titleLabel.setFont(UiTokens.label(titleLabel.getFont()));
        titleLabel.setForeground(color(result.status()));
        content.add(titleLabel);
        if (result.beforeTotal() > 0) {
            content.add(label("Before: " + result.beforeFailed() + " of " + result.beforeTotal()
                    + " requests failing → after: " + result.afterFailed() + " of " + result.afterTotal()));
        } else if (!result.runSummaryLine().isBlank()) {
            content.add(label(result.runSummaryLine()));
        } else if (result.afterTotal() > 0) {
            int passed = Math.max(0, result.afterTotal() - result.afterFailed());
            content.add(label("Run result: " + passed + " of " + result.afterTotal() + " requests passed"));
        }
        if (result.planDiff() != null) {
            org.qainsights.jmeter.ai.fix.PlanDiff diff = result.planDiff();
            content.add(label("What changed: " + diff.added().size() + " added, "
                    + diff.removed().size() + " removed, " + diff.modified().size() + " modified"));
            diff.added().forEach(change -> content.add(label("Added: " + change.path())));
            diff.removed().forEach(change -> content.add(label("Removed: " + change.path())));
            diff.modified().forEach(change -> {
                java.util.Set<String> properties = new java.util.TreeSet<>(change.beforeProperties().keySet());
                properties.addAll(change.afterProperties().keySet());
                for (String property : properties) {
                    String oldValue = change.beforeProperties().get(property);
                    String newValue = change.afterProperties().get(property);
                    if (!java.util.Objects.equals(oldValue, newValue)) {
                        content.add(label(change.path() + " " + property + ": "
                                + (oldValue == null ? "" : oldValue) + " → "
                                + (newValue == null ? "" : newValue)));
                    }
                }
            });
            long assertions = diff.added().stream()
                    .filter(org.qainsights.jmeter.ai.fix.PlanDiff.ElementChange::isResponseAssertion)
                    .count();
            long listeners = diff.added().stream()
                    .filter(org.qainsights.jmeter.ai.fix.PlanDiff.ElementChange::isResultListener)
                    .count();
            content.add(label("Assertions added: " + assertions));
            content.add(label("Listeners added: " + listeners));
        }
        result.skippedPageChecks().forEach(line -> content.add(label(line)));
        for (String round : result.roundSummaries()) {
            content.add(label(round));
        }
        if (!result.reason().isBlank()) {
            content.add(label(result.reason()));
        }
        if (result.concurrencyChecked()) {
            if (!result.concurrencyReason().isBlank()) {
                content.add(label("Inconclusive: " + result.concurrencyReason()));
            } else {
                content.add(label("Multi-user check: " + result.concurrencyBeforeFailed() + " of "
                        + result.concurrencyBeforeTotal() + " requests failed → "
                        + result.concurrencyAfterFailed() + " of " + result.concurrencyAfterTotal() + " failed"));
            }
        }
        if (!result.beforeFailures().isEmpty()) {
            content.add(label("Before failures:"));
            for (int i = 0; i < Math.min(5, result.beforeFailures().size()); i++) {
                Failure failure = result.beforeFailures().get(i);
                content.add(label(failure.getLabel() + " (" + failure.getResponseCode() + "): "
                        + failure.getMessage()));
            }
        }
        for (String summary : result.agentSummaries()) {
            if (summary == null || summary.isBlank()) {
                continue;
            }
            String cleaned = stripNeedsUserLines(summary).trim();
            if (cleaned.isEmpty()) {
                continue;
            }
            content.add(label(cleaned.length() > 500 ? cleaned.substring(0, 500) + "…" : cleaned));
        }
        for (String needsUser : needsUserLines(result.agentSummaries())) {
            content.add(label(needsUser));
        }
        result.deterministicHints().forEach(hint -> content.add(label("Needs you: " + hint)));
        List<Failure> failures = result.remainingFailures();
        for (int i = 0; i < Math.min(5, failures.size()); i++) {
            Failure failure = failures.get(i);
            content.add(label("• " + failure.getLabel() + " (" + failure.getResponseCode() + "): "
                    + failure.getMessage()));
        }
        body().add(content, BorderLayout.CENTER);
        actions.setOpaque(false);
        actions.setLayout(new WrapLayout(java.awt.FlowLayout.LEFT, UiTokens.SPACE_2, UiTokens.SPACE_1));
        resolutionLabel.setFont(UiTokens.caption(resolutionLabel.getFont()));
        resolutionLabel.setForeground(ThemeColors.secondaryText(ThemeColors.surface()));
        resolutionLabel.setVisible(false);

        JButton keep = new QuietButton("Keep", QuietButton.Kind.PRIMARY).compact();
        JButton undoButton = new QuietButton("Undo all", QuietButton.Kind.OUTLINED).compact();
        JButton save = result.hasUndoableChanges()
                ? new QuietButton("Save as", QuietButton.Kind.OUTLINED).compact()
                : null;

        keep.addActionListener(event -> {
            keepAction.run();
            keep.setVisible(false);
            undoButton.setVisible(false);
            resolutionLabel.setText("Kept");
            resolutionLabel.setVisible(true);
            actions.revalidate();
            actions.repaint();
        });
        undoButton.addActionListener(event -> {
            if (undo.getAsBoolean()) {
                keep.setVisible(false);
                undoButton.setVisible(false);
                if (save != null) {
                    save.setVisible(false);
                }
                resolutionLabel.setText("Undone");
                resolutionLabel.setVisible(true);
                actions.revalidate();
                actions.repaint();
            }
        });
        actions.add(resolutionLabel);
        actions.add(keep);
        if (result.reportFile() != null) {
            JButton report = new QuietButton("Open report", QuietButton.Kind.OUTLINED).compact();
            report.addActionListener(event -> {
                FixReportDialog dialog = new FixReportDialog(result.reportFile(), reportFallback);
                dialog.setVisible(true);
            });
            actions.add(report);
        }
        if (save != null) {
            save.addActionListener(event -> saveAs.run());
            actions.add(undoButton);
            actions.add(save);
        }
        if (result.offerConnectProvider() && connectProvider != null) {
            JButton connectBtn = new org.qainsights.jmeter.ai.gui.ds.DsButton(
                    "Connect a provider", org.qainsights.jmeter.ai.gui.ds.DsButton.Kind.OUTLINED).compact();
            connectBtn.addActionListener(event -> connectProvider.run());
            actions.add(connectBtn);
        }
        footer().add(actions, BorderLayout.CENTER);
    }

    @Override
    public java.awt.Dimension getPreferredSize() {
        if (actions.getLayout() instanceof WrapLayout layout
                && getParent() != null && getParent().getWidth() > 0) {
            java.awt.Insets parentInsets = getParent().getInsets();
            int parentInner = getParent().getWidth() - parentInsets.left - parentInsets.right;
            java.awt.Insets insets = getInsets();
            int available = Math.max(1, parentInner - insets.left - insets.right);
            actions.setPreferredSize(layout.preferredLayoutSizeForWidth(actions, available));
        }
        return super.getPreferredSize();
    }

    @Override
    public java.awt.Dimension getMaximumSize() {
        return new java.awt.Dimension(Integer.MAX_VALUE, getPreferredSize().height);
    }

    void applyTheme() {
        refreshTheme();
        titleLabel.setForeground(color(status));
        resolutionLabel.setForeground(ThemeColors.secondaryText(ThemeColors.surface()));
        for (JLabel item : bodyLabels) {
            item.setForeground(ThemeColors.foreground());
        }
        repaint();
    }

    void applyFont(java.awt.Font font) {
        if (font == null) {
            return;
        }
        titleLabel.setFont(UiTokens.label(font));
        resolutionLabel.setFont(UiTokens.caption(font));
        for (JLabel item : bodyLabels) {
            item.setFont(font);
        }
        for (Component child : actions.getComponents()) {
            if (child instanceof JButton button) {
                button.setFont(UiTokens.caption(font));
            }
        }
        revalidate();
        repaint();
    }

    private JLabel label(String text) {
        JLabel label = new JLabel("<html>" + escape(text).replace("\n", "<br>") + "</html>");
        label.setForeground(ThemeColors.foreground());
        label.setAlignmentX(Component.LEFT_ALIGNMENT);
        bodyLabels.add(label);
        return label;
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static String stripNeedsUserLines(String summary) {
        StringBuilder sb = new StringBuilder();
        for (String line : summary.split("\\R")) {
            if (!line.startsWith("NEEDS USER:")) {
                if (sb.length() > 0) {
                    sb.append('\n');
                }
                sb.append(line);
            }
        }
        return sb.toString();
    }

    private static List<String> needsUserLines(List<String> summaries) {
        List<String> result = new ArrayList<>();
        for (String summary : summaries) {
            for (String line : summary.split("\\R")) {
                if (line.startsWith("NEEDS USER:")) {
                    result.add(line);
                }
            }
        }
        return result;
    }

    private static String title(FixResult.Status status) {
        return switch (status) {
            case ALREADY_PASSING -> "Already passing";
            case FIXED -> "Plan passes";
            case PARTLY_FIXED -> "Partly fixed";
            case NOT_FIXED -> "Couldn't fix it";
            case CANCELLED -> "Make it pass cancelled";
            case NOTHING_RAN -> "No requests ran";
        };
    }

    private static java.awt.Color color(FixResult.Status status) {
        return switch (status) {
            case ALREADY_PASSING, FIXED -> ThemeColors.success();
            case PARTLY_FIXED -> ThemeColors.warning();
            case NOT_FIXED, CANCELLED, NOTHING_RAN -> ThemeColors.error();
        };
    }
}
