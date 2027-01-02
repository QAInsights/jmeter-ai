package org.qainsights.jmeter.ai.gui;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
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
import java.awt.RenderingHints;
import java.awt.event.ActionEvent;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.awt.geom.RoundRectangle2D;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import javax.accessibility.AccessibleContext;
import javax.accessibility.AccessibleRole;
import javax.accessibility.AccessibleState;
import javax.accessibility.AccessibleStateSet;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SwingConstants;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import org.qainsights.jmeter.ai.chaos.ChaosApp;
import org.qainsights.jmeter.ai.chaos.ChaosFault;
import org.qainsights.jmeter.ai.chaos.ChaosLevels;
import org.qainsights.jmeter.ai.chaos.ChaosPlan;
import org.qainsights.jmeter.ai.chaos.ChaosPreset;
import org.qainsights.jmeter.ai.chaos.ChaosRequest;
import org.qainsights.jmeter.ai.chaos.ChaosReview;
import org.qainsights.jmeter.ai.chaos.ChaosSla;
import org.qainsights.jmeter.ai.chaos.ChaosTarget;
import org.qainsights.jmeter.ai.chaos.ChaosYaml;
import org.qainsights.jmeter.ai.chaos.RemoteServers;
import org.qainsights.jmeter.ai.gui.ds.DsButton;
import org.qainsights.jmeter.ai.gui.ds.DsCard;
import org.qainsights.jmeter.ai.gui.ds.DsDescription;
import org.qainsights.jmeter.ai.gui.ds.DsField;
import org.qainsights.jmeter.ai.gui.ds.DsPill;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/**
 * The H3 setup surface of a chaos test: Target, Fault &amp; Mode (with preset tiles and goal selector),
 * SLA &amp; Safety Guard, and Schedule &amp; Load (with live duration and proportional phase preview).
 */
final class ChaosSetupPanel extends JPanel {

    static final String ALL_CONTAINERS = "All containers";
    private static final long MAX_YAML_BYTES = 256 * 1024;
    private static final int SIDE_BY_SIDE_MIN_WIDTH = 700;

    private static final String FAULT_SECONDS = "120";
    private static final String LEVEL_FAULT_SECONDS = "60";
    private static final String LEVEL_RECOVERY_SECONDS = "30";

    private enum Goal {
        ONE_LEVEL("Single level"),
        BREAKING_POINT("Find breaking point");

        private final String label;

        Goal(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /** Carries the offending field alongside the user-facing validation message. */
    static final class InvalidFieldException extends IllegalArgumentException {
        private final DsField field;

        InvalidFieldException(String message, DsField field) {
            super(message);
            this.field = field;
        }

        InvalidFieldException(String message, DsField field, Throwable cause) {
            super(message, cause);
            this.field = field;
        }

        DsField field() {
            return field;
        }
    }

    private final FieldComboBox<String> namespace;
    private final Consumer<String> onNamespace;
    private boolean namespaceEventsMuted;
    private final FieldComboBox<ChaosApp> app = new FieldComboBox<>(ChaosApp::toString);
    private final JComboBox<ChaosPreset> preset = new JComboBox<>(ChaosPreset.values());
    private final FieldComboBox<String> container = new FieldComboBox<>(name -> name);
    private final JComboBox<ChaosSla.Scope> scope = new JComboBox<>(ChaosSla.Scope.values());
    private final JComboBox<Goal> goal = new JComboBox<>(Goal.values());

    private final JTextField amount = number("300");
    private final JTextField step = number("100");
    private final JTextField highest = number("500");
    private final JTextField pods = number("1");
    private final JTextField p95 = number("800");
    private final JTextField errors = decimal("1");
    private final JTextField stopErrors = decimal("50");
    private final JTextField warmUp = number("30");
    private final JTextField baseline = number("120");
    private final JTextField fault = number(FAULT_SECONDS);
    private final JTextField recovery = number(FAULT_SECONDS);
    /** Each choice is a list of JMeter servers; the empty one is this machine. */
    private final FieldComboBox<List<String>> loadFrom;

    private final DsField namespaceField;
    private final DsField appField;
    private final DsField podsField;
    private final DsField amountField;
    private final DsField stepField;
    private final DsField highestField;
    private final DsField containerField;
    private final DsField p95Field;
    private final DsField errorsField;
    private final DsField stopErrorsField;
    private final DsField warmUpField;
    private final DsField baselineField;
    private final DsField faultField;
    private final DsField recoveryField;
    private final DsField loadFromField;
    private final List<DsField> allFields = new ArrayList<>();
    private final List<JLabel> fieldLabels = new ArrayList<>();

    private final JLabel podsTotalSuffix = suffixLabel("");
    private final JLabel amountUnit = suffixLabel("ms");
    private final JLabel stepUnit = suffixLabel("ms");
    private final JLabel highestUnit = suffixLabel("ms");
    private final JLabel amountLabel = fieldLabel("Delay");
    private final JLabel fileName = LabelUtils.plain("No Chaos Mesh .yaml file selected");
    private final DsButton chooseFile = new DsButton("Choose file\u2026", DsButton.Kind.OUTLINED).compact();

    private final DsCard targetCard;
    private final DsCard faultCard;
    private final DsCard slaCard;
    private final DsCard scheduleCard;
    private final SegmentedControl<Goal> goalControl;
    private final SegmentedControl<ChaosSla.Scope> scopeControl;
    private final Map<ChaosPreset, PresetTile> presetTiles = new EnumMap<>(ChaosPreset.class);
    private final DsPill totalDurationPill = new DsPill("Total 6:30", DsPill.Tone.NEUTRAL).monoFont();
    private final PhasePreviewBar phasePreviewBar = new PhasePreviewBar();

    private final JPanel paramsHost = new JPanel();
    private final JPanel singleParamsRow = new JPanel(new GridLayout(1, 2, UiTokens.SPACE_3, 0));
    private final JPanel searchParamsRow = new JPanel(new GridLayout(1, 3, UiTokens.SPACE_3, 0));
    private final JPanel levelsPreviewRow = new JPanel(new WrapLayout(FlowLayout.LEFT, UiTokens.SPACE_1, UiTokens.SPACE_1));
    private final JPanel containerRow = new JPanel(new BorderLayout());
    private final DsCard podKillNotice = new DsCard(DsCard.Variant.ERROR);
    private final JPanel fileRow = new JPanel(new BorderLayout(0, UiTokens.SPACE_1));
    private final JPanel bottomPair = new JPanel(new GridBagLayout());
    private boolean bottomStacked;

    private final JComponent amountCell;
    private final JComponent stepCell;
    private final JComponent highestCell;
    private final JComponent containerCell;

    private ChaosYaml yaml;
    private boolean fileLoadFailed;
    private String wantedApp = "";

    ChaosSetupPanel(List<String> namespaces, Consumer<String> onNamespace) {
        super(new GridBagLayout());
        setOpaque(false);
        this.onNamespace = onNamespace;

        namespace = new FieldComboBox<>(namespaces.toArray(String[]::new), name -> name);
        namespace.addActionListener(event -> {
            if (!namespaceEventsMuted) {
                onNamespace.accept(namespace());
            }
        });
        app.addActionListener(event -> showContainers());
        preset.addActionListener(event -> showPreset(true));
        goal.addActionListener(event -> showGoal());
        chooseFile.addActionListener(event -> chooseFile());

        List<String> servers = RemoteServers.configured();
        List<List<String>> places = servers.isEmpty() ? List.of(List.of()) : List.of(List.of(), servers);
        loadFrom = new FieldComboBox<>(places.toArray(List[]::new), ChaosSetupPanel::placeName);

        // Configure accessible names, descriptions, and tooltips on every input
        configureControl(namespace, "Namespace", "Allowed Kubernetes namespace for fault injection",
                "Allowed namespaces configured in Settings \u2192 Chaos Test");
        configureControl(app, "Application", "Running pods grouped by app label in the selected namespace",
                "Running pods grouped by Kubernetes app label in this namespace");
        configureControl(pods, "Pods to hit", "Number of matching pods targeted simultaneously",
                "Number of matching pods to inject the fault into simultaneously");
        configureControl(amount, "Delay", "Fault intensity amount",
                "Initial or single-level fault strength");
        configureControl(step, "Step by", "Increment added to fault intensity per search level",
                "Amount added at each breaking-point search step");
        configureControl(highest, "Up to", "Maximum fault intensity tested in a search",
                "Upper ceiling for the breaking-point search");
        configureControl(container, "Container", "Target container name inside each matching pod",
                "Container inside each pod to apply CPU stress to");
        configureControl(p95, "p95 limit", "Maximum acceptable 95th-percentile response time in milliseconds",
                "Maximum acceptable 95th-percentile response time (ms)");
        configureControl(errors, "Max errors", "Maximum acceptable JMeter error percentage",
                "Maximum acceptable failed request percentage (%)");
        configureControl(stopErrors, "Auto-stop", "Circuit-breaker error percentage that removes the fault early",
                "Automatically removes the fault early if error rate exceeds this threshold (%)");
        configureControl(warmUp, "Warm-up", "Warm-up duration in seconds before measuring baseline",
                "Seconds to warm up JMeter before baseline measurement starts");
        configureControl(baseline, "Baseline", "Baseline measurement duration in seconds",
                "Seconds to measure healthy baseline before injecting the fault");
        configureControl(fault, "Fault", "Fault duration in seconds per level",
                "Seconds the fault remains active (or observed for one-shot faults)");
        configureControl(recovery, "Recovery", "Recovery observation duration in seconds after fault removal",
                "Seconds to verify SLA recovery after the fault is removed");
        configureControl(loadFrom, "Run load from", "JMeter load generator host selection",
                "JMeter servers come from remote_hosts in JMeter properties");
        chooseFile.setToolTipText("Select a Chaos Mesh YAML experiment file from disk");

        // Build DsFields and register for invalid-state clearing & theme refresh
        namespaceField = register(new DsField(namespace));
        appField = register(new DsField(app));
        podsField = register(new DsField(pods, podsTotalSuffix));
        amountField = register(new DsField(amount, amountUnit));
        stepField = register(new DsField(step, stepUnit));
        highestField = register(new DsField(highest, highestUnit));
        containerField = register(new DsField(container));
        p95Field = register(new DsField(p95, "ms"));
        errorsField = register(new DsField(errors, "%"));
        stopErrorsField = register(new DsField(stopErrors, "%"));
        warmUpField = register(new DsField(warmUp, "s"));
        baselineField = register(new DsField(baseline, "s"));
        faultField = register(new DsField(fault, "s"));
        recoveryField = register(new DsField(recovery, "s"));
        loadFromField = register(new DsField(loadFrom));

        // Watch numeric inputs for live duration/level preview & clear invalid state on edit
        for (JTextField text : List.of(pods, amount, step, highest, p95, errors, stopErrors,
                warmUp, baseline, fault, recovery)) {
            text.getDocument().addDocumentListener(new DocumentListener() {
                @Override public void insertUpdate(DocumentEvent e) { onInputEdited(text); }
                @Override public void removeUpdate(DocumentEvent e) { onInputEdited(text); }
                @Override public void changedUpdate(DocumentEvent e) { onInputEdited(text); }
            });
        }
        app.addActionListener(e -> appField.setInvalid(false));
        namespace.addActionListener(e -> namespaceField.setInvalid(false));

        // 1. Target Card
        targetCard = buildTargetCard();

        // 2. Fault & Mode Card
        goalControl = new SegmentedControl<>(goal, Goal::toString, FlowLayout.RIGHT, UiTokens.SPACE_2, 2);
        goalControl.setItemToolTipText(Goal.ONE_LEVEL, "Inject one fixed fault strength and check if SLA holds");
        goalControl.setItemToolTipText(Goal.BREAKING_POINT, "Ramp fault strength in steps until the SLA breaks");
        amountCell = labeledCell(amountLabel, amountField);
        stepCell = labeledCell(fieldLabel("Step by"), stepField);
        highestCell = labeledCell(fieldLabel("Up to"), highestField);
        containerCell = labeledCell(fieldLabel("Container"), containerField);
        faultCard = buildFaultCard();

        // 3. SLA & Safety Guard Card
        scopeControl = new SegmentedControl<>(scope, ChaosSetupPanel::shortScopeLabel, FlowLayout.RIGHT, UiTokens.SPACE_2, 2);
        scopeControl.setItemToolTipText(ChaosSla.Scope.REQUESTS, "Judge SLA limits against every individual request sampler");
        scopeControl.setItemToolTipText(ChaosSla.Scope.TRANSACTIONS, "Judge SLA limits against every Transaction Controller");
        slaCard = buildSlaCard();

        // 4. Schedule & Load Card
        scheduleCard = buildScheduleCard();

        // Assemble root layout
        addCardRow(0, targetCard);
        addCardRow(1, faultCard);

        bottomPair.setOpaque(false);
        layoutBottomPair(false);
        GridBagConstraints pairConstraints = new GridBagConstraints();
        pairConstraints.gridy = 2;
        pairConstraints.weightx = 1;
        pairConstraints.fill = GridBagConstraints.HORIZONTAL;
        pairConstraints.insets = new Insets(0, 0, UiTokens.SPACE_2, 0);
        add(bottomPair, pairConstraints);

        GridBagConstraints filler = new GridBagConstraints();
        filler.gridy = 3;
        filler.weighty = 1;
        add(new JLabel(), filler);

        addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                updateBottomPairLayout();
            }
        });

        refreshTheme();
        showPreset(true);
    }

    private DsCard buildTargetCard() {
        DsCard card = new DsCard(DsCard.Variant.SUBTLE, "Target", "One workload in an allowed namespace");
        card.setBodyLayout(new GridBagLayout());
        addWeightedColumn(card.body(), 0, 0.34, labeledCell(fieldLabel("Namespace"), namespaceField), UiTokens.SPACE_3);
        addWeightedColumn(card.body(), 1, 0.44, labeledCell(fieldLabel("Application"), appField), UiTokens.SPACE_3);
        addWeightedColumn(card.body(), 2, 0.22, labeledCell(fieldLabel("Pods to hit"), podsField), 0);
        return card;
    }

    private DsCard buildFaultCard() {
        DsCard card = new DsCard(DsCard.Variant.SUBTLE, "Fault & Mode", null);
        card.setHeaderTrailing(goalControl);
        JPanel body = new JPanel();
        body.setOpaque(false);
        body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));

        JPanel grid = new JPanel(new GridLayout(2, 3, UiTokens.SPACE_2, UiTokens.SPACE_2));
        grid.setOpaque(false);
        grid.setAlignmentX(LEFT_ALIGNMENT);
        ChaosPreset[] presets = ChaosPreset.values();
        for (int i = 0; i < presets.length; i++) {
            ChaosPreset p = presets[i];
            PresetTile tile = new PresetTile(p, i);
            presetTiles.put(p, tile);
            grid.add(tile);
        }
        body.add(grid);
        body.add(Box.createVerticalStrut(UiTokens.SPACE_3));

        paramsHost.setOpaque(false);
        paramsHost.setLayout(new BoxLayout(paramsHost, BoxLayout.Y_AXIS));
        paramsHost.setAlignmentX(LEFT_ALIGNMENT);

        singleParamsRow.setOpaque(false);
        singleParamsRow.setAlignmentX(LEFT_ALIGNMENT);
        searchParamsRow.setOpaque(false);
        searchParamsRow.setAlignmentX(LEFT_ALIGNMENT);
        levelsPreviewRow.setOpaque(false);
        levelsPreviewRow.setAlignmentX(LEFT_ALIGNMENT);

        containerRow.setOpaque(false);
        containerRow.setAlignmentX(LEFT_ALIGNMENT);
        containerRow.add(containerCell, BorderLayout.CENTER);

        podKillNotice.setAlignmentX(LEFT_ALIGNMENT);
        podKillNotice.setBodyLayout(new BorderLayout(UiTokens.SPACE_2, 0));
        JLabel warnIcon = new JLabel(ActionIcons.warning(16));
        warnIcon.setForeground(ThemeColors.error());
        podKillNotice.body().add(warnIcon, BorderLayout.WEST);
        podKillNotice.body().add(new DsDescription(
                "Irreversible fault: pods are killed immediately. Stop chaos cannot restore them; recovery depends on Kubernetes."),
                BorderLayout.CENTER);

        fileRow.setOpaque(false);
        fileRow.setAlignmentX(LEFT_ALIGNMENT);
        JLabel fileLabel = fieldLabel("Experiment file");
        fileLabel.setLabelFor(chooseFile);
        JPanel fileControls = new JPanel(new BorderLayout(UiTokens.SPACE_2, 0));
        fileControls.setOpaque(false);
        fileControls.add(chooseFile, BorderLayout.WEST);
        fileControls.add(fileName, BorderLayout.CENTER);
        fileRow.add(fileLabel, BorderLayout.NORTH);
        fileRow.add(fileControls, BorderLayout.CENTER);

        body.add(paramsHost);
        card.setBodyLayout(new BorderLayout());
        card.body().add(body, BorderLayout.CENTER);
        return card;
    }

    private DsCard buildSlaCard() {
        DsCard card = new DsCard(DsCard.Variant.SUBTLE, "SLA & Safety", null);
        card.setHeaderTrailing(scopeControl);
        JPanel row = new JPanel(new GridLayout(1, 3, UiTokens.SPACE_2, 0));
        row.setOpaque(false);
        row.add(labeledCell(fieldLabel("p95 limit"), p95Field));
        row.add(labeledCell(fieldLabel("Max errors"), errorsField));
        row.add(labeledCell(fieldLabel("Auto-stop"), stopErrorsField));

        card.setBodyLayout(new BorderLayout(0, UiTokens.SPACE_2));
        card.body().add(row, BorderLayout.NORTH);
        card.body().add(new DsDescription("Judged in baseline, during the fault, and after recovery."), BorderLayout.SOUTH);
        return card;
    }

    private DsCard buildScheduleCard() {
        DsCard card = new DsCard(DsCard.Variant.SUBTLE, "Schedule & Load", null);
        card.setHeaderTrailing(totalDurationPill);
        JPanel body = new JPanel();
        body.setOpaque(false);
        body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));

        JPanel phasesGrid = new JPanel(new GridLayout(1, 4, UiTokens.SPACE_2, 0));
        phasesGrid.setOpaque(false);
        phasesGrid.setAlignmentX(LEFT_ALIGNMENT);
        phasesGrid.add(labeledCell(fieldLabel("Warm-up"), warmUpField));
        phasesGrid.add(labeledCell(fieldLabel("Baseline"), baselineField));
        phasesGrid.add(labeledCell(fieldLabel("Fault"), faultField));
        phasesGrid.add(labeledCell(fieldLabel("Recovery"), recoveryField));
        body.add(phasesGrid);
        body.add(Box.createVerticalStrut(UiTokens.SPACE_2));

        phasePreviewBar.setAlignmentX(LEFT_ALIGNMENT);
        body.add(phasePreviewBar);
        body.add(Box.createVerticalStrut(UiTokens.SPACE_2));

        JPanel loadRow = new JPanel(new BorderLayout(UiTokens.SPACE_2, 0));
        loadRow.setOpaque(false);
        loadRow.setAlignmentX(LEFT_ALIGNMENT);
        JLabel loadLbl = fieldLabel("Load");
        loadLbl.setLabelFor(loadFrom);
        loadRow.add(loadLbl, BorderLayout.WEST);
        loadRow.add(loadFromField, BorderLayout.CENTER);
        body.add(loadRow);

        card.setBodyLayout(new BorderLayout());
        card.body().add(body, BorderLayout.CENTER);
        return card;
    }

    private void updateBottomPairLayout() {
        int width = getWidth();
        if (width <= 0) {
            return;
        }
        int minWidth = Math.max(SIDE_BY_SIDE_MIN_WIDTH,
                slaCard.getPreferredSize().width + scheduleCard.getPreferredSize().width + UiTokens.SPACE_3);
        layoutBottomPair(width < minWidth);
    }

    private void layoutBottomPair(boolean stack) {
        if (bottomPair.getComponentCount() > 0 && bottomStacked == stack) {
            return;
        }
        bottomStacked = stack;
        bottomPair.removeAll();
        GridBagConstraints left = new GridBagConstraints();
        left.gridx = 0;
        left.gridy = 0;
        left.weightx = stack ? 1.0 : 0.48;
        left.fill = GridBagConstraints.BOTH;
        left.insets = stack ? new Insets(0, 0, UiTokens.SPACE_3, 0) : new Insets(0, 0, 0, UiTokens.SPACE_3);
        bottomPair.add(slaCard, left);

        GridBagConstraints right = new GridBagConstraints();
        right.gridx = stack ? 0 : 1;
        right.gridy = stack ? 1 : 0;
        right.weightx = stack ? 1.0 : 0.52;
        right.fill = GridBagConstraints.BOTH;
        bottomPair.add(scheduleCard, right);
        bottomPair.revalidate();
        bottomPair.repaint();
    }

    private void addCardRow(int row, DsCard card) {
        GridBagConstraints constraints = new GridBagConstraints();
        constraints.gridy = row;
        constraints.weightx = 1;
        constraints.fill = GridBagConstraints.HORIZONTAL;
        constraints.insets = new Insets(0, 0, UiTokens.SPACE_3, 0);
        add(card, constraints);
    }

    private static void addWeightedColumn(JPanel panel, int col, double weight, JComponent child, int rightGap) {
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = col;
        c.gridy = 0;
        c.weightx = weight;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.anchor = GridBagConstraints.NORTHWEST;
        c.insets = new Insets(0, 0, 0, rightGap);
        panel.add(child, c);
    }

    private JComponent labeledCell(JLabel label, DsField field) {
        label.setLabelFor(field.control());
        JPanel cell = new JPanel(new BorderLayout(0, UiTokens.SPACE_1));
        cell.setOpaque(false);
        cell.add(label, BorderLayout.NORTH);
        cell.add(field, BorderLayout.CENTER);
        return cell;
    }

    private JLabel fieldLabel(String text) {
        JLabel label = LabelUtils.plain(text);
        fieldLabels.add(label);
        return label;
    }

    private static JLabel suffixLabel(String text) {
        JLabel label = LabelUtils.plain(text);
        label.setFont(UiTokens.caption(UIManager.getFont("Label.font")));
        label.setForeground(ThemeColors.secondaryText(ThemeColors.canvas()));
        return label;
    }

    private DsField register(DsField field) {
        allFields.add(field);
        return field;
    }

    private static void configureControl(JComponent control, String name, String description, String tooltip) {
        control.getAccessibleContext().setAccessibleName(name);
        control.getAccessibleContext().setAccessibleDescription(description);
        control.setToolTipText(tooltip);
    }

    private void onInputEdited(JTextField text) {
        for (DsField field : allFields) {
            if (field.control() == text && field.isInvalid()) {
                field.setInvalid(false);
            }
        }
        updatePreviews();
    }

    void clearValidation() {
        for (DsField field : allFields) {
            field.setInvalid(false);
        }
    }

    private JTextField number(String value) {
        return input(value, NumericDocumentFilter.Mode.WHOLE);
    }

    private JTextField decimal(String value) {
        return input(value, NumericDocumentFilter.Mode.DECIMAL);
    }

    private static JTextField input(String value, NumericDocumentFilter.Mode mode) {
        JTextField field = new JTextField(value);
        NumericDocumentFilter.install(field, mode);
        field.setFont(UiTokens.mono(UIManager.getFont("Label.font"), 0f));
        return field;
    }

    private static String shortScopeLabel(ChaosSla.Scope scope) {
        return scope == ChaosSla.Scope.REQUESTS ? "Requests" : "Transactions";
    }

    private static String placeName(List<String> servers) {
        return servers.isEmpty() ? "This machine"
                : (servers.size() == 1 ? "JMeter server: " : servers.size() + " JMeter servers: ")
                        + String.join(", ", servers);
    }

    /** @return the JMeter servers to run the load on, or empty for this machine */
    List<String> servers() {
        return loadFrom.getSelectedItem() instanceof List<?> servers
                ? servers.stream().map(String.class::cast).toList() : List.of();
    }

    String faultName() {
        return preset.getSelectedItem().toString();
    }

    String namespace() {
        return (String) namespace.getSelectedItem();
    }

    /** Replaces the allowed namespaces, keeping the current choice only while it is still allowed. */
    void setNamespaces(List<String> names) {
        String before = namespace();
        namespaceEventsMuted = true;
        try {
            namespace.setModel(new DefaultComboBoxModel<>(names.toArray(String[]::new)));
            if (before != null && names.contains(before)) {
                namespace.setSelectedItem(before);
            } else if (!names.isEmpty()) {
                namespace.setSelectedIndex(0);
            }
        } finally {
            namespaceEventsMuted = false;
        }
        String after = namespace();
        if (!Objects.equals(before, after)) {
            onNamespace.accept(after);
        }
    }

    /** Removes apps loaded from a cluster whose connection is no longer current. */
    void clearApps() {
        app.removeAllItems();
        showContainers();
    }

    void showApps(List<ChaosApp> apps) {
        ChaosApp before = (ChaosApp) app.getSelectedItem();
        String wanted = !wantedApp.isEmpty() || before == null ? wantedApp : before.value();
        app.removeAllItems();
        apps.forEach(app::addItem);
        apps.stream().filter(item -> item.value().equalsIgnoreCase(wanted)).findFirst().ifPresent(app::setSelectedItem);
        showContainers();
    }

    /** @return the app asked for that is not running in the namespace, or empty */
    String missingApp() {
        ChaosApp selected = (ChaosApp) app.getSelectedItem();
        return wantedApp.isEmpty() || (selected != null && selected.value().equalsIgnoreCase(wantedApp)) ? ""
                : wantedApp;
    }

    private void showContainers() {
        container.removeAllItems();
        container.addItem(ALL_CONTAINERS);
        if (app.getSelectedItem() instanceof ChaosApp selected) {
            selected.containers().forEach(container::addItem);
            podsTotalSuffix.setText("of " + selected.pods());
            podsTotalSuffix.setToolTipText(selected.pods() + " running " + (selected.pods() == 1 ? "pod" : "pods")
                    + " match " + selected.value());
        } else {
            podsTotalSuffix.setText("");
            podsTotalSuffix.setToolTipText(null);
        }
    }

    private void showPreset(boolean resetAmount) {
        ChaosPreset selected = (ChaosPreset) preset.getSelectedItem();
        boolean file = selected == ChaosPreset.YAML;
        boolean hasAmount = selected.hasAmount();

        presetTiles.forEach((p, tile) -> tile.setSelectedValue(p == selected));
        goalControl.setVisible(hasAmount);

        paramsHost.removeAll();
        singleParamsRow.removeAll();
        searchParamsRow.removeAll();

        if (hasAmount) {
            String name = selected == ChaosPreset.DELAY ? "Delay"
                    : selected == ChaosPreset.LOSS ? "Packets lost" : "Load on 1 core";
            amountLabel.setText(searching() ? "First level" : name);
            amount.getAccessibleContext().setAccessibleName(searching() ? name + ", first level" : name);
            List.of(amountUnit, stepUnit, highestUnit).forEach(unit -> unit.setText(selected.unit()));
            if (resetAmount) {
                resetAmounts(selected);
            }
            if (searching()) {
                searchParamsRow.add(amountCell);
                searchParamsRow.add(stepCell);
                searchParamsRow.add(highestCell);
                paramsHost.add(searchParamsRow);
                paramsHost.add(Box.createVerticalStrut(UiTokens.SPACE_2));
                paramsHost.add(levelsPreviewRow);
            } else {
                singleParamsRow.add(amountCell);
                singleParamsRow.add(selected == ChaosPreset.CPU ? containerCell : new JLabel());
                paramsHost.add(singleParamsRow);
            }
        }
        if (selected == ChaosPreset.CPU && searching()) {
            containerRow.add(containerCell, BorderLayout.CENTER);
            paramsHost.add(Box.createVerticalStrut(UiTokens.SPACE_2));
            paramsHost.add(containerRow);
        }
        if (selected == ChaosPreset.POD_KILL) {
            paramsHost.add(podKillNotice);
        }
        if (file) {
            paramsHost.add(fileRow);
        }

        namespaceField.setEnabled(!file);
        appField.setEnabled(!file);
        podsField.setEnabled(!file);
        String fileTip = "Taken from the experiment YAML file";
        namespace.setToolTipText(file ? fileTip : "Allowed namespaces configured in Settings \u2192 Chaos Test");
        app.setToolTipText(file ? fileTip : "Running pods grouped by Kubernetes app label in this namespace");
        pods.setToolTipText(file ? fileTip : "Number of matching pods to inject the fault into simultaneously");

        updatePreviews();
        revalidate();
        repaint();
    }

    private boolean searching() {
        return goal.getSelectedItem() == Goal.BREAKING_POINT
                && ((ChaosPreset) preset.getSelectedItem()).hasAmount();
    }

    private void showGoal() {
        boolean search = goal.getSelectedItem() == Goal.BREAKING_POINT;
        // A search repeats these per level, so its usual lengths are shorter. Lengths the user typed are kept.
        swap(fault, search ? FAULT_SECONDS : LEVEL_FAULT_SECONDS, search ? LEVEL_FAULT_SECONDS : FAULT_SECONDS);
        swap(recovery, search ? FAULT_SECONDS : LEVEL_RECOVERY_SECONDS,
                search ? LEVEL_RECOVERY_SECONDS : FAULT_SECONDS);
        showPreset(true);
    }

    private static void swap(JTextField field, String usual, String next) {
        if (field.getText().equals(usual)) {
            field.setText(next);
        }
    }

    private void resetAmounts(ChaosPreset selected) {
        if (searching()) {
            showRange(selected.searchRange());
        } else {
            amount.setText(Integer.toString(selected.defaultAmount()));
        }
    }

    private void showRange(ChaosLevels.Range range) {
        amount.setText(Integer.toString(range.from()));
        step.setText(Integer.toString(range.step()));
        highest.setText(Integer.toString(range.to()));
    }

    private void updatePreviews() {
        ChaosPreset selected = (ChaosPreset) preset.getSelectedItem();
        int levelCount = 1;
        levelsPreviewRow.removeAll();
        if (searching()) {
            JLabel prefix = LabelUtils.plain("Planned sweep:");
            prefix.setFont(UiTokens.caption(UIManager.getFont("Label.font")));
            prefix.setForeground(ThemeColors.secondaryText(ThemeColors.surface()));
            levelsPreviewRow.add(prefix);
            try {
                int max = selected.maxAmount();
                int from = parseBoundedInt(amount, "First level", 1, max);
                int by = parseBoundedInt(step, "Step", 1, max);
                int to = parseBoundedInt(highest, "Up to", 1, max);
                ChaosLevels.Range range = new ChaosLevels.Range(from, by, to);
                List<Integer> values = range.amounts();
                levelCount = values.size();
                String unit = selected.unit();
                for (int i = 0; i < values.size(); i++) {
                    if (i > 0) {
                        JLabel arrow = LabelUtils.plain("\u2192");
                        arrow.setFont(UiTokens.caption(UIManager.getFont("Label.font")));
                        arrow.setForeground(ThemeColors.secondaryText(ThemeColors.surface()));
                        levelsPreviewRow.add(arrow);
                    }
                    String text = values.get(i) + ("ms".equals(unit) ? " ms" : unit);
                    levelsPreviewRow.add(new DsPill(text, DsPill.Tone.NEUTRAL).monoFont());
                }
                JLabel count = LabelUtils.plain("(" + levelCount + " levels)");
                count.setFont(UiTokens.caption(UIManager.getFont("Label.font")));
                count.setForeground(ThemeColors.secondaryText(ThemeColors.surface()));
                levelsPreviewRow.add(count);
            } catch (IllegalArgumentException e) {
                JLabel hint = LabelUtils.plain(e.getMessage());
                hint.setFont(UiTokens.caption(UIManager.getFont("Label.font")));
                hint.setForeground(ThemeColors.error());
                levelsPreviewRow.add(hint);
            }
            levelsPreviewRow.revalidate();
            levelsPreviewRow.repaint();
        }

        long warmSec = Math.max(0, parseLong(warmUp, 0));
        long baseSec = Math.max(0, parseLong(baseline, 0));
        long faultSec = Math.max(0, parseLong(fault, 0));
        long recSec = Math.max(0, parseLong(recovery, 0));
        long totalSec = warmSec + baseSec + (faultSec + recSec) * levelCount;
        long neededSec = totalSec + 10L * levelCount;
        totalDurationPill.setText((searching() ? "Up to " : "Total ") + ChaosReview.clock(totalSec));
        totalDurationPill.setToolTipText("Estimated run time: " + ChaosReview.clock(totalSec)
                + " (JMeter plan needs at least " + ChaosReview.clock(neededSec) + " including cluster wait)");
        phasePreviewBar.setDurations(warmSec, baseSec, faultSec * levelCount, recSec * levelCount);
        updateBottomPairLayout();
    }

    private static int parseBoundedInt(JTextField field, String name, int min, int max) {
        String text = field.getText().trim();
        long parsed;
        try {
            parsed = Long.parseLong(text);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(name + " needs a whole number", e);
        }
        if (parsed < min || parsed > max) {
            throw new IllegalArgumentException(name + " must be from " + min + " to " + max);
        }
        return (int) parsed;
    }

    private static long parseLong(JTextField field, long fallback) {
        try {
            return Long.parseLong(field.getText().trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private void chooseFile() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Chaos Mesh experiment");
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            load(chooser.getSelectedFile().toPath());
        }
    }

    void load(Path path) {
        yaml = null;
        String result;
        try {
            if (Files.size(path) > MAX_YAML_BYTES) {
                throw new IllegalArgumentException("The file is too large for one experiment");
            }
            yaml = ChaosYaml.parse(Files.readString(path));
            result = path.getFileName().toString();
        } catch (IOException e) {
            result = "Could not read the file: " + e.getMessage();
        } catch (IllegalArgumentException e) {
            result = e.getMessage();
        }
        fileLoadFailed = yaml == null;
        fileName.setText(result);
        fileName.setToolTipText(result);
        refreshFileNameStyle();
    }

    void usePreset(ChaosPreset fault) {
        preset.setSelectedItem(fault);
    }

    void prefill(ChaosRequest request) {
        request.preset().ifPresent(this::usePreset);
        goal.setSelectedItem(request.search().isPresent() ? Goal.BREAKING_POINT : Goal.ONE_LEVEL);
        request.amount().ifPresent(value -> amount.setText(Integer.toString(value)));
        request.search().ifPresent(this::showRange);
        request.fault().ifPresent(time -> fault.setText(Long.toString(time.toSeconds())));
        request.p95Millis().ifPresent(value -> p95.setText(Long.toString(value)));
        request.maxErrorPercent().ifPresent(value -> errors.setText(
                NumericDocumentFilter.format(value, NumericDocumentFilter.Mode.DECIMAL)));
        wantedApp = request.app().orElse("");
        updatePreviews();
    }

    /** @throws IllegalArgumentException with a message for the user when a setting is missing or out of range */
    ChaosLevels levels(String context) {
        clearValidation();
        ChaosPlan first = plan(context);
        if (!searching()) {
            return new ChaosLevels(List.of(first));
        }
        ChaosPreset selected = (ChaosPreset) preset.getSelectedItem();
        int from = (int) value(amountField, amount, amountLabel.getText(), 1, selected.maxAmount());
        int by = (int) value(stepField, step, "The step", 1, selected.maxAmount());
        int to = (int) value(highestField, highest, "The highest level", 1, selected.maxAmount());
        try {
            return ChaosLevels.search(first, selected, containers(), new ChaosLevels.Range(from, by, to));
        } catch (IllegalArgumentException e) {
            highestField.setInvalid(true);
            throw new InvalidFieldException(e.getMessage(), highestField, e);
        }
    }

    private List<String> containers() {
        Object only = container.getSelectedItem();
        return ALL_CONTAINERS.equals(only) ? ((ChaosApp) app.getSelectedItem()).containers()
                : List.of(String.valueOf(only));
    }

    /** The settings with the first level's fault. */
    ChaosPlan plan(String context) {
        ChaosPreset selected = (ChaosPreset) preset.getSelectedItem();
        ChaosTarget target;
        ChaosFault kind;
        if (selected == ChaosPreset.YAML) {
            if (yaml == null) {
                throw new IllegalArgumentException("Choose a Chaos Mesh experiment file first");
            }
            target = yaml.target();
            kind = yaml.fault();
        } else {
            if (!(app.getSelectedItem() instanceof ChaosApp chosen)) {
                appField.setInvalid(true);
                throw new InvalidFieldException("Choose the app to break", appField);
            }
            target = new ChaosTarget(namespace(), chosen.labels(),
                    (int) value(podsField, pods, "Pods to hit", 1, 1000));
            kind = selected.fault(selected.hasAmount()
                            ? (int) value(amountField, amount, amountLabel.getText(), 1, selected.maxAmount()) : 0,
                    containers());
        }
        ChaosSla sla;
        try {
            sla = new ChaosSla(
                    (long) value(p95Field, p95, "The p95 limit", 1, 600_000),
                    value(errorsField, errors, "The error limit", 0, 99.9),
                    (ChaosSla.Scope) scope.getSelectedItem());
        } catch (IllegalArgumentException e) {
            if (e instanceof InvalidFieldException) {
                throw e;
            }
            errorsField.setInvalid(true);
            throw new InvalidFieldException(e.getMessage(), errorsField, e);
        }
        Duration warm = seconds(warmUpField, warmUp, "Warm-up");
        Duration base = seconds(baselineField, baseline, "Baseline");
        Duration flt = seconds(faultField, fault, "Fault");
        Duration rec = seconds(recoveryField, recovery, "Recovery");
        double autoStop = value(stopErrorsField, stopErrors, "The auto-stop limit", 0.1, 100);
        try {
            return new ChaosPlan(context, target, kind, sla, warm, base, flt, rec, autoStop);
        } catch (IllegalArgumentException e) {
            DsField bad = e.getMessage() != null && e.getMessage().contains("Warm-up") ? warmUpField
                    : e.getMessage() != null && e.getMessage().contains("Baseline") ? baselineField
                    : e.getMessage() != null && e.getMessage().contains("Fault") ? faultField
                    : e.getMessage() != null && e.getMessage().contains("Recovery") ? recoveryField
                    : stopErrorsField;
            bad.setInvalid(true);
            throw new InvalidFieldException(e.getMessage(), bad, e);
        }
    }

    private static Duration seconds(DsField shell, JTextField field, String name) {
        return Duration.ofSeconds((long) value(shell, field, name, 0, ChaosPlan.maxWindowSeconds()));
    }

    private static double value(DsField shell, JTextField field, String name, double min, double max) {
        String text = field.getText().trim();
        double value;
        try {
            value = Double.parseDouble(text);
        } catch (NumberFormatException e) {
            shell.setInvalid(true);
            throw new InvalidFieldException(name + " needs a number", shell, e);
        }
        if (value < min || value > max) {
            shell.setInvalid(true);
            throw new InvalidFieldException(name + " must be from "
                    + NumericDocumentFilter.format(min, NumericDocumentFilter.Mode.DECIMAL) + " to "
                    + NumericDocumentFilter.format(max, NumericDocumentFilter.Mode.DECIMAL), shell);
        }
        return value;
    }

    void refreshTheme() {
        Font base = UIManager.getFont("Label.font");
        Font caption = UiTokens.caption(base);
        Font mono = UiTokens.mono(base, 0f);
        Color labelColor = ThemeColors.secondaryText(ThemeColors.surface());
        for (JLabel label : fieldLabels) {
            label.setFont(caption);
            label.setForeground(labelColor);
        }
        for (JLabel suffix : List.of(podsTotalSuffix, amountUnit, stepUnit, highestUnit)) {
            suffix.setFont(caption);
            suffix.setForeground(ThemeColors.secondaryText(ThemeColors.canvas()));
        }
        for (JTextField input : List.of(pods, amount, step, highest, p95, errors, stopErrors,
                warmUp, baseline, fault, recovery)) {
            input.setFont(mono);
        }
        for (DsField field : allFields) {
            field.refreshTheme();
        }
        for (DsCard card : List.of(targetCard, faultCard, slaCard, scheduleCard, podKillNotice)) {
            card.refreshTheme();
        }
        goalControl.refreshTheme();
        scopeControl.refreshTheme();
        presetTiles.values().forEach(PresetTile::refreshTheme);
        refreshFileNameStyle();
        updatePreviews();
        updateBottomPairLayout();
        repaint();
    }

    private void refreshFileNameStyle() {
        fileName.setFont(UiTokens.caption(UIManager.getFont("Label.font")));
        fileName.setForeground(fileLoadFailed ? ThemeColors.error() : ThemeColors.secondaryText(ThemeColors.surface()));
    }

    String durationPillText() {
        return totalDurationPill.getText();
    }

    /** Interactive H3 preset tile with radio-button accessibility and arrow-key navigation. */
    private final class PresetTile extends JButton {
        private final ChaosPreset item;
        private final int index;
        private boolean selectedValue;
        private boolean keyboardFocus;

        private final JLabel titleLabel;
        private final JLabel tagLabel;
        private final JLabel descLabel;

        PresetTile(ChaosPreset item, int index) {
            this.item = item;
            this.index = index;
            setLayout(new BorderLayout(0, 2));
            setOpaque(false);
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setRolloverEnabled(true);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setBorder(BorderFactory.createEmptyBorder(UiTokens.SPACE_2, UiTokens.SPACE_2 + 2,
                    UiTokens.SPACE_2, UiTokens.SPACE_2 + 2));

            titleLabel = LabelUtils.plain(presetTitle(item));
            tagLabel = LabelUtils.plain(presetTag(item));
            tagLabel.setHorizontalAlignment(SwingConstants.RIGHT);
            descLabel = LabelUtils.plain(presetDescription(item));

            JPanel top = new JPanel(new BorderLayout(UiTokens.SPACE_1, 0));
            top.setOpaque(false);
            top.add(titleLabel, BorderLayout.WEST);
            top.add(tagLabel, BorderLayout.EAST);

            add(top, BorderLayout.NORTH);
            add(descLabel, BorderLayout.SOUTH);

            setToolTipText(presetTooltip(item));
            getAccessibleContext().setAccessibleName(presetTitle(item));
            getAccessibleContext().setAccessibleDescription(presetTooltip(item));

            addActionListener(e -> {
                preset.setSelectedItem(item);
                requestFocusInWindow();
            });
            addFocusListener(new FocusAdapter() {
                @Override
                public void focusGained(FocusEvent e) {
                    keyboardFocus = e.getCause() == FocusEvent.Cause.TRAVERSAL
                            || e.getCause() == FocusEvent.Cause.TRAVERSAL_FORWARD
                            || e.getCause() == FocusEvent.Cause.TRAVERSAL_BACKWARD;
                    repaint();
                }

                @Override
                public void focusLost(FocusEvent e) {
                    keyboardFocus = false;
                    repaint();
                }
            });
            bindArrow(KeyEvent.VK_RIGHT, 1);
            bindArrow(KeyEvent.VK_LEFT, -1);
            bindArrow(KeyEvent.VK_DOWN, 3);
            bindArrow(KeyEvent.VK_UP, -3);
            refreshTheme();
        }

        private void bindArrow(int key, int delta) {
            String name = "presetMove" + key;
            getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(key, 0), name);
            getActionMap().put(name, new AbstractAction() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    ChaosPreset[] all = ChaosPreset.values();
                    int next = (index + delta + all.length) % all.length;
                    ChaosPreset target = all[next];
                    preset.setSelectedItem(target);
                    PresetTile tile = presetTiles.get(target);
                    if (tile != null) {
                        tile.requestFocusInWindow();
                    }
                }
            });
        }

        void setSelectedValue(boolean selected) {
            if (selectedValue != selected) {
                selectedValue = selected;
                setSelected(selected);
                repaint();
            }
        }

        void refreshTheme() {
            Font base = UIManager.getFont("Label.font");
            titleLabel.setFont(UiTokens.label(base));
            titleLabel.setForeground(ThemeColors.foreground());
            tagLabel.setFont(item == ChaosPreset.POD_KILL
                    ? UiTokens.caption(base).deriveFont(Font.BOLD)
                    : UiTokens.mono(base, -2f));
            tagLabel.setForeground(item == ChaosPreset.POD_KILL
                    ? ThemeColors.error()
                    : ThemeColors.secondaryText(ThemeColors.canvas()));
            descLabel.setFont(UiTokens.caption(base));
            descLabel.setForeground(ThemeColors.secondaryText(ThemeColors.canvas()));
            repaint();
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
                float w = Math.max(0f, getWidth() - 1f);
                float h = Math.max(0f, getHeight() - 1f);
                float arc = UiTokens.RADIUS_SMALL + 2;
                Color fill = selectedValue ? ThemeColors.selectedBackground()
                        : getModel().isRollover() ? ThemeColors.hoverBackground() : ThemeColors.canvas();
                g.setColor(fill);
                g.fill(new RoundRectangle2D.Float(0.5f, 0.5f, w, h, arc, arc));

                Color border = selectedValue ? ThemeColors.accent()
                        : getModel().isRollover() ? ThemeColors.border() : ThemeColors.separator();
                g.setColor(border);
                g.setStroke(new BasicStroke(selectedValue ? 1.4f : 1f));
                g.draw(new RoundRectangle2D.Float(0.5f, 0.5f, w, h, arc, arc));

                if (isFocusOwner() && keyboardFocus && w > 2f && h > 2f) {
                    g.setColor(ThemeColors.focusRing());
                    g.setStroke(new BasicStroke(1.6f));
                    g.draw(new RoundRectangle2D.Float(1.5f, 1.5f, w - 2f, h - 2f, arc, arc));
                }
            } finally {
                g.dispose();
            }
            super.paintComponent(graphics);
        }

        @Override
        public AccessibleContext getAccessibleContext() {
            if (accessibleContext == null) {
                accessibleContext = new AccessiblePresetTile();
            }
            return accessibleContext;
        }

        private final class AccessiblePresetTile extends AccessibleJButton {
            @Override
            public AccessibleRole getAccessibleRole() {
                return AccessibleRole.RADIO_BUTTON;
            }

            @Override
            public AccessibleStateSet getAccessibleStateSet() {
                AccessibleStateSet states = super.getAccessibleStateSet();
                if (selectedValue) {
                    states.add(AccessibleState.CHECKED);
                } else {
                    states.remove(AccessibleState.CHECKED);
                }
                return states;
            }
        }
    }

    private static String presetTitle(ChaosPreset preset) {
        return preset == ChaosPreset.YAML ? "Custom YAML" : preset.toString();
    }

    private static String presetTag(ChaosPreset preset) {
        return switch (preset) {
            case DELAY -> "ms";
            case LOSS, CPU -> "%";
            case POD_FAILURE -> "Timed";
            case POD_KILL -> "One-shot";
            case YAML -> ".yaml";
        };
    }

    private static String presetDescription(ChaosPreset preset) {
        return switch (preset) {
            case DELAY -> "Slow down network traffic";
            case LOSS -> "Drop network packets";
            case CPU -> "Saturate container CPU";
            case POD_FAILURE -> "Make pods unavailable";
            case POD_KILL -> "Terminate pods at once";
            case YAML -> "Import Chaos Mesh spec";
        };
    }

    private static String presetTooltip(ChaosPreset preset) {
        return switch (preset) {
            case DELAY -> "Adds artificial network latency (ms) on selected pods. Reversible.";
            case LOSS -> "Drops a percentage of network packets on selected pods. Reversible.";
            case CPU -> "Stresses 1 CPU core in target containers. Reversible.";
            case POD_FAILURE -> "Makes selected pods unavailable for the fault window. Reversible.";
            case POD_KILL -> "Terminates selected pods immediately. Irreversible \u2014 Kubernetes must recreate them.";
            case YAML -> "Load a custom Chaos Mesh experiment YAML file from disk.";
        };
    }

    /** Proportional 4-segment timeline preview bar for Warm-up, Baseline, Fault, and Recovery. */
    private static final class PhasePreviewBar extends JPanel {
        private long warm;
        private long base;
        private long fault;
        private long recovery;

        PhasePreviewBar() {
            setOpaque(false);
            setPreferredSize(new Dimension(120, 8));
            setMinimumSize(new Dimension(60, 8));
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 8));
            getAccessibleContext().setAccessibleName("Proportional phase schedule preview");
        }

        void setDurations(long warm, long base, long fault, long recovery) {
            this.warm = warm;
            this.base = base;
            this.fault = fault;
            this.recovery = recovery;
            setToolTipText("Warm-up " + warm + "s \u00b7 Baseline " + base + "s \u00b7 Fault " + fault
                    + "s \u00b7 Recovery " + recovery + "s");
            repaint();
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            long total = warm + base + fault + recovery;
            int w = getWidth();
            int h = getHeight();
            if (total <= 0 || w <= 0 || h <= 0) {
                return;
            }
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                long[] segs = {warm, base, fault, recovery};
                Color[] colors = {ThemeColors.border(), ThemeColors.accent(), ThemeColors.error(), ThemeColors.success()};
                double x = 0;
                int gap = 2;
                int nonZero = 0;
                for (long s : segs) {
                    if (s > 0) nonZero++;
                }
                double avail = Math.max(1, w - Math.max(0, nonZero - 1) * gap);
                boolean first = true;
                for (int i = 0; i < segs.length; i++) {
                    if (segs[i] <= 0) continue;
                    if (!first) x += gap;
                    first = false;
                    double segW = Math.max(3, avail * segs[i] / total);
                    g.setColor(colors[i]);
                    g.fill(new RoundRectangle2D.Double(x, 0, Math.min(segW, w - x), h, h, h));
                    x += segW;
                }
            } finally {
                g.dispose();
            }
        }
    }
}
