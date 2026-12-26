package org.qainsights.jmeter.ai.gui.desktop;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.util.Enumeration;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.TestPlanListener;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.samplers.Sampler;
import org.qainsights.jmeter.ai.gui.ds.*;
import org.qainsights.jmeter.ai.smoke.SmokeRunEvents;
import org.qainsights.jmeter.ai.smoke.SmokeRunSnapshot;

import static org.qainsights.jmeter.ai.gui.theme.UiTokens.*;

final class LastRunPanel extends JPanel {
    private final JTree tree;
    private final DsButton header = new DsButton("Last run", DsButton.Kind.GHOST).compact();
    private final DefaultTableModel data = new DefaultTableModel(
            new String[]{"Request", "Samples", "Median", "p95", "p99", "Max", "Errors"}, 0) {
        @Override public boolean isCellEditable(int row, int column) { return false; }
    };
    private final JTable table = new JTable(data);
    private final JScrollPane scroll = new JScrollPane(table);
    private SmokeRunEvents.Subscription events;
    private SmokeRunSnapshot run;
    private boolean expanded = true;
    private final TestPlanListener plans = new TestPlanListener() {
        @Override public void beforeTestPlanCleared() { }
        @Override public void afterTestPlanCleared() { }
        @Override public void testPlanLoaded() {
            // clearTestPlan emits this with a null path during a reload.
            // Compare once JMeter has restored the path on the same EDT turn.
            SwingUtilities.invokeLater(LastRunPanel.this::checkPlan);
        }
    };

    LastRunPanel(JTree tree) {
        super(new BorderLayout());
        this.tree = tree;
        setVisible(false);
        header.setHorizontalAlignment(SwingConstants.LEADING);
        header.addActionListener(event -> {
            expanded = !expanded;
            updateHeader();
        });
        add(header, BorderLayout.NORTH);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.getSelectionModel().addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting() && run != null && table.getSelectedRow() >= 0) {
                navigate(run.samplers().get(table.convertRowIndexToModel(table.getSelectedRow())));
            }
        });
        table.getAccessibleContext().setAccessibleName("Last run, select a request to locate it in the test plan");
        add(scroll);
        // The panel belongs to the frame. Keep its snapshot current even
        // when the user hides the table or switches to classic for a run.
        events = SmokeRunEvents.subscribe(snapshot -> SwingUtilities.invokeLater(() -> {
            var completed = snapshot.afterFirstSave();
            if (events != null && completed.plan().matchesOpenPlan()) {
                run = completed;
                if (getParent() != null) render();
            }
        }));
        GuiPackage.getInstance().addTestPlanListener(plans);
    }

    void attach(Appearance style) {
        // This panel is detached while the host swaps UI delegates.
        SwingUtilities.updateComponentTreeUI(this);
        DsTable.style(table);
        DsScrollPane.style(scroll);
        table.setRowHeight(style.rowHeight());
        table.getColumnModel().getColumn(0).setPreferredWidth(WELCOME_MIN_WIDTH);
        checkPlan();
        render();
    }

    void close() {
        GuiPackage.getInstance().removeTestPlanListener(plans);
        if (events != null) events.close();
        events = null;
    }

    private void checkPlan() {
        if (run == null) return;
        run = run.afterFirstSave();
        if (!run.plan().matchesOpenPlan()) {
            run = null;
            setVisible(false);
        }
    }

    private void render() {
        data.setRowCount(0);
        if (run == null || run.samplers().isEmpty()) {
            setVisible(false);
            return;
        }
        for (var sampler : run.samplers()) {
            var latency = sampler.latency();
            var percentiles = latency.percentiles();
            data.addRow(new Object[]{sampler.label(), sampler.samples(),
                    latency.medianMillis().isPresent() ? millis(latency.medianMillis().getAsLong()) : "—",
                    percentiles.map(p -> millis(p.p95Millis())).orElse("—"),
                    percentiles.map(p -> millis(p.p99Millis())).orElse("—"),
                    latency.maxMillis().isPresent() ? millis(latency.maxMillis().getAsLong()) : "—",
                    sampler.jmeterErrors()});
        }
        scroll.setPreferredSize(new Dimension(0, table.getRowHeight() * (1 + Math.min(4, data.getRowCount())) + SPACE_2));
        updateHeader();
        setVisible(true);
    }

    private static String millis(long value) {
        return value + " ms";
    }

    private void updateHeader() {
        header.setText(String.format("%s Last run     %,d samples     %.2f%% errors",
                expanded ? "−" : "+", run.samples(), run.errorRate() * 100));
        scroll.setVisible(expanded);
        revalidate();
    }

    private void navigate(SmokeRunSnapshot.Sampler sampler) {
        if (run == null || !run.plan().matchesOpenPlan()) return;
        var root = (DefaultMutableTreeNode) tree.getModel().getRoot();
        Enumeration<?> nodes = root.preorderEnumeration();
        TreePath match = null;
        while (nodes.hasMoreElements()) {
            if (nodes.nextElement() instanceof JMeterTreeNode node && node.getTestElement() instanceof Sampler
                    && sampler.matchesName(node.getName())) {
                if (match != null) {
                    DsToast.info(this, "Multiple requests match this sample. Select one in the test plan.");
                    return;
                }
                match = new TreePath(node.getPath());
            }
        }
        if (match == null) {
            DsToast.info(this, "No request in this plan matches the sample label.");
            return;
        }
        tree.setSelectionPath(match);
        tree.scrollPathToVisible(match);
    }
}
