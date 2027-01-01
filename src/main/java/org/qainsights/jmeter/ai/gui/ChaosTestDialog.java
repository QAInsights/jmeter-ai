package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.datatransfer.StringSelection;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.ScrollPaneConstants;
import javax.swing.Scrollable;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jorphan.gui.JMeterUIDefaults;
import org.qainsights.jmeter.ai.chaos.BreakingPoint;
import org.qainsights.jmeter.ai.chaos.ChaosApp;
import org.qainsights.jmeter.ai.chaos.ChaosException;
import org.qainsights.jmeter.ai.chaos.ChaosExplanation;
import org.qainsights.jmeter.ai.chaos.ChaosLevels;
import org.qainsights.jmeter.ai.chaos.ChaosMesh;
import org.qainsights.jmeter.ai.chaos.ChaosPlan;
import org.qainsights.jmeter.ai.chaos.ChaosPolicy;
import org.qainsights.jmeter.ai.chaos.ChaosRequest;
import org.qainsights.jmeter.ai.chaos.ChaosReview;
import org.qainsights.jmeter.ai.chaos.ChaosSla;
import org.qainsights.jmeter.ai.chaos.ChaosTest;
import org.qainsights.jmeter.ai.chaos.ChaosVerdict;
import org.qainsights.jmeter.ai.chaos.GuiLoadRun;
import org.qainsights.jmeter.ai.chaos.LoadCheck;
import org.qainsights.jmeter.ai.chaos.LoadRun;
import org.qainsights.jmeter.ai.chaos.RemoteLoadRun;
import org.qainsights.jmeter.ai.gui.ds.DsButton;
import org.qainsights.jmeter.ai.gui.ds.DsCard;
import org.qainsights.jmeter.ai.gui.ds.DsConfirm;
import org.qainsights.jmeter.ai.gui.ds.DsDialog;
import org.qainsights.jmeter.ai.gui.ds.DsPill;
import org.qainsights.jmeter.ai.gui.ds.DsScrollPane;
import org.qainsights.jmeter.ai.gui.ds.DsTable;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.smoke.RunPhasesSnapshot;
import org.qainsights.jmeter.ai.telemetry.Telemetry;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;
import org.qainsights.jmeter.ai.utils.AiConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** The Chaos Test window: set up, review, run and read the verdict. One is open at a time. */
final class ChaosTestDialog extends DsDialog {

    private static final Logger log = LoggerFactory.getLogger(ChaosTestDialog.class);
    private static final int WIDTH = 760;
    private static final int HEIGHT = 720;
    private static final int NAME_COLUMN_WIDTH = 180;
    private static final int REFRESH_MILLIS = 1000;
    private static ChaosTestDialog open;

    private enum View { OFF, SETUP, REVIEW, RUN }

    private ChaosPolicy policy;
    private ChaosMesh mesh;
    /** The kubectl path captured when {@link #mesh} was built. Empty means PATH lookup. */
    private String meshKubectl = "";
    private final ChaosStyles styles = new ChaosStyles();
    private final ExecutorService cluster = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "chaos-cluster");
        thread.setDaemon(true);
        return thread;
    });
    private final CardLayout pages = new CardLayout();
    private final JPanel body = new JPanel(pages);
    private final JLabel clusterLabel = styles.caption("Checking the cluster...");
    private final JTextArea message = styles.text("", ThemeColors::error);
    private final ChaosSetupPanel setup;
    private final JPanel reviewPage = column();
    private final JPanel resultPage = column();
    private final ChaosChart chart = new ChaosChart();
    private final DsPill phasePill = new DsPill("Starting", DsPill.Tone.ACCENT);
    private final JLabel progress = styles.caption("");
    private final Timer refresh = new Timer(REFRESH_MILLIS, event -> showProgress());

    private final DsButton close = new DsButton("Close", DsButton.Kind.GHOST).compact();
    private final DsButton recheck = new DsButton("Check cluster again", DsButton.Kind.OUTLINED).compact();
    private final DsButton review = new DsButton("Review", DsButton.Kind.PRIMARY).compact();
    private final DsButton back = new DsButton("Back", DsButton.Kind.OUTLINED).compact();
    private final DsButton start = new DsButton("Start chaos test", DsButton.Kind.PRIMARY).compact();
    private final DsButton stop = new DsButton("Stop chaos", DsButton.Kind.DANGER).compact();
    private final DsButton again = new DsButton("New test", DsButton.Kind.OUTLINED).compact();
    private final DsButton copy = new DsButton("Copy results", DsButton.Kind.OUTLINED).compact();
    private final DsButton explain = new DsButton("Explain", DsButton.Kind.OUTLINED).compact();
    private final DsButton retry = new DsButton("Retry cleanup", DsButton.Kind.DANGER).compact();

    private View view = View.SETUP;
    private String context = "";
    private int request;
    private ChaosReview reviewed;
    private ChaosTest test;
    private ChaosVerdict verdict;

    /** Opens the window, or brings the open one to the front with the request filled in. */
    static void open(ChaosRequest request) {
        ChaosPolicy current = ChaosPolicy.fromProperties();
        String kubectl = AiConfig.getProperty(ChaosMesh.KUBECTL_KEY, "").trim();
        if (open != null && open.isDisplayable() && !open.running()
                && (!open.policy.equals(current) || !open.meshKubectl.equals(kubectl))) {
            // Settings may have changed since the window was built; rebuild so the new policy applies.
            open.dispose();
            open = null;
        }
        if (open == null || !open.isDisplayable()) {
            GuiPackage gui = GuiPackage.getInstance();
            open = new ChaosTestDialog(gui == null ? null : gui.getMainFrame(), current, new ChaosMesh());
        }
        open.prefill(request);
        open.setVisible(true);
        open.toFront();
    }

    ChaosTestDialog(Window owner, ChaosPolicy policy, ChaosMesh mesh) {
        super(owner, "Chaos Test", "Does the SLA hold when this breaks?", null, false, true);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent event) {
                handleCloseRequested();
            }
        });
        this.policy = policy;
        this.mesh = mesh;
        this.meshKubectl = AiConfig.getProperty(ChaosMesh.KUBECTL_KEY, "").trim();
        setup = new ChaosSetupPanel(styles, policy.namespaces().stream().sorted().toList(),
                ignored -> loadApps());

        body.setOpaque(false);
        body.add(scroll(offPage()), View.OFF.name());
        body.add(scroll(setupPage()), View.SETUP.name());
        body.add(scroll(reviewPage), View.REVIEW.name());
        body.add(scroll(runPage()), View.RUN.name());

        JPanel content = new JPanel(new BorderLayout(0, UiTokens.SPACE_3));
        content.setOpaque(false);
        content.setBorder(BorderFactory.createEmptyBorder(UiTokens.SPACE_4, UiTokens.SPACE_4, UiTokens.SPACE_3,
                UiTokens.SPACE_4));
        content.add(body, BorderLayout.CENTER);
        content.add(footer(), BorderLayout.SOUTH);
        bodyPanel().add(content, BorderLayout.CENTER);
        wire();

        show(policy.enabled() && !policy.namespaces().isEmpty() ? View.SETUP : View.OFF);
        if (view == View.SETUP) {
            checkCluster();
        }
        float scale = JMeterUIDefaults.INSTANCE.getScale();
        Rectangle screen = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        setMinimumSize(new Dimension(Math.min(560, screen.width), Math.min(420, screen.height)));
        setSize(Math.min(Math.round(WIDTH * scale), screen.width), Math.min(Math.round(HEIGHT * scale), screen.height));
        setLocationRelativeTo(owner);
    }

    private void wire() {
        close.addActionListener(event -> handleCloseRequested());
        recheck.addActionListener(event -> checkCluster());
        review.addActionListener(event -> review());
        back.addActionListener(event -> show(View.SETUP));
        start.addActionListener(event -> start(load()));
        stop.addActionListener(event -> stopTest());
        again.addActionListener(event -> show(View.SETUP));
        copy.addActionListener(event -> Toolkit.getDefaultToolkit().getSystemClipboard()
                .setContents(new StringSelection(report()), null));
        explain.addActionListener(event -> explain());
        retry.addActionListener(event -> retryCleanup());
    }

    private LoadRun load() {
        long p95Limit = reviewed.plan().sla().p95Millis();
        return reviewed.servers().isEmpty() ? new GuiLoadRun(reviewed.levels().total(), p95Limit)
                : new RemoteLoadRun(reviewed.servers(), reviewed.levels().total(), p95Limit);
    }

    private JComponent footer() {
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, UiTokens.SPACE_2, 0));
        left.setOpaque(false);
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, UiTokens.SPACE_2, 0));
        right.setOpaque(false);
        left.add(recheck);
        left.add(back);
        left.add(again);
        for (DsButton button : List.of(close, copy, explain, retry, stop, review, start)) {
            right.add(button);
        }
        JPanel footer = new JPanel(new BorderLayout());
        footer.setOpaque(false);
        footer.add(left, BorderLayout.WEST);
        footer.add(right, BorderLayout.EAST);
        return footer;
    }

    private JComponent offPage() {
        JPanel page = column();
        DsCard card = new DsCard(DsCard.Variant.SUBTLE, "Chaos testing is off", null);
        card.setBodyLayout(new BorderLayout(0, UiTokens.SPACE_3));
        card.body().add(styles.text("A chaos test breaks part of a running app on purpose. Turn it on in "
                + "Settings, list the namespaces where that is allowed, and come straight back.",
                ThemeColors::foreground), BorderLayout.NORTH);
        DsButton openSettings = new DsButton("Open Settings", DsButton.Kind.PRIMARY).compact();
        openSettings.addActionListener(event -> {
            SettingsLauncher.open(this, SettingsDialog.Section.CHAOS);
            SettingsLauncher.whenClosed(this::reconcileAfterSettings);
        });
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        actions.setOpaque(false);
        actions.add(openSettings);
        card.body().add(actions, BorderLayout.CENTER);
        page.add(card);
        return page;
    }

    private JComponent setupPage() {
        JPanel page = column();
        page.add(clusterLabel);
        page.add(gap());
        page.add(message);
        page.add(setup);
        for (Component child : page.getComponents()) {
            ((JComponent) child).setAlignmentX(LEFT_ALIGNMENT);
        }
        message.setVisible(false);
        return page;
    }

    private JComponent runPage() {
        JPanel head = new JPanel(new FlowLayout(FlowLayout.LEFT, UiTokens.SPACE_2, 0));
        head.setOpaque(false);
        head.add(phasePill);
        head.add(progress);
        head.setMaximumSize(new Dimension(Integer.MAX_VALUE, UiTokens.CONTROL_HEIGHT * 2));
        JPanel page = column();
        page.add(head);
        page.add(gap());
        page.add(resultPage);
        page.add(chart);
        for (Component child : page.getComponents()) {
            ((JComponent) child).setAlignmentX(LEFT_ALIGNMENT);
        }
        return page;
    }

    private void prefill(ChaosRequest wanted) {
        if (view == View.OFF || running()) {
            return;
        }
        show(View.SETUP);
        setup.prefill(wanted);
        say(wanted.unread().isEmpty() ? "" : "Not understood: \"" + wanted.unread() + "\". Check the settings below.");
        if (!context.isEmpty()) {
            loadApps();
        }
    }

    private void checkCluster() {
        if (!adoptSettings()) {
            return;
        }
        clusterLabel.setText("Checking the cluster...");
        ask(mesh::currentContext, name -> {
            context = name;
            clusterLabel.setText("Cluster: " + name);
            loadApps();
        });
    }

    private void loadApps() {
        if (!adoptSettings() || context.isEmpty()) {
            return;
        }
        String namespace = setup.namespace();
        String asked = context;
        ask(() -> mesh.apps(asked, namespace), (List<ChaosApp> apps) -> {
            setup.showApps(apps);
            if (apps.isEmpty()) {
                say("No labelled pods are running in '" + namespace + "'.");
            } else if (!setup.missingApp().isEmpty()) {
                say("'" + setup.missingApp() + "' is not running in '" + namespace + "'. Choose an app below.");
            }
        });
    }

    /** Runs a cluster call in the background. Only the latest call's answer is used. */
    private <T> void ask(Supplier<T> call, Consumer<T> onAnswer) {
        int mine = ++request;
        review.setEnabled(false);
        cluster.execute(() -> {
            T answer = null;
            String problem = null;
            try {
                answer = call.get();
            } catch (ChaosException | IllegalArgumentException e) {
                problem = e.getMessage();
            } catch (RuntimeException e) {
                log.error("Cluster call failed", e);
                problem = "Unexpected error: " + e.getMessage();
            }
            T result = answer;
            String failure = problem;
            SwingUtilities.invokeLater(() -> {
                if (mine != request) {
                    return;
                }
                review.setEnabled(true);
                if (failure == null) {
                    onAnswer.accept(result);
                } else {
                    if (context.isEmpty()) {
                        clusterLabel.setText("No cluster connection");
                    }
                    say(failure);
                }
            });
        });
    }

    private void say(String text) {
        message.setText(text);
        message.setVisible(!text.isEmpty());
        message.getParent().revalidate();
        message.getParent().repaint();
        if (!text.isEmpty()) {
            SwingUtilities.invokeLater(() -> ((JComponent) message.getParent())
                    .scrollRectToVisible(new Rectangle(0, 0, 1, 1)));
        }
    }

    private void review() {
        say("");
        if (!adoptSettings()) {
            return;
        }
        if (context.isEmpty()) {
            checkCluster();
            return;
        }
        ChaosLevels levels;
        try {
            levels = setup.levels(context);
        } catch (IllegalArgumentException e) {
            say(e.getMessage() + ".");
            return;
        }
        List<String> warnings = new ArrayList<>(LoadCheck.openPlan(levels.loadNeeded()));
        List<String> servers = setup.servers();
        if (!servers.isEmpty()) {
            warnings.add(LoadCheck.ON_SERVERS);
        }
        clusterLabel.setText("Checking permissions and matching pods...");
        ask(() -> ChaosReview.check(mesh, levels, servers), ready -> {
            reviewed = ready;
            showReview(warnings);
            clusterLabel.setText("Cluster: " + context);
            show(View.REVIEW);
        });
    }

    private void showReview(List<String> warnings) {
        ChaosPlan plan = reviewed.plan();
        reviewPage.removeAll();
        addCard(reviewPage, DsCard.Variant.SUBTLE, "What will happen",
                styles.text(String.join("\n", reviewed.facts(setup.faultName())),
                        ThemeColors::foreground));
        if (!plan.kind().reversible()) {
            addCard(reviewPage, DsCard.Variant.ERROR, "This cannot be undone", styles.text(
                    "The pods are killed once and at once. Stop chaos cannot bring them back: recovery depends on "
                            + "Kubernetes starting new ones.", ThemeColors::foreground));
        }
        if (!warnings.isEmpty()) {
            addCard(reviewPage, DsCard.Variant.WARNING, "Check the load", styles.text(String.join("\n", warnings),
                    ThemeColors::foreground));
        }
        JTextArea yaml = styles.style(ConnectorsDialog.wrappingText(reviewed.yaml()), UiTokens::mono,
                ThemeColors::foreground);
        yaml.setFocusable(true);
        yaml.getAccessibleContext().setAccessibleName("Experiment sent to the cluster");
        addCard(reviewPage, DsCard.Variant.SUBTLE, "Sent to the cluster", yaml);
    }

    private static void addCard(JPanel page, DsCard.Variant variant, String title, JComponent content) {
        DsCard card = new DsCard(variant, title, null);
        card.setBodyLayout(new BorderLayout());
        card.body().add(content, BorderLayout.CENTER);
        card.setAlignmentX(LEFT_ALIGNMENT);
        page.add(card);
        page.add(gap());
    }

    void start(LoadRun load) {
        if (!adoptSettings()) {
            return;
        }
        if (reviewed == null) {
            show(View.SETUP);
            return;
        }
        test = new ChaosTest(reviewed.levels(), reviewed.experiments(), mesh, load);
        verdict = null;
        resultPage.removeAll();
        stop.setEnabled(true);
        show(View.RUN);
        showProgress();
        refresh.start();
        Telemetry.record(TelemetryFeature.CHAOS_RUN);
        if (reviewed.levels().isSearch()) {
            Telemetry.record(TelemetryFeature.CHAOS_SEARCH);
        }
        ChaosTest running = test;
        Thread thread = new Thread(() -> {
            ChaosVerdict result = running.run();
            SwingUtilities.invokeLater(() -> finish(result));
        }, "chaos-test");
        thread.setDaemon(true);
        thread.start();
    }

    private boolean running() {
        return test != null && verdict == null;
    }

    /**
     * Picks up a kubectl path or policy saved while this window was open. Returns false when chaos
     * is off, after moving the window to that page, so a review cannot start on the old policy.
     */
    private boolean adoptSettings() {
        if (running()) {
            return true;
        }
        ChaosPolicy now = ChaosPolicy.fromProperties();
        String kubectl = AiConfig.getProperty(ChaosMesh.KUBECTL_KEY, "").trim();
        boolean kubectlChanged = !kubectl.equals(meshKubectl);
        if (!now.equals(policy) || kubectlChanged) {
            List<String> before = policy.namespaces().stream().sorted().toList();
            policy = now;
            meshKubectl = kubectl;
            mesh = new ChaosMesh();
            // The stored review was computed against the previous mesh; require a fresh review.
            reviewed = null;
            show(View.SETUP);
            List<String> after = now.namespaces().stream().sorted().toList();
            if (!after.equals(before)) {
                setup.setNamespaces(after);
            }
            if (kubectlChanged) {
                // A different kubectl binary can select a different cluster/configuration. Apps
                // from the old connection are invalid until detection and loading complete.
                request++;
                context = "";
                setup.clearApps();
                say("");
            }
        }
        if (!policy.enabled() || policy.namespaces().isEmpty()) {
            show(View.OFF);
            return false;
        }
        if (kubectlChanged) {
            checkCluster();
            return false;
        }
        return true;
    }

    /** Rebuilds an idle window after Settings closes so the off page and the setup page stay current. */
    private void reconcileAfterSettings() {
        if (!isDisplayable() || running()) {
            return;
        }
        ChaosPolicy now = ChaosPolicy.fromProperties();
        String kubectl = AiConfig.getProperty(ChaosMesh.KUBECTL_KEY, "").trim();
        if (now.equals(policy) && kubectl.equals(meshKubectl)) {
            return;
        }
        dispose();
        if (open == this) {
            open = null;
        }
        ChaosTestDialog.open(ChaosRequest.parse(""));
    }

    private void showProgress() {
        Duration left = test.remaining();
        phasePill.setText(test.activity());
        phasePill.setTone(test.faultMayBeActive() ? DsPill.Tone.ERROR : DsPill.Tone.ACCENT);
        String pods = test.affectedPods().isEmpty() ? "" : "Hit: "
                + String.join(", ", new TreeSet<>(test.affectedPods()));
        String time = left.isZero() ? "" : ChaosReview.clock(left.toSeconds() + 1) + " left";
        progress.setText(time.isEmpty() || pods.isEmpty() ? time + pods : time + "   " + pods);
        List<RunPhasesSnapshot> runs = new ArrayList<>(test.steps().stream().map(ChaosTest.Step::run).toList());
        if (running()) {
            runs.add(test.load().snapshot());
        }
        chart.show(reviewed.levels(), test.load().timeline(), runs, !running());
    }

    private void stopTest() {
        stop.setEnabled(false);
        test.cancel();
    }

    private void finish(ChaosVerdict result) {
        refresh.stop();
        verdict = result;
        showProgress();
        progress.setText("");
        phasePill.setText("Finished");
        phasePill.setTone(DsPill.Tone.NEUTRAL);
        Telemetry.record(switch (result.outcome()) {
            case PASSED -> TelemetryFeature.CHAOS_PASSED;
            case FAILED -> TelemetryFeature.CHAOS_FAILED;
            case INCONCLUSIVE -> TelemetryFeature.CHAOS_INCONCLUSIVE;
        });
        showResult(result);
        show(View.RUN);
        toFront();
    }

    private void showResult(ChaosVerdict result) {
        resultPage.removeAll();
        if (!result.cleanupProblem().isEmpty()) {
            addCard(resultPage, DsCard.Variant.ERROR, "The fault may still be active",
                    styles.text(result.cleanupProblem(), ThemeColors::foreground));
        }
        BreakingPoint search = reviewed.levels().isSearch() ? new BreakingPoint(reviewed.levels(), test.steps())
                : null;
        List<String> lines = new ArrayList<>(List.of(search == null ? result.reason() : search.summary()));
        result.recoveredAfter().ifPresent(time -> lines.add(ChaosVerdict.describeRecovery(time) + "."));
        lines.addAll(result.notes());
        addCard(resultPage, switch (result.outcome()) {
            case PASSED -> DsCard.Variant.SUCCESS;
            case FAILED -> DsCard.Variant.ERROR;
            case INCONCLUSIVE -> DsCard.Variant.WARNING;
        }, search == null ? result.outcome().label() : search.title(),
                styles.text(String.join("\n", lines), ThemeColors::foreground));
        if (!result.rows().isEmpty()) {
            JComponent table = search == null ? table(result.rows()) : table(search);
            if (search != null) {
                resultPage.add(styles.caption("p95 in the baseline and at each fault level"));
            }
            table.setAlignmentX(LEFT_ALIGNMENT);
            resultPage.add(table);
            resultPage.add(gap());
        }
        JComponent disclosure = styles.text("Explain sends these results, including cluster, app and pod names, to the AI model "
                + "selected in chat, with your plan's outline and earlier messages in that chat. In Agent mode it can also "
                + "read your plan, and Grafana through Connectors.",
                () -> ThemeColors.secondaryText(ThemeColors.canvas()));
        disclosure.setAlignmentX(LEFT_ALIGNMENT);
        resultPage.add(disclosure);
        resultPage.add(gap());
        resultPage.revalidate();
        resultPage.repaint();
    }

    private static JComponent table(List<ChaosVerdict.Row> rows) {
        DefaultTableModel model = new DefaultTableModel(new Object[]{"Name", "Baseline p95", "Fault p95",
                "Recovery p95", "During fault", "After fault"}, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        rows.forEach(row -> model.addRow(new Object[]{row.name(), ChaosVerdict.describe(row.baseline()),
                ChaosVerdict.describe(row.fault()), ChaosVerdict.describe(row.recovery()),
                ChaosVerdict.describe(row.duringFault()), ChaosVerdict.describe(row.afterFault())}));
        JTable table = DsTable.style(new JTable(model));
        table.getAccessibleContext().setAccessibleName("Results by name");
        table.setFillsViewportHeight(false);
        table.getColumnModel().getColumn(0).setPreferredWidth(NAME_COLUMN_WIDTH);
        DefaultTableCellRenderer verdicts = new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable source, Object value, boolean selected,
                                                           boolean focused, int row, int column) {
                setForeground(ChaosVerdict.describe(ChaosSla.Result.BROKEN).equals(value) ? ThemeColors.error()
                        : null);
                return super.getTableCellRendererComponent(source, value, selected, focused, row, column);
            }
        };
        table.getColumnModel().getColumn(4).setCellRenderer(verdicts);
        table.getColumnModel().getColumn(5).setCellRenderer(verdicts);
        JPanel panel = new JPanel(new BorderLayout());
        panel.setOpaque(false);
        panel.add(table.getTableHeader(), BorderLayout.NORTH);
        panel.add(table, BorderLayout.CENTER);
        return panel;
    }

    private static JComponent table(BreakingPoint search) {
        List<String> columns = new ArrayList<>(List.of("Name", "Breaks at", "Baseline"));
        search.steps().forEach(step -> columns.add(step.plan().kind().level()));
        DefaultTableModel model = new DefaultTableModel(columns.toArray(), 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        List<BreakingPoint.Line> lines = search.lines();
        lines.forEach(line -> {
            List<Object> cells = new ArrayList<>(List.of(line.name(), line.breaksAt(), line.baseline()));
            line.cells().forEach(cell -> cells.add(cell.text()));
            model.addRow(cells.toArray());
        });
        JTable table = DsTable.style(new JTable(model));
        table.getAccessibleContext().setAccessibleName("p95 by name and fault level");
        table.setFillsViewportHeight(false);
        table.getColumnModel().getColumn(0).setPreferredWidth(NAME_COLUMN_WIDTH);
        DefaultTableCellRenderer cells = new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable source, Object value, boolean selected,
                                                           boolean focused, int row, int column) {
                BreakingPoint.Line line = lines.get(source.convertRowIndexToModel(row));
                int shown = source.convertColumnIndexToModel(column);
                boolean broke = shown == 1 ? line.broke() : shown > 2 && line.cells().get(shown - 3).broke();
                setForeground(broke ? ThemeColors.error() : null);
                setToolTipText(String.valueOf(value));
                return super.getTableCellRendererComponent(source, value, selected, focused, row, column);
            }
        };
        for (int i = 1; i < columns.size(); i++) {
            table.getColumnModel().getColumn(i).setCellRenderer(cells);
        }
        JPanel panel = new JPanel(new BorderLayout());
        panel.setOpaque(false);
        panel.add(table.getTableHeader(), BorderLayout.NORTH);
        panel.add(table, BorderLayout.CENTER);
        return panel;
    }

    private String report() {
        return reviewed.levels().isSearch() ? new BreakingPoint(reviewed.levels(), test.steps()).markdown()
                : verdict.markdown(reviewed.plan());
    }

    private void explain() {
        Telemetry.record(TelemetryFeature.CHAOS_EXPLAIN);
        AiMenuItem.explainInChat("Explain this chaos test's result", ChaosExplanation.prompt(report(), test.steps()));
        if (getOwner() != null) {
            // Off the chat, which is docked on the right and gets the answer.
            setLocation(getOwner().getX(), getY());
        }
    }

    private void retryCleanup() {
        retry.setEnabled(false);
        cluster.execute(() -> {
            String problem = test.retryCleanup();
            SwingUtilities.invokeLater(() -> {
                retry.setEnabled(true);
                verdict = verdict.withCleanupProblem(problem);
                showResult(verdict);
                show(View.RUN);
            });
        });
    }

    private void show(View next) {
        view = next;
        boolean done = view == View.RUN && !running();
        recheck.setVisible(view == View.SETUP);
        review.setVisible(view == View.SETUP);
        back.setVisible(view == View.REVIEW);
        start.setVisible(view == View.REVIEW);
        stop.setVisible(view == View.RUN && running());
        close.setVisible(!stop.isVisible());
        again.setVisible(done);
        copy.setVisible(done);
        explain.setVisible(done);
        retry.setVisible(done && verdict != null && !verdict.cleanupProblem().isEmpty());
        pages.show(body, view.name());
        body.revalidate();
        body.repaint();
        // Without this the focus jumps to the title bar when its button disappears.
        switch (view) {
            case REVIEW -> back.requestFocusInWindow();
            case RUN -> (stop.isVisible() ? stop : close).requestFocusInWindow();
            default -> { }
        }
    }

    @Override
    protected void handleCloseRequested() {
        if (running()) {
            if (DsConfirm.ask(this, "Stop the chaos test", "The fault is removed and the JMeter test stops. This "
                    + "window stays open until removal is confirmed.", "Stop chaos", "Keep running", true)
                    && running()) {
                stopTest();
            }
            return;
        }
        dispose();
    }

    @Override
    public void dispose() {
        refresh.stop();
        cluster.shutdown();
        super.dispose();
    }

    @Override
    public void refreshTheme() {
        super.refreshTheme();
        if (styles != null) {
            // Swing updates the window before its children, which would undo the styles.
            SwingUtilities.invokeLater(styles::refresh);
        }
    }

    private static JComponent gap() {
        JPanel gap = new JPanel();
        gap.setOpaque(false);
        gap.setAlignmentX(LEFT_ALIGNMENT);
        gap.setPreferredSize(new Dimension(1, UiTokens.SPACE_3));
        gap.setMaximumSize(new Dimension(Integer.MAX_VALUE, UiTokens.SPACE_3));
        return gap;
    }

    private static JPanel column() {
        return new Column();
    }

    private static JScrollPane scroll(JComponent page) {
        JPanel top = new Column();
        top.setLayout(new BorderLayout());
        top.add(page, BorderLayout.NORTH);
        JScrollPane pane = DsScrollPane.style(new JScrollPane(top), false);
        pane.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        pane.setOpaque(false);
        pane.getViewport().setOpaque(false);
        return pane;
    }

    /** Stacks its content and follows the window's width, so text wraps instead of scrolling sideways. */
    private static final class Column extends JPanel implements Scrollable {
        Column() {
            setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
            setOpaque(false);
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction) {
            return UiTokens.CONTROL_HEIGHT;
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction) {
            return Math.max(UiTokens.CONTROL_HEIGHT, visible.height - UiTokens.CONTROL_HEIGHT);
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return false;
        }
    }
}
