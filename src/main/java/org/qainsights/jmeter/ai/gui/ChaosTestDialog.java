package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.datatransfer.StringSelection;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.geom.RoundRectangle2D;
import java.beans.PropertyChangeListener;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.TreeSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.ScrollPaneConstants;
import javax.swing.Scrollable;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.UIManager;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import org.apache.jmeter.gui.GuiPackage;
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
import org.qainsights.jmeter.ai.gui.ds.DsDescription;
import org.qainsights.jmeter.ai.gui.ds.DsDialog;
import org.qainsights.jmeter.ai.gui.ds.DsMnemonics;
import org.qainsights.jmeter.ai.gui.ds.DsPill;
import org.qainsights.jmeter.ai.gui.ds.DsScrollPane;
import org.qainsights.jmeter.ai.gui.ds.DsTable;
import org.qainsights.jmeter.ai.gui.ds.DsToast;
import org.qainsights.jmeter.ai.gui.theme.MotionTokens;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.smoke.RunPhase;
import org.qainsights.jmeter.ai.smoke.RunPhases.Interval;
import org.qainsights.jmeter.ai.smoke.RunPhasesSnapshot;
import org.qainsights.jmeter.ai.smoke.RunPhasesSnapshot.PhaseResult;
import org.qainsights.jmeter.ai.smoke.RunPhasesSnapshot.Stats;
import org.qainsights.jmeter.ai.telemetry.Telemetry;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;
import org.qainsights.jmeter.ai.utils.AiConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The Chaos Test window: configure, review, run, and inspect the SLA verdict.
 * Follows the H3 design language ({@code docs/design/H3.md}) with {@link SettingsIcon#CHAOS},
 * live Darcula/Light &amp; zoom refresh, and space-optimized interactive charting.
 */
final class ChaosTestDialog extends DsDialog {

    private static final Logger log = LoggerFactory.getLogger(ChaosTestDialog.class);
    private static final int WIDTH = 880;
    private static final int HEIGHT = 740;
    private static final int MIN_WIDTH = 620;
    private static final int MIN_HEIGHT = 480;
    private static final int NAME_COLUMN_WIDTH = 180;
    private static final int REFRESH_MILLIS = 1000;
    private static ChaosTestDialog open;

    private enum View { OFF, SETUP, REVIEW, RUN }

    private ChaosPolicy policy;
    private ChaosMesh mesh;
    /** The kubectl path captured when {@link #mesh} was built. Empty means PATH lookup. */
    private String meshKubectl = "";
    private final ExecutorService cluster = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "chaos-cluster");
        thread.setDaemon(true);
        return thread;
    });

    private final CardLayout pages = new CardLayout();
    private final JPanel body = new JPanel(pages);
    private final CardLayout runModes = new CardLayout();
    private final JPanel runPageHost = new JPanel(runModes);

    // Header & Stepper chrome
    private final DsButton settingsShortcut;
    private final JPanel stepperBar = new JPanel(new BorderLayout(UiTokens.SPACE_2, 0));
    private View view = View.SETUP;
    private final StepChip stepConfigure = new StepChip(1, "Configure", () -> {
        if (view == View.REVIEW) {
            show(View.SETUP);
        }
    });
    private final StepChip stepReview = new StepChip(2, "Review", null);
    private final StepChip stepRun = new StepChip(3, "Run & Verdict", null);
    private final DsPill clusterPill = new DsPill("Checking cluster\u2026", DsPill.Tone.NEUTRAL).monoFont();
    private final DsPill prodWarningPill = new DsPill("Production allowed", DsPill.Tone.WARNING);
    private final DsButton refreshClusterBtn;

    // Alert banner (subtle 1-line summary + clickable details drawer with Copy)
    private final DsCard alertBanner = new DsCard(DsCard.Variant.ERROR);
    private final JLabel alertIcon = new JLabel(ActionIcons.warning(14));
    private final JLabel alertSummary = LabelUtils.plain("");
    private final DsButton alertDetailsToggle = new DsButton("Details", DsButton.Kind.GHOST).compact();
    private final JPanel alertDetailsPanel = new JPanel(new BorderLayout(0, UiTokens.SPACE_1));
    private final JLabel alertDetailsCaption = LabelUtils.plain("Error details");
    private final JTextArea alertDetailsArea = new JTextArea();
    private String alertDetailsText = "";
    private boolean alertDetailsExpanded;

    // Pages
    private final ChaosSetupPanel setup;
    private final JPanel reviewPage = column();
    private final JPanel verdictPage = column();

    // Live run widgets
    private final ChaosChart chart = new ChaosChart();
    private final DsCard chartCard = new DsCard(DsCard.Variant.SUBTLE, "Latency & Errors", null);
    private final DsButton fitLiveToggle = new DsButton("Window: Fit live", DsButton.Kind.TONAL).compact();
    private final JPanel liveChartSlot = new JPanel(new BorderLayout());
    private final JPanel verdictChartSlot = new JPanel(new BorderLayout());
    private final DsPill phasePill = new DsPill("Starting", DsPill.Tone.ACCENT);
    private final JLabel livePodsLabel = LabelUtils.plain("");
    private final JLabel liveClockLabel = LabelUtils.plain("");
    private final LivePhaseBar livePhaseBar = new LivePhaseBar();
    private final KpiTile liveP95Tile = new KpiTile("Current p95");
    private final KpiTile liveErrTile = new KpiTile("Error rate");
    private final KpiTile liveRateTile = new KpiTile("Throughput");
    private final KpiTile liveLeftTile = new KpiTile("Phase left");

    // Timers & active spinner
    private final SpinnerIcon spinnerIcon = new SpinnerIcon(12);
    private final Timer spinnerTimer = new Timer(MotionTokens.THINKING_FRAME_MILLIS, e -> tickSpinner());
    private final Timer refresh = new Timer(REFRESH_MILLIS, event -> showProgress());
    private final Timer copyResetTimer = new Timer(MotionTokens.COPY_CONFIRMATION_MILLIS, e -> resetCopyButton());

    // Footer
    private final JLabel footerHint = LabelUtils.plain("");
    private final DsButton close = new DsButton("Close", DsButton.Kind.GHOST).compact();
    private final DsButton review = new DsButton("Review plan \u2192", DsButton.Kind.PRIMARY).compact();
    private final DsButton back = new DsButton("\u2190 Back", DsButton.Kind.OUTLINED).compact();
    private final DsButton start = new DsButton("Start chaos test", DsButton.Kind.PRIMARY).compact();
    private final DsButton stop = new DsButton("Stop chaos", DsButton.Kind.DANGER).compact();
    private final DsButton again = new DsButton("New test", DsButton.Kind.OUTLINED).compact();
    private final DsButton copy = new DsButton("Copy results", DsButton.Kind.OUTLINED).compact();
    private final DsButton explain = new DsButton("Explain in chat", DsButton.Kind.TONAL).compact();
    private final DsButton retry = new DsButton("Retry cleanup", DsButton.Kind.DANGER).compact();

    private final PropertyChangeListener lafListener = event -> {
        String name = event.getPropertyName();
        if ("lookAndFeel".equals(name) || "FeatherWand.zoom".equals(name)) {
            SwingUtilities.invokeLater(this::refreshTheme);
        }
    };

    private boolean probingCluster;
    private String context = "";
    private int request;
    private ChaosReview reviewed;
    private ChaosTest test;
    private ChaosVerdict verdict;
    private boolean lafListenerRegistered;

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
        super(owner,
                "Chaos Test",
                "Verify SLA resilience under controlled faults",
                headerIcon(),
                false,
                true);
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

        // Trailing Settings gear in header
        settingsShortcut = new DsButton(SettingsIcon.SETTINGS.at(16), "Open Chaos Test settings").iconOnly(28);
        settingsShortcut.setToolTipText("Chaos Test settings (namespaces, kubectl, production guard)");
        settingsShortcut.addActionListener(event -> openChaosSettings());
        dialogHeader().addTrailingAction(settingsShortcut);

        refreshClusterBtn = new DsButton(ActionIcons.regenerate(14), "Refresh cluster connection").iconOnly(24);
        refreshClusterBtn.setToolTipText("Refresh cluster connection and running pods");
        refreshClusterBtn.addActionListener(event -> checkCluster());

        setup = new ChaosSetupPanel(policy.namespaces().stream().sorted().toList(), ignored -> loadApps());

        buildStepperBar();
        buildAlertBanner();
        buildChartCard();
        buildRunPages();

        body.setOpaque(false);
        body.add(scroll(offPage()), View.OFF.name());
        body.add(scroll(setupPage()), View.SETUP.name());
        body.add(scroll(reviewPage), View.REVIEW.name());
        body.add(runPageHost, View.RUN.name());

        JPanel mainStack = new JPanel(new BorderLayout(0, UiTokens.SPACE_3));
        mainStack.setOpaque(false);
        mainStack.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_3, UiTokens.SPACE_4, UiTokens.SPACE_3, UiTokens.SPACE_4));
        mainStack.add(alertBanner, BorderLayout.NORTH);
        mainStack.add(body, BorderLayout.CENTER);
        mainStack.add(footer(), BorderLayout.SOUTH);

        JPanel shell = new JPanel(new BorderLayout());
        shell.setOpaque(false);
        shell.add(stepperBar, BorderLayout.NORTH);
        shell.add(mainStack, BorderLayout.CENTER);
        bodyPanel().add(shell, BorderLayout.CENTER);

        copyResetTimer.setRepeats(false);
        wire();
        refreshTheme();

        show(policy.enabled() && !policy.namespaces().isEmpty() ? View.SETUP : View.OFF);
        if (view == View.SETUP) {
            checkCluster();
        }

        float zoom = UiTokens.zoom();
        Rectangle screen = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        setMinimumSize(new Dimension(Math.min(MIN_WIDTH, screen.width), Math.min(MIN_HEIGHT, screen.height)));
        setSize(Math.min(Math.round(WIDTH * zoom), screen.width), Math.min(Math.round(HEIGHT * zoom), screen.height));
        setLocationRelativeTo(owner);

        UIManager.addPropertyChangeListener(lafListener);
        UIManager.getDefaults().addPropertyChangeListener(lafListener);
        lafListenerRegistered = true;
    }

    private static Icon headerIcon() {
        return new ZoomIcon(SettingsIcon.CHAOS.at(UiTokens.DIALOG_HEADER_ICON_SIZE));
    }

    private void buildStepperBar() {
        stepperBar.setOpaque(true);
        stepperBar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, ThemeColors.separator()),
                BorderFactory.createEmptyBorder(UiTokens.SPACE_2, UiTokens.SPACE_4, UiTokens.SPACE_2, UiTokens.SPACE_4)));

        JPanel steps = new JPanel(new FlowLayout(FlowLayout.LEFT, UiTokens.SPACE_2, 0));
        steps.setOpaque(false);
        steps.add(stepConfigure);
        steps.add(chevronLabel());
        steps.add(stepReview);
        steps.add(chevronLabel());
        steps.add(stepRun);

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, UiTokens.SPACE_2, 0));
        right.setOpaque(false);
        prodWarningPill.setToolTipText("Production targets are permitted in Settings \u2192 Chaos Test");
        prodWarningPill.setVisible(policy.allowProduction());
        right.add(prodWarningPill);
        right.add(clusterPill);
        right.add(refreshClusterBtn);

        stepperBar.add(steps, BorderLayout.WEST);
        stepperBar.add(right, BorderLayout.EAST);
    }

    private static JLabel chevronLabel() {
        JLabel sep = LabelUtils.plain("\u203a");
        sep.setForeground(ThemeColors.border());
        return sep;
    }

    private void buildAlertBanner() {
        alertBanner.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_2, UiTokens.SPACE_3, UiTokens.SPACE_2, UiTokens.SPACE_3));
        alertBanner.setBodyLayout(new BorderLayout(0, 0));

        alertIcon.setForeground(ThemeColors.error());

        alertSummary.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                if (!alertDetailsText.isEmpty()) {
                    setAlertDetailsExpanded(!alertDetailsExpanded);
                }
            }
        });

        alertDetailsToggle.setIcon(ActionIcons.chevronRight(12));
        alertDetailsToggle.setIconTextGap(UiTokens.SPACE_1);
        alertDetailsToggle.setToolTipText("Show or hide full raw error output");
        alertDetailsToggle.addActionListener(e -> setAlertDetailsExpanded(!alertDetailsExpanded));
        alertDetailsToggle.setVisible(false);

        DsButton dismiss = new DsButton("Dismiss", DsButton.Kind.GHOST).compact();
        dismiss.addActionListener(e -> say(""));

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, UiTokens.SPACE_1, 0));
        actions.setOpaque(false);
        actions.add(alertDetailsToggle);
        actions.add(dismiss);

        JPanel headerRow = new JPanel(new BorderLayout(UiTokens.SPACE_2, 0));
        headerRow.setOpaque(false);
        headerRow.add(alertIcon, BorderLayout.WEST);
        headerRow.add(alertSummary, BorderLayout.CENTER);
        headerRow.add(actions, BorderLayout.EAST);

        alertDetailsPanel.setOpaque(false);
        alertDetailsPanel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createEmptyBorder(UiTokens.SPACE_2, 0, 0, 0),
                BorderFactory.createCompoundBorder(
                        BorderFactory.createMatteBorder(1, 0, 0, 0, ThemeColors.separator()),
                        BorderFactory.createEmptyBorder(UiTokens.SPACE_2, 0, 0, 0))));

        CopyButton copyError = CopyButton.compactLabeled(
                "Copy error", "Copy full error details to clipboard", () -> alertDetailsText);
        JPanel detailsToolbar = new JPanel(new BorderLayout(UiTokens.SPACE_2, 0));
        detailsToolbar.setOpaque(false);
        detailsToolbar.add(alertDetailsCaption, BorderLayout.WEST);
        detailsToolbar.add(copyError, BorderLayout.EAST);

        alertDetailsArea.setEditable(false);
        alertDetailsArea.setLineWrap(true);
        alertDetailsArea.setWrapStyleWord(false);
        alertDetailsArea.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_2, UiTokens.SPACE_2, UiTokens.SPACE_2, UiTokens.SPACE_2));
        alertDetailsArea.getAccessibleContext().setAccessibleName("Full error details");
        JScrollPane detailsScroll = DsScrollPane.style(new JScrollPane(alertDetailsArea), true);
        detailsScroll.setPreferredSize(new Dimension(560, 124));

        alertDetailsPanel.add(detailsToolbar, BorderLayout.NORTH);
        alertDetailsPanel.add(detailsScroll, BorderLayout.CENTER);
        alertDetailsPanel.setVisible(false);

        alertBanner.body().add(headerRow, BorderLayout.NORTH);
        alertBanner.body().add(alertDetailsPanel, BorderLayout.CENTER);
        alertBanner.setVisible(false);
    }

    private void setAlertDetailsExpanded(boolean expanded) {
        alertDetailsExpanded = expanded && !alertDetailsText.isEmpty();
        alertDetailsPanel.setVisible(alertDetailsExpanded);
        alertDetailsToggle.setText(alertDetailsExpanded ? "Hide details" : "Details");
        alertDetailsToggle.setIcon(alertDetailsExpanded ? ActionIcons.chevronDown(12) : ActionIcons.chevronRight(12));
        alertBanner.revalidate();
        alertBanner.repaint();
        if (alertBanner.getParent() != null) {
            alertBanner.getParent().revalidate();
            alertBanner.getParent().repaint();
        }
    }

    private void buildChartCard() {
        JPanel headerTrailing = new JPanel(new FlowLayout(FlowLayout.RIGHT, UiTokens.SPACE_2, 0));
        headerTrailing.setOpaque(false);
        headerTrailing.add(ChaosChart.legendBar());
        fitLiveToggle.setToolTipText("Toggle between fitting the live elapsed window and showing the full planned timeline");
        fitLiveToggle.addActionListener(e -> {
            chart.setFitLive(!chart.isFitLive());
            fitLiveToggle.setText(chart.isFitLive() ? "Window: Fit live" : "Window: Full plan");
            fitLiveToggle.setKind(chart.isFitLive() ? DsButton.Kind.TONAL : DsButton.Kind.OUTLINED);
        });
        headerTrailing.add(fitLiveToggle);
        chartCard.setHeaderTrailing(headerTrailing);
        chartCard.setBodyLayout(new BorderLayout());
        chartCard.body().add(chart, BorderLayout.CENTER);
    }

    private void buildRunPages() {
        runPageHost.setOpaque(false);

        // Live mode: BorderLayout so chartCard flexes to fill all remaining vertical space
        JPanel livePanel = new JPanel(new BorderLayout(0, UiTokens.SPACE_3));
        livePanel.setOpaque(false);

        JPanel liveNorth = new JPanel();
        liveNorth.setOpaque(false);
        liveNorth.setLayout(new BoxLayout(liveNorth, BoxLayout.Y_AXIS));

        DsCard statusCard = new DsCard(DsCard.Variant.SUBTLE);
        statusCard.setBodyLayout(new BorderLayout(0, UiTokens.SPACE_2));
        JPanel statusTop = new JPanel(new BorderLayout(UiTokens.SPACE_2, 0));
        statusTop.setOpaque(false);
        JPanel statusLeft = new JPanel(new FlowLayout(FlowLayout.LEFT, UiTokens.SPACE_2, 0));
        statusLeft.setOpaque(false);
        statusLeft.add(phasePill);
        statusLeft.add(livePodsLabel);
        statusTop.add(statusLeft, BorderLayout.WEST);
        statusTop.add(liveClockLabel, BorderLayout.EAST);
        statusCard.body().add(statusTop, BorderLayout.NORTH);
        statusCard.body().add(livePhaseBar, BorderLayout.SOUTH);
        statusCard.setAlignmentX(LEFT_ALIGNMENT);
        liveNorth.add(statusCard);
        liveNorth.add(Box.createVerticalStrut(UiTokens.SPACE_2));

        JPanel liveKpiGrid = new JPanel(new GridLayout(1, 4, UiTokens.SPACE_2, 0));
        liveKpiGrid.setOpaque(false);
        liveKpiGrid.setAlignmentX(LEFT_ALIGNMENT);
        liveKpiGrid.add(liveP95Tile);
        liveKpiGrid.add(liveErrTile);
        liveKpiGrid.add(liveRateTile);
        liveKpiGrid.add(liveLeftTile);
        liveNorth.add(liveKpiGrid);

        liveChartSlot.setOpaque(false);
        livePanel.add(liveNorth, BorderLayout.NORTH);
        livePanel.add(liveChartSlot, BorderLayout.CENTER);

        verdictChartSlot.setOpaque(false);
        verdictChartSlot.setAlignmentX(LEFT_ALIGNMENT);

        runPageHost.add(livePanel, "LIVE");
        runPageHost.add(scroll(verdictPage), "VERDICT");
    }

    private void wire() {
        close.addActionListener(event -> handleCloseRequested());
        review.addActionListener(event -> review());
        back.addActionListener(event -> show(View.SETUP));
        start.addActionListener(event -> start(load()));
        stop.addActionListener(event -> stopTest());
        again.addActionListener(event -> show(View.SETUP));
        copy.setIcon(ActionIcons.copy(14));
        copy.setIconTextGap(UiTokens.SPACE_1);
        copy.setToolTipText("Copy Markdown chaos report to clipboard");
        copy.addActionListener(event -> copyReport());
        explain.setIcon(SettingsIcon.CHAT.at(14));
        explain.setIconTextGap(UiTokens.SPACE_1);
        explain.setToolTipText("Send chaos report to Feather Wand chat for root-cause analysis");
        explain.addActionListener(event -> explain());
        retry.addActionListener(event -> retryCleanup());
    }

    private void copyReport() {
        String text = report();
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
        copy.setIcon(ActionIcons.check(14));
        copy.setText("Copied");
        copy.setForeground(ThemeColors.success());
        copyResetTimer.restart();
        DsToast.success(this, "Markdown chaos report copied to clipboard.");
    }

    private void resetCopyButton() {
        copy.setIcon(ActionIcons.copy(14));
        copy.setText("Copy results");
        copy.setForeground(ThemeColors.foreground());
    }

    private void openChaosSettings() {
        SettingsLauncher.open(this, SettingsDialog.Section.CHAOS);
        SettingsLauncher.whenClosed(this::reconcileAfterSettings);
    }

    private LoadRun load() {
        long p95Limit = reviewed.plan().sla().p95Millis();
        return reviewed.servers().isEmpty() ? new GuiLoadRun(reviewed.levels().total(), p95Limit)
                : new RemoteLoadRun(reviewed.servers(), reviewed.levels().total(), p95Limit);
    }

    private JComponent footer() {
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, UiTokens.SPACE_2, 0));
        left.setOpaque(false);
        left.add(back);
        left.add(again);
        left.add(footerHint);

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, UiTokens.SPACE_2, 0));
        right.setOpaque(false);
        for (DsButton button : List.of(close, copy, explain, retry, stop, review, start)) {
            right.add(button);
        }

        JPanel footer = new JPanel(new BorderLayout(UiTokens.SPACE_2, 0));
        footer.setOpaque(false);
        footer.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, ThemeColors.separator()),
                BorderFactory.createEmptyBorder(UiTokens.SPACE_2, 0, 0, 0)));
        footer.add(left, BorderLayout.WEST);
        footer.add(right, BorderLayout.EAST);
        return footer;
    }

    private JComponent offPage() {
        JPanel page = column();
        DsCard card = new DsCard(DsCard.Variant.SUBTLE);
        card.setBodyLayout(new BoxLayout(card.body(), BoxLayout.Y_AXIS));

        JPanel hero = new JPanel(new BorderLayout(UiTokens.SPACE_3, 0));
        hero.setOpaque(false);
        hero.setAlignmentX(LEFT_ALIGNMENT);
        JLabel badge = new JLabel(SettingsIcon.CHAOS.at(28));
        badge.setVerticalAlignment(SwingConstants.TOP);
        JPanel heroText = new JPanel(new BorderLayout(0, UiTokens.SPACE_1));
        heroText.setOpaque(false);
        JLabel heading = LabelUtils.plain("Enable chaos testing to get started");
        heading.setFont(UiTokens.heading(UIManager.getFont("Label.font")));
        heading.setForeground(ThemeColors.foreground());
        DsDescription intro = new DsDescription(
                "Inject controlled Chaos Mesh faults alongside your JMeter load test to verify SLA limits and locate breaking points safely.");
        heroText.add(heading, BorderLayout.NORTH);
        heroText.add(intro, BorderLayout.CENTER);
        hero.add(badge, BorderLayout.WEST);
        hero.add(heroText, BorderLayout.CENTER);

        JPanel steps = new JPanel(new GridLayout(1, 3, UiTokens.SPACE_2, 0));
        steps.setOpaque(false);
        steps.setAlignmentX(LEFT_ALIGNMENT);
        steps.add(onboardingStep("1. Turn on Chaos Test", "Opt in from Settings \u2192 Chaos Test."));
        steps.add(onboardingStep("2. Allow namespaces", "Restrict faults to safe non-prod namespaces."));
        steps.add(onboardingStep("3. Return automatically", "This window refreshes when Settings closes."));

        DsButton openSettings = new DsButton("Open Chaos Settings", DsButton.Kind.PRIMARY).compact();
        openSettings.addActionListener(event -> openChaosSettings());
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        actions.setOpaque(false);
        actions.setAlignmentX(LEFT_ALIGNMENT);
        actions.add(openSettings);

        card.body().add(hero);
        card.body().add(Box.createVerticalStrut(UiTokens.SPACE_4));
        card.body().add(steps);
        card.body().add(Box.createVerticalStrut(UiTokens.SPACE_4));
        card.body().add(actions);
        page.add(card);
        return page;
    }

    private static JComponent onboardingStep(String title, String detail) {
        DsCard step = new DsCard(DsCard.Variant.ELEVATED, title, null);
        step.setBodyLayout(new BorderLayout());
        DsDescription desc = new DsDescription(detail);
        desc.setRows(2);
        step.body().add(desc, BorderLayout.CENTER);
        return step;
    }

    private JComponent setupPage() {
        JPanel page = column();
        setup.setAlignmentX(LEFT_ALIGNMENT);
        page.add(setup);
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
        String previous = context;
        setClusterProbing("Checking cluster\u2026");
        ask(mesh::currentContext, name -> {
            boolean changed = !previous.isEmpty() && !previous.equals(name);
            context = name;
            if (changed && reviewed != null) {
                reviewed = null;
                if (view == View.REVIEW) {
                    show(View.SETUP);
                    say("Cluster context changed to '" + name + "'. Review the plan again before starting.");
                }
            }
            loadApps();
        });
    }

    private void loadApps() {
        if (!adoptSettings() || context.isEmpty()) {
            return;
        }
        String namespace = setup.namespace();
        String asked = context;
        setClusterProbing("Checking cluster\u2026");
        ask(() -> mesh.apps(asked, namespace), (List<ChaosApp> apps) -> {
            setClusterConnected(asked);
            setup.showApps(apps);
            if (apps.isEmpty()) {
                say("No labelled pods are running in '" + namespace + "'.");
            } else if (!setup.missingApp().isEmpty()) {
                say("'" + setup.missingApp() + "' is not running in '" + namespace + "'. Choose an app below.");
            } else {
                say("");
            }
        });
    }

    /** Runs a cluster call in the background. Only the latest call's answer is used. */
    private <T> void ask(Supplier<T> call, Consumer<T> onAnswer) {
        int mine = ++request;
        review.setEnabled(false);
        start.setEnabled(false);
        refreshClusterBtn.setEnabled(false);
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
                probingCluster = false;
                syncSpinnerTimer();
                review.setEnabled(true);
                start.setEnabled(reviewed != null);
                refreshClusterBtn.setEnabled(!running());
                if (failure == null) {
                    onAnswer.accept(result);
                } else {
                    ChaosErrorSummary summary = ChaosErrorSummary.summarize(
                            failure, context, ChaosErrorSummary.Source.CLUSTER, meshKubectl);
                    if (context.isEmpty()) {
                        setClusterDisconnected();
                    } else if (summary.clusterUnreachable()) {
                        setClusterUnreachable(context);
                    } else {
                        setClusterConnected(context);
                    }
                    say(summary);
                }
            });
        });
    }

    private void setClusterProbing(String label) {
        probingCluster = true;
        clusterPill.setTone(DsPill.Tone.ACCENT);
        clusterPill.setText(label);
        clusterPill.setToolTipText("Querying Kubernetes cluster via kubectl");
        if (MotionTokens.isReduceMotionEnabled()) {
            clusterPill.withStatusDot(true);
        } else {
            clusterPill.withStatusDot(false);
            clusterPill.setIcon(spinnerIcon);
        }
        syncSpinnerTimer();
    }

    private void setClusterConnected(String name) {
        clusterPill.setTone(DsPill.Tone.SUCCESS);
        clusterPill.withStatusDot(true);
        clusterPill.setText(name);
        clusterPill.setToolTipText("Connected Kubernetes cluster context: " + name);
    }

    private void setClusterUnreachable(String name) {
        clusterPill.setTone(DsPill.Tone.ERROR);
        clusterPill.withStatusDot(true);
        clusterPill.setText(name + " (offline)");
        clusterPill.setToolTipText("Cluster context '" + name
                + "' is configured in kubectl but cannot be reached. Start your cluster and click Refresh.");
    }

    private void setClusterDisconnected() {
        clusterPill.setTone(DsPill.Tone.ERROR);
        clusterPill.withStatusDot(true);
        clusterPill.setText("No cluster");
        clusterPill.setToolTipText("Could not connect to a Kubernetes cluster. Check kubectl in Settings.");
    }

    private void syncSpinnerTimer() {
        boolean needSpinner = !MotionTokens.isReduceMotionEnabled() && (probingCluster || running());
        if (needSpinner) {
            if (!spinnerTimer.isRunning()) {
                spinnerTimer.start();
            }
        } else if (spinnerTimer.isRunning()) {
            spinnerTimer.stop();
        }
    }

    private void tickSpinner() {
        spinnerIcon.advance();
        if (probingCluster) {
            clusterPill.repaint();
        }
        if (running()) {
            phasePill.repaint();
        }
    }

    void say(String text) {
        say(ChaosErrorSummary.summarize(text, context, ChaosErrorSummary.Source.GENERAL, meshKubectl));
    }

    private void say(ChaosErrorSummary error) {
        boolean show = error != null && !error.summary().isEmpty();
        alertSummary.setText(show ? error.summary() : "");
        alertDetailsText = show ? error.details() : "";
        boolean hasDetails = !alertDetailsText.isEmpty();
        alertSummary.setCursor(Cursor.getPredefinedCursor(hasDetails ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
        alertSummary.setToolTipText(hasDetails ? "Click to view full error details" : (show ? error.summary() : null));
        alertDetailsArea.setText(alertDetailsText);
        alertDetailsArea.setCaretPosition(0);
        alertDetailsToggle.setVisible(hasDetails);
        setAlertDetailsExpanded(false);
        alertBanner.setVisible(show);
        if (alertBanner.getParent() != null) {
            alertBanner.getParent().revalidate();
            alertBanner.getParent().repaint();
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
        } catch (ChaosSetupPanel.InvalidFieldException e) {
            say(e.getMessage() + ".");
            if (e.field() != null) {
                e.field().control().requestFocusInWindow();
            }
            return;
        } catch (IllegalArgumentException e) {
            say(e.getMessage() + ".");
            return;
        }
        List<String> warnings = new ArrayList<>(LoadCheck.openPlan(levels.loadNeeded()));
        List<String> servers = setup.servers();
        if (!servers.isEmpty()) {
            warnings.add(LoadCheck.ON_SERVERS);
        }
        setClusterProbing("Checking pods\u2026");
        ask(() -> ChaosReview.check(mesh, levels, servers), ready -> {
            reviewed = ready;
            setClusterConnected(context);
            showReview(warnings);
            show(View.REVIEW);
        });
    }

    private void showReview(List<String> warnings) {
        ChaosPlan plan = reviewed.plan();
        ChaosLevels levels = reviewed.levels();
        reviewPage.removeAll();

        // 1. Structured Experiment Summary Card
        DsCard summary = new DsCard(DsCard.Variant.SUBTLE, "Experiment summary", null);
        DsPill modePill = new DsPill(levels.isSearch()
                ? "Breaking-point search \u00b7 " + levels.plans().size() + " levels"
                : "Single-level test", DsPill.Tone.ACCENT).monoFont();
        summary.setHeaderTrailing(modePill);
        JPanel summaryBody = new JPanel();
        summaryBody.setOpaque(false);
        summaryBody.setLayout(new BoxLayout(summaryBody, BoxLayout.Y_AXIS));

        JPanel kvGrid = new JPanel(new GridLayout(0, 2, UiTokens.SPACE_5, UiTokens.SPACE_1));
        kvGrid.setOpaque(false);
        kvGrid.setAlignmentX(LEFT_ALIGNMENT);
        kvGrid.add(kvRow("Cluster / Namespace", plan.context() + " / " + plan.target().namespace()));
        kvGrid.add(kvRow(levels.isSearch() ? "Fault progression" : "Fault",
                levels.isSearch() ? setup.faultName() + ": " + levels.describe() : plan.kind().describe()));
        kvGrid.add(kvRow("SLA thresholds", "p95 \u2264 " + plan.sla().p95Millis() + " ms \u00b7 err \u2264 "
                + ChaosVerdict.percent(plan.sla().maxErrorPercent()) + " ("
                + plan.sla().scope().toString().toLowerCase(Locale.ROOT) + ")"));
        String scheduleValue = (levels.isSearch() ? "Up to " : "Total ") + ChaosReview.clock(levels.total().toSeconds())
                + (plan.timeLimit() != null ? " \u00b7 auto-expire " + plan.timeLimit().toSeconds() + "s" : "");
        kvGrid.add(kvRow("Schedule & safety cap", scheduleValue));
        if (!reviewed.servers().isEmpty()) {
            kvGrid.add(kvRow("Load servers", String.join(", ", reviewed.servers())));
        }
        summaryBody.add(kvGrid);
        summaryBody.add(Box.createVerticalStrut(UiTokens.SPACE_3));

        // Blast radius pod pills
        JPanel podsRow = new JPanel(new WrapLayout(FlowLayout.LEFT, UiTokens.SPACE_1, UiTokens.SPACE_1));
        podsRow.setOpaque(false);
        podsRow.setAlignmentX(LEFT_ALIGNMENT);
        int hit = Math.min(plan.target().pods(), reviewed.pods().size());
        JLabel podsCaption = LabelUtils.plain("Blast radius (hits " + hit + " of " + reviewed.pods().size() + " matched pods):");
        podsCaption.setFont(UiTokens.caption(UIManager.getFont("Label.font")));
        podsCaption.setForeground(ThemeColors.secondaryText(ThemeColors.surface()));
        podsRow.add(podsCaption);
        for (String pod : reviewed.pods()) {
            podsRow.add(new DsPill(pod, DsPill.Tone.NEUTRAL).monoFont());
        }
        summaryBody.add(podsRow);

        summary.setBodyLayout(new BorderLayout());
        summary.body().add(summaryBody, BorderLayout.CENTER);
        reviewPage.add(summary);
        reviewPage.add(gap());

        // 2. Irreversible fault callout
        if (!plan.kind().reversible()) {
            addCallout(reviewPage, DsCard.Variant.ERROR, "This cannot be undone",
                    "The pods are killed once and at once. Stop chaos cannot bring them back: recovery depends on "
                            + "Kubernetes starting new ones.");
        }

        // 3. LoadCheck warnings
        if (!warnings.isEmpty()) {
            addCallout(reviewPage, DsCard.Variant.WARNING, "Check the load plan", String.join("\n", warnings));
        }

        // 4. Collapsible Manifest Card
        String yamlText = reviewed.yaml();
        long lines = yamlText.lines().count();
        DsCard yamlCard = new DsCard(DsCard.Variant.SUBTLE);
        JTextArea yamlArea = new JTextArea(yamlText);
        yamlArea.setEditable(false);
        yamlArea.setLineWrap(false);
        yamlArea.setFont(UiTokens.mono(UIManager.getFont("Label.font")));
        yamlArea.setForeground(ThemeColors.foreground());
        yamlArea.setBackground(ThemeColors.codeBackground());
        yamlArea.setBorder(BorderFactory.createEmptyBorder(UiTokens.SPACE_2, UiTokens.SPACE_3,
                UiTokens.SPACE_2, UiTokens.SPACE_3));
        yamlArea.getAccessibleContext().setAccessibleName("Experiment YAML sent to the cluster");
        JScrollPane yamlScroll = DsScrollPane.style(new JScrollPane(yamlArea), true);
        yamlScroll.setPreferredSize(new Dimension(560, Math.min(200, Math.max(88, (int) lines * 18))));

        DsButton toggleYaml = new DsButton("Manifest sent to cluster (" + reviewed.experiments().size()
                + (reviewed.experiments().size() == 1 ? " doc" : " docs") + " \u00b7 " + lines + " lines)",
                DsButton.Kind.GHOST).compact();
        toggleYaml.setIcon(ActionIcons.chevronDown(12));
        toggleYaml.setIconTextGap(UiTokens.SPACE_1);
        toggleYaml.addActionListener(e -> {
            boolean nextVisible = !yamlScroll.isVisible();
            yamlScroll.setVisible(nextVisible);
            toggleYaml.setIcon(nextVisible ? ActionIcons.chevronDown(12) : ActionIcons.chevronRight(12));
            yamlCard.revalidate();
            yamlCard.repaint();
        });
        CopyButton copyYaml = CopyButton.compactLabeled("Copy YAML", "Copy Chaos Mesh YAML manifest", () -> yamlText);
        JPanel yamlHeader = new JPanel(new BorderLayout(UiTokens.SPACE_2, 0));
        yamlHeader.setOpaque(false);
        yamlHeader.add(toggleYaml, BorderLayout.WEST);
        yamlHeader.add(copyYaml, BorderLayout.EAST);

        yamlCard.setBodyLayout(new BorderLayout(0, UiTokens.SPACE_2));
        yamlCard.body().add(yamlHeader, BorderLayout.NORTH);
        yamlCard.body().add(yamlScroll, BorderLayout.CENTER);
        yamlCard.setAlignmentX(LEFT_ALIGNMENT);
        reviewPage.add(yamlCard);
        reviewPage.add(gap());
    }

    private static JComponent kvRow(String key, String value) {
        JPanel row = new JPanel(new BorderLayout(UiTokens.SPACE_2, 0));
        row.setOpaque(false);
        row.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, ThemeColors.separator()),
                BorderFactory.createEmptyBorder(UiTokens.SPACE_1, 0, UiTokens.SPACE_1, 0)));
        JLabel k = LabelUtils.plain(key);
        k.setFont(UiTokens.caption(UIManager.getFont("Label.font")));
        k.setForeground(ThemeColors.secondaryText(ThemeColors.surface()));
        JLabel v = LabelUtils.plain(value);
        v.setFont(UiTokens.mono(UIManager.getFont("Label.font"), -1f));
        v.setForeground(ThemeColors.foreground());
        v.setHorizontalAlignment(SwingConstants.RIGHT);
        v.setToolTipText(value);
        row.add(k, BorderLayout.WEST);
        row.add(v, BorderLayout.EAST);
        return row;
    }

    private void addCallout(JPanel page, DsCard.Variant variant, String title, String bodyText) {
        ChaosErrorSummary error = variant == DsCard.Variant.ERROR
                ? ChaosErrorSummary.summarize(bodyText, context, ChaosErrorSummary.Source.CLUSTER, meshKubectl)
                : new ChaosErrorSummary(bodyText, "", false);
        DsCard card = new DsCard(variant, title, null);
        card.setBodyLayout(new BorderLayout(0, 0));

        JPanel top = new JPanel(new BorderLayout(UiTokens.SPACE_2, 0));
        top.setOpaque(false);
        JLabel icon = new JLabel(ActionIcons.warning(16));
        icon.setVerticalAlignment(SwingConstants.TOP);
        icon.setForeground(variant == DsCard.Variant.ERROR ? ThemeColors.error() : ThemeColors.warning());
        top.add(icon, BorderLayout.WEST);
        top.add(new DsDescription(error.summary()), BorderLayout.CENTER);
        card.body().add(top, BorderLayout.NORTH);

        if (error.hasDetails()) {
            attachErrorDetails(card, top, error.details());
        }
        card.setAlignmentX(LEFT_ALIGNMENT);
        page.add(card);
        page.add(gap());
    }

    private static void attachErrorDetails(DsCard card, JPanel headerHost, String rawDetails) {
        ErrorDetailsDrawer drawer = new ErrorDetailsDrawer(rawDetails);
        DsButton toggle = new DsButton("Details", DsButton.Kind.GHOST).compact();
        toggle.setIcon(ActionIcons.chevronRight(12));
        toggle.setIconTextGap(UiTokens.SPACE_1);
        toggle.setToolTipText("Show or hide full raw error output");
        toggle.addActionListener(e -> {
            boolean show = !drawer.isVisible();
            drawer.setVisible(show);
            toggle.setText(show ? "Hide details" : "Details");
            toggle.setIcon(show ? ActionIcons.chevronDown(12) : ActionIcons.chevronRight(12));
            card.revalidate();
            card.repaint();
        });
        headerHost.add(toggle, BorderLayout.EAST);
        card.body().add(drawer, BorderLayout.CENTER);
    }

    /** Theme-aware collapsible drawer displaying raw error text with a Copy button. */
    private static final class ErrorDetailsDrawer extends JPanel {
        private final JLabel caption = LabelUtils.plain("Error details");
        private final JTextArea area;

        ErrorDetailsDrawer(String rawDetails) {
            super(new BorderLayout(0, UiTokens.SPACE_1));
            setOpaque(false);

            CopyButton copyBtn = CopyButton.compactLabeled(
                    "Copy error", "Copy full error details to clipboard", () -> rawDetails);
            JPanel toolbar = new JPanel(new BorderLayout(UiTokens.SPACE_2, 0));
            toolbar.setOpaque(false);
            toolbar.add(caption, BorderLayout.WEST);
            toolbar.add(copyBtn, BorderLayout.EAST);

            area = new JTextArea(rawDetails);
            area.setEditable(false);
            area.setLineWrap(true);
            area.setWrapStyleWord(false);
            area.setBorder(BorderFactory.createEmptyBorder(
                    UiTokens.SPACE_2, UiTokens.SPACE_2, UiTokens.SPACE_2, UiTokens.SPACE_2));
            area.getAccessibleContext().setAccessibleName("Full error details");
            JScrollPane scrollPane = DsScrollPane.style(new JScrollPane(area), true);
            scrollPane.setPreferredSize(new Dimension(560, 120));

            add(toolbar, BorderLayout.NORTH);
            add(scrollPane, BorderLayout.CENTER);
            setVisible(false);
            refreshTheme();
        }

        void refreshTheme() {
            if (area == null) {
                return;
            }
            Font base = UIManager.getFont("Label.font");
            setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createEmptyBorder(UiTokens.SPACE_2, 0, 0, 0),
                    BorderFactory.createCompoundBorder(
                            BorderFactory.createMatteBorder(1, 0, 0, 0, ThemeColors.separator()),
                            BorderFactory.createEmptyBorder(UiTokens.SPACE_2, 0, 0, 0))));
            caption.setFont(UiTokens.caption(base));
            caption.setForeground(ThemeColors.secondaryText(ThemeColors.surface()));
            area.setFont(UiTokens.mono(base, -1f));
            area.setForeground(ThemeColors.foreground());
            area.setBackground(ThemeColors.codeBackground());
        }

        @Override
        public void updateUI() {
            super.updateUI();
            if (area != null) {
                refreshTheme();
            }
        }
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
        verdictPage.removeAll();
        mountChartIn(liveChartSlot, true);
        runModes.show(runPageHost, "LIVE");
        stop.setEnabled(true);
        show(View.RUN);
        showProgress();
        refresh.start();
        syncSpinnerTimer();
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

    private void mountChartIn(JPanel slot, boolean showFitToggle) {
        liveChartSlot.removeAll();
        verdictChartSlot.removeAll();
        fitLiveToggle.setVisible(showFitToggle);
        slot.add(chartCard, BorderLayout.CENTER);
        slot.revalidate();
        slot.repaint();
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
            prodWarningPill.setVisible(policy.allowProduction());
            meshKubectl = kubectl;
            mesh = new ChaosMesh();
            reviewed = null;
            show(View.SETUP);
            List<String> after = now.namespaces().stream().sorted().toList();
            if (!after.equals(before)) {
                setup.setNamespaces(after);
            }
            if (kubectlChanged) {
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
        if (test == null || reviewed == null) {
            return;
        }
        Duration left = test.remaining();
        boolean faultActive = test.faultMayBeActive();
        phasePill.setText(test.activity());
        phasePill.setTone(faultActive ? DsPill.Tone.ERROR : DsPill.Tone.ACCENT);
        if (running()) {
            if (MotionTokens.isReduceMotionEnabled()) {
                phasePill.withStatusDot(true);
            } else {
                phasePill.withStatusDot(false);
                phasePill.setIcon(spinnerIcon);
            }
        } else {
            phasePill.withStatusDot(false);
            phasePill.setIcon(null);
        }

        String podsText = test.affectedPods().isEmpty()
                ? ""
                : "Hit: " + String.join(", ", new TreeSet<>(test.affectedPods()));
        livePodsLabel.setText(podsText);
        liveClockLabel.setText(left.isZero() ? "" : ChaosReview.clock(left.toSeconds() + 1) + " left");

        List<RunPhasesSnapshot> runs = new ArrayList<>(test.steps().stream().map(ChaosTest.Step::run).toList());
        RunPhasesSnapshot currentSnap = test.load().snapshot();
        if (running()) {
            runs.add(currentSnap);
        }
        List<Interval> timeline = test.load().timeline();
        chart.show(reviewed.levels(), timeline, runs, !running());

        if (running()) {
            updateLiveKpis(currentSnap, timeline, left);
            livePhaseBar.update(currentSnap, faultActive);
        }
    }

    private void updateLiveKpis(RunPhasesSnapshot snap, List<Interval> timeline, Duration left) {
        ChaosPlan plan = reviewed.plan();
        long slaMs = plan.sla().p95Millis();
        double slaErr = plan.sla().maxErrorPercent();

        if (timeline.isEmpty()) {
            liveP95Tile.set("\u2014", "SLA \u2264 " + slaMs + " ms", false);
            liveErrTile.set("\u2014", "SLA \u2264 " + ChaosVerdict.percent(slaErr), false);
            liveRateTile.set("\u2014", "Waiting for samples", false);
        } else {
            Interval latest = timeline.get(timeline.size() - 1);
            long delta = latest.p95Millis() - slaMs;
            liveP95Tile.set(latest.p95Millis() + " ms",
                    delta > 0 ? "+" + delta + " ms over SLA" : "Within " + slaMs + " ms SLA",
                    delta > 0);
            double errPct = latest.errorRate() * 100.0;
            liveErrTile.set(ChaosVerdict.percent(errPct),
                    latest.errors() + " / " + latest.samples() + " reqs \u00b7 \u2264 " + ChaosVerdict.percent(slaErr),
                    errPct > slaErr);
            double rps = latest.length().isZero() ? 0.0 : latest.samples() * 1000.0 / latest.length().toMillis();
            double baseRps = snap.phase(RunPhase.BASELINE)
                    .map(p -> p.duration().isZero() ? 0.0 : p.requests().samples() * 1000.0 / p.duration().toMillis())
                    .orElse(0.0);
            String rateSub = baseRps > 0
                    ? String.format(Locale.ROOT, "Baseline %.1f /s", baseRps)
                    : "Current interval";
            liveRateTile.set(String.format(Locale.ROOT, "%.1f /s", rps), rateSub, false);
        }
        liveLeftTile.set(left.isZero() ? "\u2014" : ChaosReview.clock(left.toSeconds() + 1),
                "Auto-stop at " + ChaosVerdict.percent(plan.stopErrorPercent()), false);
    }

    private void stopTest() {
        stop.setEnabled(false);
        test.cancel();
    }

    private void finish(ChaosVerdict result) {
        refresh.stop();
        verdict = result;
        syncSpinnerTimer();
        showProgress();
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
        verdictPage.removeAll();
        mountChartIn(verdictChartSlot, false);
        runModes.show(runPageHost, "VERDICT");

        // 1. Cleanup warning (if any)
        if (!result.cleanupProblem().isEmpty()) {
            addCallout(verdictPage, DsCard.Variant.ERROR, "The fault may still be active", result.cleanupProblem());
        }

        // 2. Compact Verdict Banner Card
        BreakingPoint search = reviewed.levels().isSearch() ? new BreakingPoint(reviewed.levels(), test.steps()) : null;
        DsCard.Variant outcomeVariant = switch (result.outcome()) {
            case PASSED -> DsCard.Variant.SUCCESS;
            case FAILED -> DsCard.Variant.ERROR;
            case INCONCLUSIVE -> DsCard.Variant.WARNING;
        };
        DsPill.Tone outcomeTone = switch (result.outcome()) {
            case PASSED -> DsPill.Tone.SUCCESS;
            case FAILED -> DsPill.Tone.ERROR;
            case INCONCLUSIVE -> DsPill.Tone.WARNING;
        };
        DsCard banner = new DsCard(outcomeVariant,
                search == null ? result.outcome().label() : search.title(), null);

        JPanel bannerBadges = new JPanel(new FlowLayout(FlowLayout.RIGHT, UiTokens.SPACE_1, 0));
        bannerBadges.setOpaque(false);
        bannerBadges.add(new DsPill(result.outcome().label(), outcomeTone).withStatusDot(true));
        result.recoveredAfter().ifPresent(time -> {
            String rec = time.toSeconds() == 0 ? "Immediate recovery" : "Recovered in " + time.toSeconds() + " s";
            DsPill recPill = new DsPill(rec, DsPill.Tone.SUCCESS).monoFont();
            recPill.setToolTipText(ChaosVerdict.describeRecovery(time));
            bannerBadges.add(recPill);
        });
        banner.setHeaderTrailing(bannerBadges);

        String primaryReason = search == null ? result.reason() : search.summary();
        ChaosErrorSummary reasonSummary = search == null
                ? ChaosErrorSummary.summarize(primaryReason, context, ChaosErrorSummary.Source.GENERAL, meshKubectl)
                : new ChaosErrorSummary(primaryReason, "", false);
        List<String> lines = new ArrayList<>(List.of(reasonSummary.summary()));
        lines.addAll(result.notes());
        banner.setBodyLayout(new BorderLayout(0, 0));
        JPanel bannerRow = new JPanel(new BorderLayout(UiTokens.SPACE_2, 0));
        bannerRow.setOpaque(false);
        bannerRow.add(new DsDescription(String.join("\n", lines)), BorderLayout.CENTER);
        banner.body().add(bannerRow, BorderLayout.NORTH);
        if (reasonSummary.hasDetails()) {
            attachErrorDetails(banner, bannerRow, reasonSummary.details());
        }
        verdictPage.add(banner);
        verdictPage.add(gap());

        // 3. 4-Tile Verdict KPI Strip
        verdictPage.add(verdictKpiStrip(result, search));
        verdictPage.add(gap());

        // 4. Space-Optimized Chart ABOVE the Results Table
        verdictPage.add(verdictChartSlot);
        verdictPage.add(gap());

        // 5. Sortable Results Table Card
        if (!result.rows().isEmpty()) {
            String tableTitle = search == null ? "Results by request" : "p95 by request across fault levels";
            DsCard tableCard = new DsCard(DsCard.Variant.SUBTLE, tableTitle,
                    "Hover any metric for p50 / p99 / min / max / samples");
            tableCard.setBodyLayout(new BorderLayout());
            JComponent tableView = search == null ? singleLevelTable(result.rows()) : breakingPointTable(search);
            tableCard.body().add(tableView, BorderLayout.CENTER);
            verdictPage.add(tableCard);
            verdictPage.add(gap());
        }

        // 6. Quiet 1-line AI privacy disclosure at the very bottom
        JPanel disclosure = new JPanel(new BorderLayout(UiTokens.SPACE_2, 0));
        disclosure.setOpaque(false);
        disclosure.setAlignmentX(LEFT_ALIGNMENT);
        JLabel infoIcon = new JLabel(SettingsIcon.INFO.at(14));
        infoIcon.setVerticalAlignment(SwingConstants.TOP);
        disclosure.add(infoIcon, BorderLayout.WEST);
        disclosure.add(new DsDescription(
                "Explain sends these results (including cluster, app, and pod names) to your active chat model; "
                        + "in Agent mode it can also read your plan and Grafana connectors."),
                BorderLayout.CENTER);
        verdictPage.add(disclosure);
        verdictPage.add(gap());

        verdictPage.revalidate();
        verdictPage.repaint();
    }

    private JComponent verdictKpiStrip(ChaosVerdict result, BreakingPoint search) {
        JPanel grid = new JPanel(new GridLayout(1, 4, UiTokens.SPACE_2, 0));
        grid.setOpaque(false);
        grid.setAlignmentX(LEFT_ALIGNMENT);

        ChaosPlan plan = reviewed.plan();
        List<ChaosTest.Step> steps = test.steps();
        long peakFaultP95 = steps.stream()
                .map(s -> s.run().phase(RunPhase.FAULT))
                .flatMap(Optional::stream)
                .map(p -> p.requests().percentiles())
                .flatMap(Optional::stream)
                .mapToLong(p -> p.p95Millis())
                .max().orElse(0L);
        double peakFaultErr = steps.stream()
                .map(s -> s.run().phase(RunPhase.FAULT))
                .flatMap(Optional::stream)
                .mapToDouble(p -> p.requests().errorRate() * 100.0)
                .max().orElse(0.0);
        boolean hadFaultPhase = steps.stream().anyMatch(s -> s.run().phase(RunPhase.FAULT).isPresent());

        KpiTile first = new KpiTile(search != null ? "Safe ceiling" : "Baseline p95");
        if (search != null) {
            Optional<String> held = steps.stream()
                    .filter(s -> s.verdict().outcome() == ChaosVerdict.Outcome.PASSED)
                    .reduce((a, b) -> b)
                    .map(s -> s.plan().kind().level());
            first.set(held.orElse("None"), held.isPresent() ? "Highest passing level" : "Broke at first level",
                    held.isEmpty());
        } else {
            long baseP95 = steps.isEmpty() ? 0
                    : steps.get(0).run().phase(RunPhase.BASELINE)
                            .flatMap(p -> p.requests().percentiles())
                            .map(p -> p.p95Millis()).orElse(0L);
            first.set(baseP95 > 0 ? baseP95 + " ms" : "\u2014", "Healthy baseline", false);
        }

        KpiTile p95Tile = new KpiTile("Peak fault p95");
        p95Tile.set(peakFaultP95 > 0 ? peakFaultP95 + " ms" : "\u2014",
                "SLA \u2264 " + plan.sla().p95Millis() + " ms", peakFaultP95 > plan.sla().p95Millis());

        KpiTile errTile = new KpiTile("Peak fault errors");
        errTile.set(hadFaultPhase ? ChaosVerdict.percent(peakFaultErr) : "\u2014",
                "SLA \u2264 " + ChaosVerdict.percent(plan.sla().maxErrorPercent()),
                hadFaultPhase && peakFaultErr > plan.sla().maxErrorPercent());

        TreeSet<String> allAffectedPods = new TreeSet<>(result.affectedPods());
        steps.forEach(s -> allAffectedPods.addAll(s.verdict().affectedPods()));
        KpiTile podsTile = new KpiTile("Pods affected");
        int affected = allAffectedPods.size();
        int matched = reviewed.pods().size();
        podsTile.set(affected + " of " + Math.max(affected, matched),
                affected == 0 ? "No pod confirmed" : "Hover for pod names", false);
        if (!allAffectedPods.isEmpty()) {
            podsTile.setToolTipText(String.join(", ", allAffectedPods));
        }

        grid.add(first);
        grid.add(p95Tile);
        grid.add(errTile);
        grid.add(podsTile);
        return grid;
    }

    /** Typed latency cell so Swing's RowSorter sorts numerically while rendering formatted text. */
    record MetricCell(String text, long sortMillis) implements Comparable<MetricCell> {
        static MetricCell of(Stats stats) {
            long key = stats == null ? Long.MAX_VALUE
                    : stats.percentiles().map(p -> p.p95Millis()).orElse(Long.MAX_VALUE - 1);
            return new MetricCell(ChaosVerdict.describe(stats), key);
        }

        static MetricCell parse(String text) {
            long key = Long.MAX_VALUE;
            if (text != null) {
                int ms = text.indexOf(" ms");
                if (ms > 0) {
                    try {
                        key = Long.parseLong(text.substring(0, ms).trim());
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
            return new MetricCell(text == null ? "" : text, key);
        }

        @Override
        public int compareTo(MetricCell other) {
            return Long.compare(this.sortMillis, other.sortMillis);
        }

        @Override
        public String toString() {
            return text;
        }
    }

    private static JComponent singleLevelTable(List<ChaosVerdict.Row> rows) {
        DefaultTableModel model = new DefaultTableModel(new Object[]{"Name", "Baseline p95", "Fault p95",
                "Recovery p95", "During fault", "After fault"}, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }

            @Override
            public Class<?> getColumnClass(int columnIndex) {
                return (columnIndex >= 1 && columnIndex <= 3) ? MetricCell.class : String.class;
            }
        };
        rows.forEach(row -> model.addRow(new Object[]{
                row.name(),
                MetricCell.of(row.baseline()),
                MetricCell.of(row.fault()),
                MetricCell.of(row.recovery()),
                ChaosVerdict.describe(row.duringFault()),
                ChaosVerdict.describe(row.afterFault())
        }));
        JTable table = DsTable.style(new JTable(model));
        table.setAutoCreateRowSorter(true);
        table.getAccessibleContext().setAccessibleName("Results by request");
        table.setFillsViewportHeight(false);
        table.getColumnModel().getColumn(0).setPreferredWidth(NAME_COLUMN_WIDTH);

        DefaultTableCellRenderer metricsRenderer = new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable source, Object value, boolean selected,
                                                           boolean focused, int row, int column) {
                super.getTableCellRendererComponent(source, value, selected, focused, row, column);
                int modelRow = source.convertRowIndexToModel(row);
                int modelCol = source.convertColumnIndexToModel(column);
                ChaosVerdict.Row data = rows.get(modelRow);
                Stats stats = modelCol == 1 ? data.baseline() : modelCol == 2 ? data.fault() : data.recovery();
                setHorizontalAlignment(SwingConstants.RIGHT);
                setFont(UiTokens.mono(UIManager.getFont("Label.font"), -1f));
                setForeground(ThemeColors.foreground());
                setToolTipText(statsTooltip(stats));
                return this;
            }
        };
        for (int col = 1; col <= 3; col++) {
            table.getColumnModel().getColumn(col).setCellRenderer(metricsRenderer);
        }

        DefaultTableCellRenderer statusRenderer = statusCellRenderer();
        table.getColumnModel().getColumn(4).setCellRenderer(statusRenderer);
        table.getColumnModel().getColumn(5).setCellRenderer(statusRenderer);

        JPanel panel = new JPanel(new BorderLayout());
        panel.setOpaque(false);
        panel.add(table.getTableHeader(), BorderLayout.NORTH);
        panel.add(table, BorderLayout.CENTER);
        return panel;
    }

    private static JComponent breakingPointTable(BreakingPoint search) {
        List<String> columns = new ArrayList<>(List.of("Name", "Breaks at", "Baseline"));
        search.steps().forEach(step -> columns.add(step.plan().kind().level()));
        DefaultTableModel model = new DefaultTableModel(columns.toArray(), 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }

            @Override
            public Class<?> getColumnClass(int columnIndex) {
                return columnIndex >= 2 ? MetricCell.class : String.class;
            }
        };
        List<BreakingPoint.Line> lines = search.lines();
        lines.forEach(line -> {
            List<Object> cells = new ArrayList<>(List.of(line.name(), line.breaksAt(), MetricCell.parse(line.baseline())));
            line.cells().forEach(cell -> cells.add(MetricCell.parse(cell.text())));
            model.addRow(cells.toArray());
        });
        JTable table = DsTable.style(new JTable(model));
        table.setAutoCreateRowSorter(true);
        table.getAccessibleContext().setAccessibleName("p95 by name and fault level");
        table.setFillsViewportHeight(false);
        table.getColumnModel().getColumn(0).setPreferredWidth(NAME_COLUMN_WIDTH);

        DefaultTableCellRenderer cells = new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable source, Object value, boolean selected,
                                                           boolean focused, int row, int column) {
                super.getTableCellRendererComponent(source, value, selected, focused, row, column);
                int modelRow = source.convertRowIndexToModel(row);
                int shown = source.convertColumnIndexToModel(column);
                BreakingPoint.Line line = lines.get(modelRow);
                boolean broke = shown == 1 ? line.broke() : shown > 2 && line.cells().get(shown - 3).broke();
                Font mono = UiTokens.mono(UIManager.getFont("Label.font"), -1f);
                setFont(broke ? mono.deriveFont(Font.BOLD) : mono);
                setHorizontalAlignment(shown == 1 ? SwingConstants.LEFT : SwingConstants.RIGHT);
                String text = String.valueOf(value);
                // Never rely on color alone: prefix breached cells with a dot marker and bold typography.
                setText(broke ? "\u25cf " + text : text);
                if (!selected) {
                    setBackground(broke && shown > 1 ? ThemeColors.errorSoft() : ThemeColors.canvas());
                }
                if (broke) {
                    setForeground(ThemeColors.error());
                } else if (shown == 1 && ChaosVerdict.describe(ChaosSla.Result.MET).equals(text)) {
                    setForeground(ThemeColors.success());
                    setText("\u25cf " + text);
                } else {
                    setForeground(ThemeColors.foreground());
                }
                setToolTipText(breakingPointCellTooltip(search, line.name(), shown, text, broke));
                return this;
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

    private static DefaultTableCellRenderer statusCellRenderer() {
        return new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable source, Object value, boolean selected,
                                                           boolean focused, int row, int column) {
                super.getTableCellRendererComponent(source, value, selected, focused, row, column);
                String text = String.valueOf(value);
                boolean broke = ChaosVerdict.describe(ChaosSla.Result.BROKEN).equals(text);
                boolean met = ChaosVerdict.describe(ChaosSla.Result.MET).equals(text);
                setText("\u25cf " + text);
                setFont(broke ? UiTokens.label(UIManager.getFont("Label.font"))
                        : UiTokens.body(UIManager.getFont("Label.font")));
                setForeground(broke ? ThemeColors.error()
                        : met ? ThemeColors.success()
                        : ThemeColors.secondaryText(ThemeColors.canvas()));
                setToolTipText(text);
                return this;
            }
        };
    }

    private static String statsTooltip(Stats stats) {
        if (stats == null) {
            return "No samples completed in this phase";
        }
        StringBuilder tip = new StringBuilder();
        stats.percentiles().ifPresent(p -> tip.append("p50: ").append(p.p50Millis())
                .append(" ms \u00b7 p95: ").append(p.p95Millis())
                .append(" ms \u00b7 p99: ").append(p.p99Millis()).append(" ms \u00b7 "));
        tip.append("min: ").append(stats.minMillis()).append(" ms \u00b7 max: ").append(stats.maxMillis())
                .append(" ms \u00b7 ").append(stats.samples()).append(" samples");
        if (stats.jmeterErrors() > 0) {
            tip.append(" (").append(stats.jmeterErrors()).append(" errors, ")
                    .append(ChaosVerdict.percent(stats.errorRate() * 100.0)).append(")");
        }
        return tip.toString();
    }

    private static String breakingPointCellTooltip(BreakingPoint search, String name, int col, String text, boolean broke) {
        if (col == 1) {
            return broke ? "SLA first broke at " + text : "SLA verdict: " + text;
        }
        if (col == 2 && !search.steps().isEmpty()) {
            return search.steps().get(0).verdict().rows().stream()
                    .filter(r -> r.name().equals(name)).findFirst()
                    .map(r -> statsTooltip(r.baseline())).orElse(text);
        }
        int stepIdx = col - 3;
        if (stepIdx >= 0 && stepIdx < search.steps().size()) {
            return search.steps().get(stepIdx).verdict().rows().stream()
                    .filter(r -> r.name().equals(name)).findFirst()
                    .map(r -> (broke ? "SLA breached \u2014 " : "") + statsTooltip(r.fault())).orElse(text);
        }
        return text;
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
        boolean isRunning = running();
        boolean done = view == View.RUN && !isRunning;

        stepperBar.setVisible(view != View.OFF);
        settingsShortcut.setEnabled(!isRunning);
        refreshClusterBtn.setEnabled(!isRunning && !probingCluster);

        stepConfigure.setState(view == View.SETUP ? StepChip.State.ACTIVE : StepChip.State.DONE);
        stepReview.setState(view == View.REVIEW ? StepChip.State.ACTIVE
                : view == View.RUN ? StepChip.State.DONE : StepChip.State.UPCOMING);
        stepRun.setState(view == View.RUN ? StepChip.State.ACTIVE : StepChip.State.UPCOMING);

        review.setVisible(view == View.SETUP);
        back.setVisible(view == View.REVIEW);
        start.setVisible(view == View.REVIEW);
        stop.setVisible(view == View.RUN && isRunning);
        close.setVisible(!stop.isVisible());
        again.setVisible(done);
        copy.setVisible(done);
        explain.setVisible(done);
        retry.setVisible(done && verdict != null && !verdict.cleanupProblem().isEmpty());

        footerHint.setText(switch (view) {
            case SETUP -> "Preflight validates cluster permissions & matching pods on Review";
            case RUN -> isRunning ? "Hover or press \u2190/\u2192 on chart to inspect intervals" : "";
            default -> "";
        });
        footerHint.setVisible(!footerHint.getText().isEmpty());

        // Keep accidental Enter from triggering chaos on Review
        getRootPane().setDefaultButton(null);

        pages.show(body, view.name());
        body.revalidate();
        body.repaint();
        DsMnemonics.install(getRootPane());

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
        spinnerTimer.stop();
        copyResetTimer.stop();
        if (lafListenerRegistered) {
            UIManager.removePropertyChangeListener(lafListener);
            UIManager.getDefaults().removePropertyChangeListener(lafListener);
            lafListenerRegistered = false;
        }
        cluster.shutdown();
        super.dispose();
    }

    @Override
    public void refreshTheme() {
        super.refreshTheme();
        dialogHeader().setIcon(headerIcon());
        if (stepperBar != null) {
            stepperBar.setBackground(ThemeColors.surface());
            stepperBar.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(0, 0, 1, 0, ThemeColors.separator()),
                    BorderFactory.createEmptyBorder(UiTokens.SPACE_2, UiTokens.SPACE_4,
                            UiTokens.SPACE_2, UiTokens.SPACE_4)));
            stepConfigure.refreshTheme();
            stepReview.refreshTheme();
            stepRun.refreshTheme();
        }
        if (setup != null) {
            setup.refreshTheme();
        }
        if (chartCard != null) {
            chartCard.refreshTheme();
        }
        Font base = UIManager.getFont("Label.font");
        if (alertBanner != null) {
            alertBanner.refreshTheme();
            alertIcon.setForeground(ThemeColors.error());
            alertSummary.setFont(UiTokens.body(base));
            alertSummary.setForeground(ThemeColors.foreground());
            alertDetailsCaption.setFont(UiTokens.caption(base));
            alertDetailsCaption.setForeground(ThemeColors.secondaryText(ThemeColors.surface()));
            alertDetailsArea.setFont(UiTokens.mono(base, -1f));
            alertDetailsArea.setForeground(ThemeColors.foreground());
            alertDetailsArea.setBackground(ThemeColors.codeBackground());
            alertDetailsPanel.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createEmptyBorder(UiTokens.SPACE_2, 0, 0, 0),
                    BorderFactory.createCompoundBorder(
                            BorderFactory.createMatteBorder(1, 0, 0, 0, ThemeColors.separator()),
                            BorderFactory.createEmptyBorder(UiTokens.SPACE_2, 0, 0, 0))));
        }
        if (footerHint != null) {
            footerHint.setFont(UiTokens.caption(base));
            footerHint.setForeground(ThemeColors.secondaryText(ThemeColors.canvas()));
        }
        if (livePodsLabel != null) {
            livePodsLabel.setFont(UiTokens.mono(base, -1f));
            livePodsLabel.setForeground(ThemeColors.secondaryText(ThemeColors.surface()));
        }
        if (liveClockLabel != null) {
            liveClockLabel.setFont(UiTokens.mono(base, -1f).deriveFont(Font.BOLD));
            liveClockLabel.setForeground(ThemeColors.foreground());
        }
        for (KpiTile tile : new KpiTile[]{liveP95Tile, liveErrTile, liveRateTile, liveLeftTile}) {
            if (tile != null) {
                tile.refreshTheme();
            }
        }
        if (chart != null) {
            chart.revalidate();
            chart.repaint();
        }
        refreshDynamicTree(reviewPage);
        refreshDynamicTree(verdictPage);
        revalidate();
        repaint();
    }

    private static void refreshDynamicTree(java.awt.Container root) {
        if (root == null) {
            return;
        }
        for (Component child : root.getComponents()) {
            if (child instanceof ErrorDetailsDrawer drawer) {
                drawer.refreshTheme();
            } else if (child instanceof DsCard card) {
                card.refreshTheme();
            }
            if (child instanceof java.awt.Container container) {
                refreshDynamicTree(container);
            }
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

    /** Compact H3 KPI metric tile used in Live Run and Verdict views. */
    private static final class KpiTile extends DsCard {
        private final JLabel nameLabel;
        private final JLabel valueLabel;
        private final JLabel subLabel;
        private boolean alert;

        KpiTile(String name) {
            super(Variant.SUBTLE);
            setBodyLayout(new BoxLayout(body(), BoxLayout.Y_AXIS));
            nameLabel = LabelUtils.plain(name);
            valueLabel = LabelUtils.plain("\u2014");
            subLabel = LabelUtils.plain(" ");
            nameLabel.setAlignmentX(LEFT_ALIGNMENT);
            valueLabel.setAlignmentX(LEFT_ALIGNMENT);
            subLabel.setAlignmentX(LEFT_ALIGNMENT);
            body().add(nameLabel);
            body().add(Box.createVerticalStrut(2));
            body().add(valueLabel);
            body().add(Box.createVerticalStrut(2));
            body().add(subLabel);
            refreshTheme();
        }

        void set(String value, String sub, boolean alert) {
            this.alert = alert;
            valueLabel.setText(value);
            subLabel.setText(sub);
            refreshTheme();
        }

        @Override
        public void refreshTheme() {
            super.refreshTheme();
            if (nameLabel == null) {
                return;
            }
            Font base = UIManager.getFont("Label.font");
            nameLabel.setFont(UiTokens.caption(base));
            nameLabel.setForeground(ThemeColors.secondaryText(ThemeColors.surface()));
            valueLabel.setFont(UiTokens.mono(base, 3f).deriveFont(Font.BOLD));
            valueLabel.setForeground(alert ? ThemeColors.error() : ThemeColors.foreground());
            subLabel.setFont(UiTokens.caption(base));
            subLabel.setForeground(alert ? ThemeColors.error() : ThemeColors.secondaryText(ThemeColors.surface()));
        }
    }

    /** Step indicator chip for the 3-step Configure -> Review -> Run & Verdict header strip. */
    private static final class StepChip extends JPanel {
        enum State { UPCOMING, ACTIVE, DONE }

        private final int number;
        private final JLabel badge = LabelUtils.plain("");
        private final JLabel label;
        private State state = State.UPCOMING;

        StepChip(int number, String text, Runnable onClick) {
            super(new FlowLayout(FlowLayout.LEFT, UiTokens.SPACE_1, 0));
            this.number = number;
            setOpaque(false);
            badge.setHorizontalAlignment(SwingConstants.CENTER);
            badge.setPreferredSize(new Dimension(20, 20));
            label = LabelUtils.plain(text);
            add(badge);
            add(label);
            if (onClick != null) {
                setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                addMouseListener(new java.awt.event.MouseAdapter() {
                    @Override
                    public void mouseClicked(java.awt.event.MouseEvent e) {
                        onClick.run();
                    }
                });
            }
            refreshTheme();
        }

        void setState(State next) {
            this.state = next;
            badge.setText(next == State.DONE ? "\u2713" : Integer.toString(number));
            refreshTheme();
            repaint();
        }

        void refreshTheme() {
            Font base = UIManager.getFont("Label.font");
            badge.setFont(UiTokens.caption(base).deriveFont(Font.BOLD));
            badge.setForeground(switch (state) {
                case ACTIVE -> ThemeColors.onAccent();
                case DONE -> ThemeColors.accent();
                case UPCOMING -> ThemeColors.secondaryText(ThemeColors.surface());
            });
            label.setFont(state == State.ACTIVE ? UiTokens.label(base) : UiTokens.caption(base));
            label.setForeground(switch (state) {
                case ACTIVE -> ThemeColors.foreground();
                case DONE -> ThemeColors.accent();
                case UPCOMING -> ThemeColors.secondaryText(ThemeColors.surface());
            });
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                Color fill = switch (state) {
                    case ACTIVE -> ThemeColors.accent();
                    case DONE -> ThemeColors.accentSoft();
                    case UPCOMING -> ThemeColors.separator();
                };
                g.setColor(fill);
                Rectangle b = badge.getBounds();
                g.fill(new RoundRectangle2D.Float(b.x, b.y, b.width, b.height, b.height, b.height));
            } finally {
                g.dispose();
            }
        }
    }

    /** 4-stage live progress bar (Warm-up, Baseline, Fault, Recovery) inside the Live Run status card. */
    private static final class LivePhaseBar extends JPanel {
        private final JLabel[] labels = new JLabel[4];
        private final int[] states = new int[4]; // 0 = pending, 1 = active, 2 = done
        private boolean faultActive;

        LivePhaseBar() {
            super(new GridLayout(1, 4, UiTokens.SPACE_2, 0));
            setOpaque(false);
            String[] names = {"Warm-up", "Baseline", "Fault", "Recovery"};
            for (int i = 0; i < 4; i++) {
                final int idx = i;
                JPanel cell = new JPanel(new BorderLayout(0, 3)) {
                    @Override
                    protected void paintComponent(Graphics graphics) {
                        super.paintComponent(graphics);
                        Graphics2D g = (Graphics2D) graphics.create();
                        try {
                            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                            Color fill = states[idx] == 2 ? ThemeColors.success()
                                    : states[idx] == 1 ? (idx == 2 && faultActive ? ThemeColors.error() : ThemeColors.accent())
                                    : ThemeColors.separator();
                            g.setColor(fill);
                            g.fill(new RoundRectangle2D.Float(0, 0, getWidth(), 5, 5, 5));
                        } finally {
                            g.dispose();
                        }
                    }
                };
                cell.setOpaque(false);
                cell.setBorder(BorderFactory.createEmptyBorder(7, 0, 0, 0));
                labels[i] = LabelUtils.plain(names[i]);
                labels[i].setFont(UiTokens.caption(UIManager.getFont("Label.font")));
                cell.add(labels[i], BorderLayout.SOUTH);
                add(cell);
            }
        }

        void update(RunPhasesSnapshot snap, boolean faultActive) {
            this.faultActive = faultActive;
            int activeStage = 0;
            if (snap.phase(RunPhase.RECOVERY).isPresent()) {
                activeStage = 3;
            } else if (snap.phase(RunPhase.FAULT).isPresent() || snap.phase(RunPhase.INJECTING).isPresent()
                    || snap.phase(RunPhase.RECOVERING).isPresent()) {
                activeStage = 2;
            } else if (snap.phase(RunPhase.BASELINE).isPresent()) {
                activeStage = 1;
            }
            for (int i = 0; i < 4; i++) {
                states[i] = i < activeStage ? 2 : i == activeStage ? 1 : 0;
                labels[i].setForeground(states[i] == 2 ? ThemeColors.success()
                        : states[i] == 1 ? (i == 2 && faultActive ? ThemeColors.error() : ThemeColors.foreground())
                        : ThemeColors.secondaryText(ThemeColors.surface()));
            }
            repaint();
        }
    }
}
