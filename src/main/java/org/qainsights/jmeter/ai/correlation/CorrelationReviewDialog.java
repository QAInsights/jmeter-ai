package org.qainsights.jmeter.ai.correlation;

import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.qainsights.jmeter.ai.gui.ds.DsButton;
import org.qainsights.jmeter.ai.gui.ds.DsDialog;
import org.qainsights.jmeter.ai.gui.ds.DsPopup;
import org.qainsights.jmeter.ai.gui.ds.DsScrollPane;
import org.qainsights.jmeter.ai.gui.ds.DsTable;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import javax.swing.tree.TreeNode;
import javax.swing.tree.TreePath;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import org.qainsights.jmeter.ai.telemetry.Telemetry;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;

public class CorrelationReviewDialog extends DsDialog {

    private static final Logger log = LoggerFactory.getLogger(CorrelationReviewDialog.class);

    private List<CorrelationCandidate> candidates = new ArrayList<>();
    private CandidateTableModel tableModel;
    private JTable table;
    private JLabel statusLabel;
    private JLabel detailLabel;
    private JLabel timerLabel;
    private JButton correlateBtn;
    private JButton loadJtlBtn;
    private JButton cancelBtn;
    private JButton selectAllBtn;
    private JButton deselectAllBtn;
    private JButton applyBtn;
    private JProgressBar progressBar;
    private javax.swing.Timer elapsedTimer;
    private long startTime;
    private boolean timeoutWarned;
    private CorrelationEngine activeEngine;
    private SwingWorker<List<CorrelationCandidate>, Void> activeWorker;

    public CorrelationReviewDialog(Frame owner) {
        super(owner,
                "Correlation Studio",
                "Detect dynamic tokens and apply extractors across samplers",
                null,
                false,
                true);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setSize(1000, 560);
        setMinimumSize(new Dimension(720, 420));
        setLocationRelativeTo(owner);

        JPanel root = new JPanel(new BorderLayout(0, UiTokens.SPACE_2));
        root.setOpaque(false);
        root.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_3, UiTokens.SPACE_4, UiTokens.SPACE_3, UiTokens.SPACE_4));

        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT, UiTokens.SPACE_2, 0));
        top.setOpaque(false);
        correlateBtn = new DsButton("Run & Correlate", DsButton.Kind.PRIMARY).compact();
        loadJtlBtn = new DsButton("Load JTL", DsButton.Kind.OUTLINED).compact();
        cancelBtn = new DsButton("Stop", DsButton.Kind.DANGER).compact();
        cancelBtn.setVisible(false);
        progressBar = new JProgressBar();
        progressBar.setIndeterminate(false);
        progressBar.setVisible(false);
        progressBar.setPreferredSize(new Dimension(150, 20));
        timerLabel = new JLabel("");
        timerLabel.setFont(UiTokens.mono(timerLabel.getFont()));
        timerLabel.setForeground(ThemeColors.secondaryText());
        timerLabel.setVisible(false);
        timerLabel.setPreferredSize(new Dimension(60, 22));

        correlateBtn.addActionListener(e -> runCorrelation());
        loadJtlBtn.addActionListener(e -> loadJtl());
        cancelBtn.addActionListener(e -> cancelActiveRun());

        top.add(correlateBtn);
        top.add(loadJtlBtn);
        top.add(cancelBtn);
        top.add(progressBar);
        top.add(timerLabel);
        root.add(top, BorderLayout.NORTH);

        tableModel = new CandidateTableModel();
        table = DsTable.style(new JTable(tableModel));
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.getColumnModel().getColumn(0).setMaxWidth(40);
        table.getColumnModel().getColumn(1).setPreferredWidth(200);
        table.getColumnModel().getColumn(2).setPreferredWidth(100);
        table.getColumnModel().getColumn(3).setPreferredWidth(60);
        table.getColumnModel().getColumn(4).setPreferredWidth(300);
        table.getColumnModel().getColumn(5).setPreferredWidth(150);
        table.getColumnModel().getColumn(6).setPreferredWidth(60);

        table.getSelectionModel().addListSelectionListener(e -> {
            if (e.getValueIsAdjusting()) return;
            updateDetail();
        });

        JPopupMenu rowMenu = new JPopupMenu();
        JMenuItem approveItem = new JMenuItem("Approve");
        JMenuItem rejectItem = new JMenuItem("Mark as Pending");
        JMenuItem goToItem = new JMenuItem("Go to Sampler");
        approveItem.addActionListener(e -> setRowStatus(CorrelationCandidate.Status.APPROVED));
        rejectItem.addActionListener(e -> setRowStatus(CorrelationCandidate.Status.PENDING));
        goToItem.addActionListener(e -> goToSampler());
        rowMenu.add(approveItem);
        rowMenu.add(rejectItem);
        rowMenu.add(goToItem);
        DsPopup.styleMenu(rowMenu);
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                showRowMenu(e);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                showRowMenu(e);
            }

            private void showRowMenu(MouseEvent e) {
                if (!e.isPopupTrigger()) return;
                int row = table.rowAtPoint(e.getPoint());
                if (row >= 0) {
                    table.setRowSelectionInterval(row, row);
                    DsPopup.styleMenu(rowMenu);
                    rowMenu.show(table, e.getX(), e.getY());
                    e.consume();
                }
            }
        });
        tableModel.addTableModelListener(e -> updateActionStates());

        root.add(DsScrollPane.style(new JScrollPane(table)), BorderLayout.CENTER);

        JPanel bottom = new JPanel(new BorderLayout(UiTokens.SPACE_3, 0));
        bottom.setOpaque(false);
        JPanel statusPanel = new JPanel(new BorderLayout(0, 2));
        statusPanel.setOpaque(false);
        statusLabel = new JLabel("Click 'Run & Correlate' to replay the test plan, or 'Load JTL' to use an existing results file.");
        statusLabel.setFont(UiTokens.caption(statusLabel.getFont()));
        statusLabel.setForeground(ThemeColors.secondaryText());
        detailLabel = new JLabel("");
        detailLabel.setFont(UiTokens.caption(detailLabel.getFont()));
        detailLabel.setForeground(ThemeColors.success());
        statusPanel.add(statusLabel, BorderLayout.NORTH);
        statusPanel.add(detailLabel, BorderLayout.SOUTH);
        bottom.add(statusPanel, BorderLayout.CENTER);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, UiTokens.SPACE_2, 0));
        buttons.setOpaque(false);
        selectAllBtn = new DsButton("Select All", DsButton.Kind.GHOST).compact();
        deselectAllBtn = new DsButton("Deselect All", DsButton.Kind.GHOST).compact();
        applyBtn = new DsButton("Apply Approved", DsButton.Kind.PRIMARY).compact();

        selectAllBtn.addActionListener(e -> setAllApproved(true));
        deselectAllBtn.addActionListener(e -> setAllApproved(false));
        applyBtn.addActionListener(e -> applyCorrelation());

        buttons.add(selectAllBtn);
        buttons.add(deselectAllBtn);
        buttons.add(applyBtn);
        bottom.add(buttons, BorderLayout.EAST);
        root.add(bottom, BorderLayout.SOUTH);
        bodyPanel().add(root, BorderLayout.CENTER);

        updateActionStates();
        getRootPane().setDefaultButton(applyBtn);
        table.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                .put(KeyStroke.getKeyStroke("ENTER"), "applyApproved");
        table.getActionMap().put("applyApproved", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (applyBtn.isEnabled()) {
                    applyBtn.doClick();
                }
            }
        });
    }

    private void cancelActiveRun() {
        if (activeEngine != null) {
            activeEngine.cancel();
            cancelBtn.setEnabled(false);
            statusLabel.setText(" Stopping correlation…");
        }
    }

    @Override
    public void dispose() {
        if (activeWorker != null) {
            cancelActiveRun();
            activeWorker = null;
            activeEngine = null;
            stopTimer();
        }
        super.dispose();
    }

    private void runCorrelation() {
        Telemetry.record(TelemetryFeature.CORRELATION_RUN);
        CorrelationEngine engine = new CorrelationEngine();
        startRun(engine, engine::runAndCorrelate, "Correlation failed");
    }

    private void loadJtl() {
        JFileChooser chooser = new JFileChooser();
        chooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("JTL Files (*.jtl)", "jtl"));
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        File file = chooser.getSelectedFile();
        CorrelationEngine engine = new CorrelationEngine();
        startRun(engine, () -> engine.correlateFromJtl(file.toPath()), "Failed to process JTL");
    }

    private void startRun(CorrelationEngine engine, Callable<List<CorrelationCandidate>> work, String errorMessage) {
        activeEngine = engine;
        startTimer();
        SwingWorker<List<CorrelationCandidate>, Void> worker = new SwingWorker<>() {
            @Override
            protected List<CorrelationCandidate> doInBackground() throws Exception {
                return work.call();
            }

            @Override
            protected void done() {
                if (activeWorker != this) {
                    return;
                }
                boolean stopping = !cancelBtn.isEnabled();
                activeWorker = null;
                activeEngine = null;
                stopTimer();
                if (stopping) {
                    statusLabel.setText(" Correlation stopped.");
                    return;
                }
                try {
                    updateResults(get());
                } catch (Exception ex) {
                    Throwable cause = ex instanceof ExecutionException ? ex.getCause() : ex;
                    if (cause instanceof CancellationException) {
                        statusLabel.setText(" Correlation stopped.");
                        return;
                    }
                    log.error(errorMessage, cause);
                    JOptionPane.showMessageDialog(CorrelationReviewDialog.this,
                            errorMessage + ": " + cause.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
                }
            }
        };
        activeWorker = worker;
        worker.execute();
    }

    void updateResults(List<CorrelationCandidate> newCandidates) {
        this.candidates = newCandidates;
        tableModel.setData(newCandidates);
        updateActionStates();
        statusLabel.setText(newCandidates.isEmpty()
                ? " No dynamic values found. Try a longer test, or adjust correlation patterns in your JMeter properties."
                : " " + newCandidates.size() + " candidates found. Review and approve, then click 'Apply Approved'.");
    }

    private void updateActionStates() {
        long approved = candidates.stream()
                .filter(c -> c.getStatus() == CorrelationCandidate.Status.APPROVED)
                .count();
        selectAllBtn.setEnabled(!candidates.isEmpty());
        deselectAllBtn.setEnabled(approved > 0);
        applyBtn.setEnabled(approved > 0);
        applyBtn.setText(approved > 0 ? "Apply Approved (" + approved + ")" : "Apply Approved");
    }

    private void startTimer() {
        setRunning(true);
        startTime = System.currentTimeMillis();
        timeoutWarned = false;
        timerLabel.setVisible(true);
        timerLabel.setForeground(ThemeColors.foreground());
        if (elapsedTimer != null) elapsedTimer.stop();
        elapsedTimer = new javax.swing.Timer(500, e -> {
            long elapsed = (System.currentTimeMillis() - startTime) / 1000;
            timerLabel.setText(String.format("%d:%02d", elapsed / 60, elapsed % 60));
            if (elapsed >= 120 && !timeoutWarned && cancelBtn.isEnabled()) {
                timeoutWarned = true;
                timerLabel.setForeground(ThemeColors.error());
                SwingUtilities.invokeLater(() -> {
                    if (e.getSource() == elapsedTimer && activeWorker != null && cancelBtn.isEnabled()) {
                        JOptionPane.showMessageDialog(CorrelationReviewDialog.this,
                                "Execution is taking longer than expected (2+ minutes).\n\n" +
                                        "Tip: Cancel and instead run your test plan directly in JMeter,\n" +
                                        "save results as XML JTL, then use 'Load JTL' to correlate.",
                                "Still Running", JOptionPane.WARNING_MESSAGE);
                    }
                });
            }
        });
        elapsedTimer.start();
    }

    private void stopTimer() {
        setRunning(false);
        if (elapsedTimer != null) {
            elapsedTimer.stop();
            elapsedTimer = null;
        }
        timerLabel.setVisible(false);
    }

    private void setRunning(boolean running) {
        correlateBtn.setEnabled(!running);
        loadJtlBtn.setEnabled(!running);
        cancelBtn.setVisible(running);
        cancelBtn.setEnabled(running);
        progressBar.setIndeterminate(running);
        progressBar.setVisible(running);
    }

    private void setAllApproved(boolean approved) {
        CorrelationCandidate.Status st = approved ? CorrelationCandidate.Status.APPROVED : CorrelationCandidate.Status.PENDING;
        for (CorrelationCandidate c : candidates) c.setStatus(st);
        tableModel.fireTableDataChanged();
    }

    private void setRowStatus(CorrelationCandidate.Status status) {
        int row = table.getSelectedRow();
        if (row >= 0) {
            candidates.get(row).setStatus(status);
            tableModel.fireTableRowsUpdated(row, row);
        }
    }

    private void updateDetail() {
        int row = table.getSelectedRow();
        if (row < 0 || row >= candidates.size()) {
            detailLabel.setText("");
            return;
        }
        CorrelationCandidate c = candidates.get(row);
        List<String> targets = c.getTargetSamplerNames();
        if (targets.isEmpty()) {
            detailLabel.setText("Not used in later samplers; this value will be skipped.");
            detailLabel.setForeground(ThemeColors.error());
        } else {
            detailLabel.setText("Replaces in: " + String.join(", ", targets));
            detailLabel.setForeground(ThemeColors.success());
        }
    }

    private void goToSampler() {
        int row = table.getSelectedRow();
        if (row < 0 || row >= candidates.size()) {
            return;
        }
        
        GuiPackage guiPackage = GuiPackage.getInstance();
        if (guiPackage == null) {
            log.warn("GuiPackage not available");
            return;
        }
        
        CorrelationCandidate candidate = candidates.get(row);
        String samplerName = candidate.getSourceSamplerName();
        
        JMeterTreeNode root = (JMeterTreeNode) guiPackage.getTreeModel().getRoot();
        JMeterTreeNode targetNode = findNode(root, samplerName);
        
        if (targetNode != null) {
            JTree jTree = guiPackage.getTreeListener().getJTree();
            TreePath path = new TreePath(targetNode.getPath());
            
            if (targetNode.getParent() instanceof JMeterTreeNode) {
                jTree.expandPath(new TreePath(((JMeterTreeNode) targetNode.getParent()).getPath()));
            }
            
            jTree.setSelectionPath(path);
            jTree.scrollPathToVisible(path);
            
            guiPackage.getMainFrame().toFront();
            guiPackage.getMainFrame().requestFocus();
        } else {
            log.warn("Sampler '{}' not found in test plan tree", samplerName);
            JOptionPane.showMessageDialog(this,
                    "Sampler '" + samplerName + "' not found in the test plan.",
                    "Navigation Failed", JOptionPane.WARNING_MESSAGE);
        }
    }

    private JMeterTreeNode findNode(JMeterTreeNode node, String name) {
        if (node.getName().equals(name)) return node;
        if (name.contains("/") && node.getName().equals(name.substring(name.lastIndexOf('/') + 1))) return node;
        for (int i = 0; i < node.getChildCount(); i++) {
            TreeNode child = node.getChildAt(i);
            if (child instanceof JMeterTreeNode) {
                JMeterTreeNode found = findNode((JMeterTreeNode) child, name);
                if (found != null) return found;
            }
        }
        return null;
    }

    private void applyCorrelation() {
        CorrelationInjector injector = new CorrelationInjector();
        int count = injector.apply(candidates);
        if (count > 0) {
            Telemetry.record(TelemetryFeature.CORRELATION_APPLY);
        }
        JOptionPane.showMessageDialog(this, "Applied " + count + " correlation extractors to the test plan.", "Correlation Applied", JOptionPane.INFORMATION_MESSAGE);
    }

    private static class CandidateTableModel extends AbstractTableModel {
        private final String[] cols = {"", "Sampler", "Variable", "Type", "Expression", "Source", "Used In"};
        private List<CorrelationCandidate> data = new ArrayList<>();

        void setData(List<CorrelationCandidate> d) {
            this.data = d;
            fireTableDataChanged();
        }

        @Override
        public int getRowCount() {
            return data.size();
        }

        @Override
        public int getColumnCount() {
            return cols.length;
        }

        @Override
        public String getColumnName(int c) {
            return cols[c];
        }

        @Override
        public Class<?> getColumnClass(int c) {
            return c == 0 ? Boolean.class : String.class;
        }

        @Override
        public boolean isCellEditable(int r, int c) {
            return c == 0;
        }

        @Override
        public void setValueAt(Object v, int r, int c) {
            if (c == 0 && v instanceof Boolean) {
                data.get(r).setStatus((Boolean) v ? CorrelationCandidate.Status.APPROVED : CorrelationCandidate.Status.PENDING);
                fireTableCellUpdated(r, c);
            }
        }

        @Override
        public Object getValueAt(int r, int c) {
            CorrelationCandidate cc = data.get(r);
            switch (c) {
                case 0:
                    return cc.getStatus() == CorrelationCandidate.Status.APPROVED;
                case 1:
                    return cc.getSourceSamplerName();
                case 2:
                    return cc.getVariableName();
                case 3:
                    return cc.getExtractorType();
                case 4:
                    return cc.getExtractionPattern();
                case 5:
                    return cc.getSourceLocation();
                case 6:
                    return cc.getUsageCount();
                default:
                    return "";
            }
        }
    }
}
