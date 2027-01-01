package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import org.qainsights.jmeter.ai.chaos.ChaosApp;
import org.qainsights.jmeter.ai.chaos.ChaosFault;
import org.qainsights.jmeter.ai.chaos.ChaosLevels;
import org.qainsights.jmeter.ai.chaos.ChaosPlan;
import org.qainsights.jmeter.ai.chaos.ChaosPreset;
import org.qainsights.jmeter.ai.chaos.ChaosRequest;
import org.qainsights.jmeter.ai.chaos.ChaosSla;
import org.qainsights.jmeter.ai.chaos.ChaosTarget;
import org.qainsights.jmeter.ai.chaos.ChaosYaml;
import org.qainsights.jmeter.ai.chaos.RemoteServers;
import org.qainsights.jmeter.ai.gui.ds.DsButton;
import org.qainsights.jmeter.ai.gui.ds.DsCard;
import org.qainsights.jmeter.ai.gui.ds.DsField;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/** The settings of a chaos test: what to break, how long, and the SLA to hold. */
final class ChaosSetupPanel extends JPanel {

    static final String ALL_CONTAINERS = "All containers";
    private static final long MAX_YAML_BYTES = 256 * 1024;

    private static final String FAULT_SECONDS = "120";
    private static final String LEVEL_FAULT_SECONDS = "60";
    private static final String LEVEL_RECOVERY_SECONDS = "30";

    private enum Goal {
        ONE_LEVEL("Test one level"),
        BREAKING_POINT("Find the breaking point");

        private final String label;

        Goal(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    private final ChaosStyles styles;
    private final FieldComboBox<String> namespace;
    private final Consumer<String> onNamespace;
    private boolean namespaceEventsMuted;
    private final FieldComboBox<ChaosApp> app = new FieldComboBox<>(ChaosApp::toString);
    private final FieldComboBox<ChaosPreset> preset =
            new FieldComboBox<>(ChaosPreset.values(), ChaosPreset::toString);
    private final FieldComboBox<String> container = new FieldComboBox<>(name -> name);
    private final FieldComboBox<ChaosSla.Scope> scope =
            new FieldComboBox<>(ChaosSla.Scope.values(), ChaosSla.Scope::toString);
    private final JTextField amount = number("300");
    private final JTextField step = number("100");
    private final JTextField highest = number("500");
    private final FieldComboBox<Goal> goal = new FieldComboBox<>(Goal.values(), Goal::toString);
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
    private final JLabel amountUnit;
    private final JLabel stepUnit;
    private final JLabel highestUnit;
    private final JLabel amountLabel;
    private final DsButton chooseFile = new DsButton("Choose file...", DsButton.Kind.OUTLINED).compact();
    private final JLabel fileName;
    private final JPanel faultCard;
    private final JComponent goalCell;
    private final JComponent amountCell;
    private final JComponent stepCell;
    private final JComponent highestCell;
    private final JComponent containerCell;
    private final JComponent fileCell;
    private ChaosYaml yaml;
    private String wantedApp = "";

    ChaosSetupPanel(ChaosStyles styles, List<String> namespaces, Consumer<String> onNamespace) {
        super(new GridBagLayout());
        this.styles = styles;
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
        loadFrom.setToolTipText("JMeter servers come from remote_hosts in the JMeter properties");

        amountUnit = styles.caption("ms");
        stepUnit = styles.caption("ms");
        highestUnit = styles.caption("ms");
        amountLabel = styles.caption("Delay");
        fileName = styles.caption("No file chosen");
        amountCell = cell(amountLabel, new DsField(amount, amountUnit));
        goalCell = field("Goal", goal, null);
        stepCell = cell(styles.caption("Raise it by"), new DsField(step, stepUnit));
        step.getAccessibleContext().setAccessibleName("Raise it by");
        highestCell = cell(styles.caption("Up to"), new DsField(highest, highestUnit));
        highest.getAccessibleContext().setAccessibleName("Up to");
        containerCell = cell(styles.caption("Container"), new DsField(container));
        JPanel file = new JPanel(new BorderLayout(UiTokens.SPACE_2, 0));
        file.setOpaque(false);
        file.add(chooseFile, BorderLayout.WEST);
        file.add(fileName, BorderLayout.CENTER);
        fileCell = cell(styles.caption("Experiment file"), file);

        faultCard = addCard(0, "What to break", "One app in one namespace",
                field("Namespace", namespace, null), field("App", app, null),
                field("Pods to hit", pods, null), field("Fault", preset, null), amountCell, containerCell, fileCell);
        addCard(1, "SLA to hold", "Judged in the baseline, during the fault and after it",
                field("p95 response time up to", p95, "ms"), field("Errors up to", errors, "%"),
                field("Applies to", scope, null), field("Remove the fault early above", stopErrors, "% errors"));
        addCard(2, "Load", "The plan open in JMeter", field("Run load from", loadFrom, null));
        addCard(3, "Timeline", "The JMeter test starts and stops with the chaos test",
                field("Warm-up", warmUp, "s"), field("Baseline", baseline, "s"),
                field("Fault", fault, "s"), field("Recovery", recovery, "s"));
        GridBagConstraints filler = new GridBagConstraints();
        filler.gridy = 4;
        filler.weighty = 1;
        add(new JLabel(), filler);
        showPreset(true);
    }

    private JPanel addCard(int row, String title, String caption, JComponent... cells) {
        DsCard card = new DsCard(DsCard.Variant.SUBTLE, title, caption);
        card.setBodyLayout(new GridLayout(0, title.equals("Timeline") ? 4 : 2, UiTokens.SPACE_3, UiTokens.SPACE_2));
        for (JComponent cell : cells) {
            card.body().add(cell);
        }
        GridBagConstraints constraints = new GridBagConstraints();
        constraints.gridy = row;
        constraints.weightx = 1;
        constraints.fill = GridBagConstraints.HORIZONTAL;
        constraints.insets = new Insets(0, 0, UiTokens.SPACE_3, 0);
        add(card, constraints);
        return card.body();
    }

    private JComponent field(String label, JComponent control, String suffix) {
        control.getAccessibleContext().setAccessibleName(label);
        return cell(styles.caption(label), suffix == null ? new DsField(control) : new DsField(control, suffix));
    }

    private static JComponent cell(JLabel label, JComponent field) {
        JPanel cell = new JPanel(new BorderLayout(0, UiTokens.SPACE_1));
        cell.setOpaque(false);
        cell.add(label, BorderLayout.NORTH);
        cell.add(field, BorderLayout.CENTER);
        return cell;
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
        return field;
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
        }
    }

    private void showPreset(boolean resetAmount) {
        ChaosPreset selected = (ChaosPreset) preset.getSelectedItem();
        boolean file = selected == ChaosPreset.YAML;
        // A grid keeps the space of hidden cells, so only the ones this fault needs are added.
        List.of(goalCell, amountCell, stepCell, highestCell, containerCell, fileCell).forEach(faultCard::remove);
        if (selected.hasAmount()) {
            faultCard.add(goalCell);
            faultCard.add(amountCell);
            if (searching()) {
                faultCard.add(stepCell);
                faultCard.add(highestCell);
            }
        }
        if (selected == ChaosPreset.CPU) {
            faultCard.add(containerCell);
        }
        if (file) {
            faultCard.add(fileCell);
        }
        if (selected.hasAmount()) {
            String name = selected == ChaosPreset.DELAY ? "Delay" : selected == ChaosPreset.LOSS
                    ? "Packets lost" : "Load on one core";
            amountLabel.setText(searching() ? name + ", first level" : name);
            amount.getAccessibleContext().setAccessibleName(amountLabel.getText());
            List.of(amountUnit, stepUnit, highestUnit).forEach(unit -> unit.setText(selected.unit()));
            if (resetAmount) {
                resetAmounts(selected);
            }
        }
        for (JComponent control : List.of(namespace, app, pods)) {
            control.setEnabled(!file);
            control.setToolTipText(file ? "Taken from the file" : null);
        }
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
        fileName.setText(result);
        fileName.setToolTipText(result);
        fileName.setForeground(yaml == null ? ThemeColors.error() : ThemeColors.secondaryText(ThemeColors.canvas()));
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
    }

    /** @throws IllegalArgumentException with a message for the user when a setting is missing or out of range */
    ChaosLevels levels(String context) {
        ChaosPlan first = plan(context);
        if (!searching()) {
            return new ChaosLevels(List.of(first));
        }
        ChaosPreset selected = (ChaosPreset) preset.getSelectedItem();
        return ChaosLevels.search(first, selected, containers(), new ChaosLevels.Range(
                (int) value(amount, amountLabel.getText(), 1, selected.maxAmount()),
                (int) value(step, "The step", 1, selected.maxAmount()),
                (int) value(highest, "The highest level", 1, selected.maxAmount())));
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
                throw new IllegalArgumentException("Choose the app to break");
            }
            target = new ChaosTarget(namespace(), chosen.labels(), (int) value(pods, "Pods to hit", 1, 1000));
            kind = selected.fault(selected.hasAmount()
                            ? (int) value(amount, amountLabel.getText(), 1, selected.maxAmount()) : 0,
                    containers());
        }
        ChaosSla sla = new ChaosSla((long) value(p95, "The p95 limit", 1, 600_000),
                value(errors, "The error limit", 0, 99.9), (ChaosSla.Scope) scope.getSelectedItem());
        return new ChaosPlan(context, target, kind, sla, seconds(warmUp, "Warm-up"), seconds(baseline, "Baseline"),
                seconds(fault, "Fault"), seconds(recovery, "Recovery"),
                value(stopErrors, "The auto-stop limit", 0.1, 100));
    }

    private static Duration seconds(JTextField field, String name) {
        return Duration.ofSeconds((long) value(field, name, 0, ChaosPlan.maxWindowSeconds()));
    }

    private static double value(JTextField field, String name, double min, double max) {
        String text = field.getText().trim();
        double value;
        try {
            value = Double.parseDouble(text);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(name + " needs a number", e);
        }
        if (value < min || value > max) {
            throw new IllegalArgumentException(name + " must be from "
                    + NumericDocumentFilter.format(min, NumericDocumentFilter.Mode.DECIMAL) + " to "
                    + NumericDocumentFilter.format(max, NumericDocumentFilter.Mode.DECIMAL));
        }
        return value;
    }
}
