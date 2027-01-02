package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.CancellationException;
import java.util.function.Consumer;
import java.util.function.Supplier;

import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.ListSelectionModel;
import javax.swing.SwingWorker;

import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.qainsights.jmeter.ai.gui.ds.DsScrollPane;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.load.WorkloadPlan;
import org.qainsights.jmeter.ai.load.WorkloadPreflight;
import org.qainsights.jmeter.ai.load.WorkloadShape;
import org.qainsights.jmeter.ai.load.WorkloadPreflight.Finding;
import org.qainsights.jmeter.ai.telemetry.Telemetry;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;

final class WorkloadPreflightPanel extends JPanel {
    // EDT only. Remember checks across dialog openings without retaining closed plans.
    private static final Map<JMeterTreeNode, CheckScope> lastChecks = new WeakHashMap<>();
    private CheckScope scope;

    record CheckScope(WorkloadShape shape, boolean distributed) {
        String description() {
            return shape + (distributed ? " with remote generators" : " with one local generator");
        }
    }

    private final QuietButton checkButton = new QuietButton("Check plan", QuietButton.Kind.TONAL).compact();
    private final QuietButton selectButton = new QuietButton("Select in plan", QuietButton.Kind.OUTLINED).compact();
    private final JTextArea status = textArea("Preflight status", 2);
    private final JTextArea detail = textArea("Finding", 5);
    private final JTextArea navigationNote = textArea("Select in plan", 2);
    private final JList<Finding> findings = new JList<>();
    private final JPanel results = new JPanel(new BorderLayout(0, UiTokens.SPACE_2));
    private final Supplier<WorkloadPreflight.Inspection> prepare;
    private SwingWorker<List<Finding>, Void> worker;
    private long requestId;
    private boolean available;
    private boolean checked;
    private boolean completedCheck;
    private JMeterTreeNode group;
    private final JScrollPane listScroll = new JScrollPane(findings);
    private final JScrollPane detailScroll = new JScrollPane(detail);

    WorkloadPreflightPanel(Supplier<WorkloadPreflight.Inspection> prepare, Consumer<Finding> select) {
        super(new BorderLayout(0, UiTokens.SPACE_2));
        this.prepare = prepare;
        setOpaque(false);
        JPanel header = new JPanel(new BorderLayout(UiTokens.SPACE_2, 0));
        header.setOpaque(false);
        header.add(status, BorderLayout.CENTER);
        header.add(checkButton, BorderLayout.EAST);
        add(header, BorderLayout.NORTH);
        findings.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        findings.setVisibleRowCount(4);
        findings.setFixedCellWidth(0);
        findings.setCellRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                           boolean selected, boolean focused) {
                super.getListCellRendererComponent(list, value, index, selected, focused);
                if (!selected && value instanceof Finding finding) {
                    setForeground(finding.severity() == WorkloadPreflight.Severity.WARNING
                            ? ThemeColors.warning() : ThemeColors.secondaryText());
                }
                setBorder(BorderFactory.createEmptyBorder(UiTokens.SPACE_1, UiTokens.SPACE_2,
                        UiTokens.SPACE_1, UiTokens.SPACE_2));
                return this;
            }
        });
        findings.addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) {
                Finding finding = findings.getSelectedValue();
                detail.setText(finding == null ? "" : finding.elementPath() + "\n\n" + finding.detail());
                detail.setCaretPosition(0);
                selectButton.setEnabled(finding != null && checked);
            }
        });
        listScroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        results.setOpaque(false);
        results.add(listScroll, BorderLayout.NORTH);
        detailScroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        detailScroll.setBorder(null);
        detailScroll.setOpaque(false);
        detailScroll.getViewport().setOpaque(false);
        results.add(detailScroll, BorderLayout.CENTER);
        JPanel actions = new JPanel(new BorderLayout());
        actions.setOpaque(false);
        navigationNote.setText("Select in plan closes the designer without applying workload changes.");
        actions.add(navigationNote, BorderLayout.CENTER);
        actions.add(selectButton, BorderLayout.EAST);
        results.add(actions, BorderLayout.SOUTH);
        results.setVisible(false);
        add(results, BorderLayout.CENTER);
        selectButton.setEnabled(false);
        selectButton.addActionListener(event -> {
            Finding finding = findings.getSelectedValue();
            if (checked && finding != null) {
                select.accept(finding);
            }
        });
        checkButton.addActionListener(event -> check());
        refreshTheme();
    }

    void setTarget(JMeterTreeNode target, WorkloadPlan plan) {
        group = target;
        available = plan != null && group != null;
        checkButton.setEnabled(available && worker == null);
        scope = available ? new CheckScope(plan.shapeConfig().shape(),
                plan.agents() > 1 || !plan.generatorHosts().isEmpty()) : null;
        CheckScope previous = lastChecks.get(group);
        checkButton.setText(isRecheck() ? "Recheck" : "Check plan");
        if (previous == null) {
            status.setText("Check CSV files, listeners and timers locally before a run.");
        } else if (isRecheck()) {
            status.setText("Check this Thread Group again after edits.");
        } else {
            status.setText("To recheck, choose " + previous.description() + ".");
        }
        checkButton.setToolTipText(available ? "Read-only checks for the selected Thread Group"
                : "Enter a valid workload target first");
    }

    private boolean isRecheck() {
        return scope != null && scope.equals(lastChecks.get(group));
    }

    void invalidateResults() {
        requestId++;
        if (worker != null) {
            worker.cancel(true);
            worker = null;
        }
        status.setForeground(ThemeColors.secondaryText());
        checked = false;
        results.setVisible(false);
        selectButton.setEnabled(false);
        revalidate();
        repaint();
    }

    boolean completedCheck() {
        return completedCheck;
    }

    static String summary(long warnings, long unverified) {
        if (warnings == 0 && unverified == 0) {
            return "No findings in local checks. Actual load still needs a test run.";
        }
        String count = warnings + (warnings == 1 ? " warning" : " warnings");
        if (unverified == 0) {
            return count;
        }
        return (warnings == 0 ? "" : count + ", ") + unverified + " not verified";
    }

    private void check() {
        if (!available || group == null || worker != null) {
            return;
        }
        WorkloadPreflight.Inspection inspection;
        try {
            inspection = prepare.get();
        } catch (RuntimeException e) {
            status.setText("Could not prepare the checks. Reopen the designer and try again.");
            return;
        }
        long id = ++requestId;
        status.setForeground(ThemeColors.secondaryText());
        checked = true;
        results.setVisible(false);
        selectButton.setEnabled(false);
        status.setText("Checking local file metadata and plan settings. No test is running.");
        checkButton.setText("Checking...");
        checkButton.setEnabled(false);
        worker = new SwingWorker<>() {
            @Override
            protected List<Finding> doInBackground() {
                return inspection.run();
            }

            @Override
            protected void done() {
                if (id != requestId) {
                    return;
                }
                worker = null;
                checkButton.setText(isRecheck() ? "Recheck" : "Check plan");
                checkButton.setEnabled(available);
                try {
                    List<Finding> result = get();
                    findings.setListData(result.toArray(Finding[]::new));
                    long warnings = result.stream()
                            .filter(finding -> finding.severity() == WorkloadPreflight.Severity.WARNING).count();
                    status.setText(summary(warnings, result.size() - warnings));
                    status.setForeground(result.isEmpty() ? ThemeColors.success() : ThemeColors.foreground());
                    findings.setVisibleRowCount(Math.min(4, result.size()));
                    results.setVisible(!result.isEmpty());
                    if (!result.isEmpty()) {
                        findings.setSelectedIndex(0);
                    }
                    completedCheck = true;
                    checkButton.setText("Recheck");
                    Telemetry.record(TelemetryFeature.LOAD_PREFLIGHT_CHECKED);
                    if (scope.equals(lastChecks.put(group, scope))) {
                        Telemetry.record(TelemetryFeature.LOAD_PREFLIGHT_RECHECKED);
                    }
                    if (result.isEmpty()) {
                        Telemetry.record(TelemetryFeature.LOAD_PREFLIGHT_CLEAR);
                    }
                } catch (CancellationException e) {
                    status.setText("Check cancelled. Check plan again.");
                } catch (Exception e) {
                    status.setText("Check could not finish. No readiness verdict is available. Try again.");
                }
                revalidate();
                repaint();
            }
        };
        worker.execute();
    }

    void refreshTheme() {
        DsScrollPane.style(listScroll);
        DsScrollPane.style(detailScroll, false);
        for (JTextArea area : List.of(status, detail, navigationNote)) {
            area.setFont(new javax.swing.JLabel().getFont());
            area.setForeground(ThemeColors.secondaryText());
        }
        findings.setBackground(ThemeColors.elevatedSurface());
        findings.setForeground(ThemeColors.foreground());
        findings.setFixedCellHeight(findings.getFontMetrics(findings.getFont()).getHeight() + UiTokens.SPACE_2);
    }

    private static JTextArea textArea(String name, int rows) {
        JTextArea area = new JTextArea(rows, 16);
        area.getAccessibleContext().setAccessibleName(name);
        WorkloadDesignerDialog.tabLeaves(area);
        area.setEditable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setOpaque(false);
        area.setForeground(ThemeColors.secondaryText());
        area.setMinimumSize(new Dimension(0, 0));
        area.setBorder(null);
        ((javax.swing.text.DefaultCaret) area.getCaret())
                .setUpdatePolicy(javax.swing.text.DefaultCaret.NEVER_UPDATE);
        return area;
    }
}
