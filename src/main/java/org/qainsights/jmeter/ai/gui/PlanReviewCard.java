package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JCheckBox;
import javax.swing.Icon;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.Scrollable;
import javax.swing.JTextPane;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.View;

import org.apache.jmeter.gui.GUIFactory;
import org.qainsights.jmeter.ai.agent.jmeter.InteractivePlanReview.Decision;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet;
import org.qainsights.jmeter.ai.agent.jmeter.PlanPreview;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.Group;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.Kind;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.NodeChange;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.NodeId;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.PathEntry;
import org.qainsights.jmeter.ai.gui.ds.DsButton;
import org.qainsights.jmeter.ai.gui.ds.DsCard;
import org.qainsights.jmeter.ai.gui.ds.DsCheckBox;
import org.qainsights.jmeter.ai.gui.ds.DsPill;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.telemetry.Telemetry;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;

final class PlanReviewCard extends DsCard {
    static final String JAVA_REQUEST_PARAMETERS_LABEL = "Java Request parameters";
    static final String JAVA_REQUEST_PARAMETERS_NOTICE =
            "Client defaults loaded on approval. Values for matching parameters are kept; "
                    + "parameters not supported by the selected client are removed.";

    private final PlanChangeSet changes;
    private final Consumer<Decision> decide;
    private final BooleanSupplier undo;
    private final JPanel rows = new DiffRows();
    private final JPanel actions = new JPanel(new WrapLayout(FlowLayout.LEFT, UiTokens.SPACE_1, UiTokens.SPACE_1)) {
        @Override
        public Dimension getPreferredSize() {
            return ((WrapLayout) getLayout()).preferredLayoutSizeForWidth(this, contentWidth());
        }
    };
    private final JLabel notice = plainLabel("The test plan is unchanged until you accept.");
    private final JLabel result = plainLabel("");
    private final JScrollPane scroll = new JScrollPane(rows) {
        @Override
        public Dimension getPreferredSize() {
            return new Dimension(0, Math.min(rows.getPreferredSize().height, 300));
        }
    };
    private final Map<NodeId, JCheckBox> choices = new LinkedHashMap<>();
    private final List<JLabel> labels = new ArrayList<>();
    private Font baseFont;
    private final List<JLabel> changedNames = new ArrayList<>();
    private final List<DiffText> values = new ArrayList<>();
    private final List<Runnable> settledListeners = new ArrayList<>();
    private final DsButton reject = button("Reject", DsButton.Kind.GHOST);
    private final DsButton acceptRun = button("Accept all for the rest of this run", DsButton.Kind.GHOST);
    private final DsButton acceptSelected = button("Accept selected", DsButton.Kind.OUTLINED);
    private final DsButton acceptAll = button("Accept all", DsButton.Kind.PRIMARY);
    private final DsButton undoButton = button("Undo", DsButton.Kind.OUTLINED);
    private boolean pending = true;
    private boolean acceptForRun;
    private PlanPreview preview;

    boolean isPending() {
        return pending;
    }

    void setPreview(PlanPreview preview) {
        this.preview = preview;
    }

    PlanPreview preview() {
        return preview;
    }

    void onSettled(Runnable listener) {
        if (pending) {
            settledListeners.add(listener);
        } else {
            listener.run();
        }
    }

    void markRevised() {
        notice.setText("Updated after your edit. Review it again before accepting.");
    }

    PlanReviewCard(PlanChangeSet changes, Consumer<Decision> decide, BooleanSupplier undo) {
        super(Variant.SUBTLE, "Plan review", null);
        this.changes = changes;
        this.decide = decide;
        this.undo = undo;
        setHeaderTrailing(new DsPill(count(changes.groups().size()), DsPill.Tone.ACCENT));
        result.setVisible(false);
        body().add(notice, BorderLayout.NORTH);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        org.qainsights.jmeter.ai.gui.ds.DsScrollPane.thinBar(scroll.getVerticalScrollBar());
        scroll.getVerticalScrollBar().setUnitIncrement(UiTokens.CONTROL_HEIGHT);
        body().add(scroll, BorderLayout.CENTER);
        body().add(result, BorderLayout.SOUTH);
        actions.setOpaque(false);
        footer().add(actions, BorderLayout.CENTER);
        for (Group group : changes.groups()) {
            JCheckBox check = new DsCheckBox();
            check.setSelected(true);
            check.getAccessibleContext().setAccessibleName("Select " + group.nodes().get(0).name());
            check.addActionListener(event -> updateChoices());
            choices.put(group.id(), check);
        }
        renderTree(changes.groups(), changes.groups().size() > 1);
        reject.addActionListener(event -> {
            stopWaiting();
            rejected();
            Telemetry.record(TelemetryFeature.REVIEW_REJECT);
            decide.accept(null);
        });
        acceptRun.addActionListener(event -> accept(choices.keySet(), true));
        acceptAll.addActionListener(event -> accept(choices.keySet(), false));
        acceptSelected.addActionListener(event -> accept(selected(), false));
        actions.add(reject);
        actions.add(acceptRun);
        if (changes.groups().size() > 1) {
            actions.add(acceptSelected);
        } else {
            acceptAll.setText("Accept");
        }
        actions.add(acceptAll);
        updateChoices();
        applyTheme();
    }

    private void renderTree(List<Group> groups, boolean selectable) {
        rows.removeAll();
        changedNames.clear();
        labels.clear();
        values.clear();
        Map<NodeId, DiffBranch> branches = new LinkedHashMap<>();
        groups.stream().flatMap(group -> group.nodes().stream()).filter(node -> node.afterPath().isEmpty())
                .forEach(node -> addPath(branches, node.beforePath()));
        groups.stream().flatMap(group -> group.nodes().stream())
                .forEach(node -> addPath(branches, node.afterPath()));
        for (Group group : groups) {
            boolean first = true;
            for (NodeChange node : group.nodes()) {
                DiffBranch branch = branches.computeIfAbsent(node.id(),
                        id -> new DiffBranch(new PathEntry(id, node.name(), "")));
                branch.change = node;
                branch.check = selectable && first ? choices.get(group.id()) : null;
                first = false;
            }
        }
        Map<NodeId, DiffBranch> roots = new LinkedHashMap<>();
        branches.forEach((id, branch) -> {
            Map<NodeId, DiffBranch> siblings = branch.parent == null
                    ? roots : branches.get(branch.parent).children;
            siblings.put(id, branch);
        });
        renderBranches(roots, List.of());
    }

    private static void addPath(Map<NodeId, DiffBranch> branches, List<PathEntry> path) {
        NodeId parent = null;
        for (PathEntry part : path) {
            DiffBranch branch = branches.computeIfAbsent(part.id(), ignored -> new DiffBranch(part));
            branch.path = part;
            branch.parent = parent;
            parent = part.id();
        }
    }

    private void renderBranches(Map<NodeId, DiffBranch> branches, List<Boolean> ancestors) {
        int remaining = branches.size();
        for (DiffBranch branch : branches.values()) {
            List<Boolean> guides = new ArrayList<>(ancestors);
            guides.add(--remaining > 0);
            renderRow(branch, guides);
            renderBranches(branch.children, guides);
        }
    }

    private void renderRow(DiffBranch branch, List<Boolean> guides) {
        int depth = guides.size() - 1;
        int indentation = indent(depth);
        JPanel heading = new JPanel(new WrapLayout(FlowLayout.LEFT, UiTokens.SPACE_1, UiTokens.SPACE_1));
        heading.setOpaque(false);
        heading.setBorder(BorderFactory.createEmptyBorder(0, indentation, 0, 0));
        heading.setAlignmentX(Component.LEFT_ALIGNMENT);
        JPanel entry = column();
        NodeChange node = branch.change;
        if (branch.check != null) {
            heading.add(branch.check);
        }
        JLabel name = node == null ? text(branch.path.name()) : plainLabel(node.name());
        if (node != null) {
            changedNames.add(name);
        }
        name.setIcon(icon(branch.path));
        heading.add(name);
        if (node != null) {
            for (Kind kind : Kind.values()) {
                if (node.kinds().contains(kind)) {
                    heading.add(pill(kind));
                }
            }
        }
        entry.add(heading);
        if (node != null) {
            if (node.kinds().contains(Kind.MOVED)) {
                JLabel movement = text(position(node.beforePath(), node.before().index()) + " → "
                        + position(node.afterPath(), node.after().index()));
                movement.setBorder(BorderFactory.createEmptyBorder(0, indentation + UiTokens.SPACE_4, 0, 0));
                entry.add(movement);
            }
            node.properties().stream()
                    .filter(property -> !"TestElement.gui_class".equals(property.name())
                            && !"TestElement.test_class".equals(property.name())
                            && (!"TestElement.name".equals(property.name()) || node.kinds().contains(Kind.CHANGED)))
                    .forEach(property -> addValue(entry, indent(depth) + UiTokens.SPACE_4, propertyLabel(property.name()),
                            property.displayBefore(), property.displayAfter()));
            if (!node.deferredJavaClients().isEmpty()) {
                addValue(entry, indent(depth) + UiTokens.SPACE_4,
                        JAVA_REQUEST_PARAMETERS_LABEL, null, JAVA_REQUEST_PARAMETERS_NOTICE);
                if (node.deferredJavaClients().size() > 1) {
                    int last = node.deferredJavaClients().size() - 1;
                    for (int i = 0; i <= last; i++) {
                        addValue(entry, indent(depth) + UiTokens.SPACE_4,
                                i == last ? "Load final defaults" : "Load earlier defaults if available",
                                null, node.deferredJavaClients().get(i));
                    }
                }
            }
        }
        JPanel row = new JPanel(new BorderLayout()) {
            @Override
            protected void paintComponent(Graphics graphics) {
                super.paintComponent(graphics);
                int visibleDepth = Math.min(depth, 4);
                if (visibleDepth == 0) {
                    return;
                }
                graphics.setColor(ThemeColors.border());
                for (int i = 1; i < visibleDepth; i++) {
                    if (guides.get(i)) {
                        int x = indent(i - 1) + UiTokens.SPACE_2;
                        graphics.drawLine(x, 0, x, getHeight() - 1);
                    }
                }
                int x = indent(visibleDepth - 1) + UiTokens.SPACE_2;
                int y = heading.getHeight() / 2;
                graphics.drawLine(x, 0, x, guides.get(depth) ? getHeight() - 1 : y);
                graphics.drawLine(x, y, indentation, y);
            }
        };
        row.setOpaque(false);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.add(entry);
        rows.add(row);
    }

    private static final class DiffBranch {
        private PathEntry path;
        private NodeId parent;
        private final Map<NodeId, DiffBranch> children = new LinkedHashMap<>();
        private NodeChange change;
        private JCheckBox check;

        private DiffBranch(PathEntry path) {
            this.path = path;
        }
    }

    private static int indent(int depth) {
        return Math.min(depth, 4) * UiTokens.SPACE_4;
    }

    static Icon icon(PathEntry item) {
        if (item.guiClass().isEmpty()) {
            return null;
        }
        try {
            return GUIFactory.getIcon(Class.forName(item.guiClass(), false, PlanReviewCard.class.getClassLoader()));
        } catch (ClassNotFoundException | LinkageError unavailable) {
            return null;
        }
    }

    static String position(List<PathEntry> path, int index) {
        String parent = path.size() > 1 ? String.join(" › ", path.subList(0, path.size() - 1).stream()
                .map(PathEntry::name).toList()) : "Test plan";
        return parent + ", position " + (index + 1);
    }

    private void addValue(JPanel entry, int indentation, String property, String before, String after) {
        JPanel row = new JPanel(new BorderLayout(UiTokens.SPACE_2, 0));
        row.setOpaque(false);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.setBorder(BorderFactory.createEmptyBorder(0, indentation, 0, 0));
        DiffText label = new DiffText(indentation, true);
        label.setText(property);
        DiffText value = new DiffText(indentation, false);
        var doc = value.getStyledDocument();
        SimpleAttributeSet struck = new SimpleAttributeSet();
        StyleConstants.setStrikeThrough(struck, true);
        try {
            if (before != null) {
                doc.insertString(doc.getLength(), display(before), struck);
            }
            if (before != null && after != null) {
                doc.insertString(doc.getLength(), " → ", null);
            }
            if (after != null) {
                value.accentStart = doc.getLength();
                doc.insertString(doc.getLength(), display(after), null);
            }
        } catch (javax.swing.text.BadLocationException e) {
            throw new IllegalStateException(e);
        }
        values.add(label);
        values.add(value);
        row.add(label, BorderLayout.WEST);
        row.add(value, BorderLayout.CENTER);
        entry.add(row);
    }

    private static String display(String value) {
        return value.length() > 240 ? value.substring(0, 240) + "…" : value;
    }

    static String propertyLabel(String name) {
        return switch (name) {
            case "TestElement.name" -> "Name";
            case "TestElement.comments" -> "Comments";
            case "TestElement.enabled" -> "Enabled";
            case "ThreadGroup.num_threads" -> "Number of threads";
            case "HTTPSampler.response_timeout" -> "Response timeout";
            case "HTTPSampler.connect_timeout" -> "Connect timeout";
            case "HTTPSampler.path" -> "Path";
            default -> name;
        };
    }

    private static DsPill pill(Kind kind) {
        return switch (kind) {
            case ADDED -> new DsPill("Added", DsPill.Tone.SUCCESS);
            case REMOVED -> new DsPill("Removed", DsPill.Tone.ERROR);
            case CHANGED -> new DsPill("Changed", DsPill.Tone.WARNING);
            case MOVED -> new DsPill("Moved", DsPill.Tone.ACCENT);
        };
    }

    private Set<NodeId> selected() {
        Set<NodeId> requested = new LinkedHashSet<>();
        choices.forEach((id, check) -> {
            if (check.isSelected()) {
                requested.add(id);
            }
        });
        return requested;
    }

    private void updateChoices() {
        List<Group> selected = changes.selected(selected());
        Set<NodeId> effective = new LinkedHashSet<>();
        selected.forEach(group -> effective.add(group.id()));
        for (Group group : changes.groups()) {
            JCheckBox choice = choices.get(group.id());
            boolean available = effective.containsAll(group.requires());
            choice.setEnabled(available);
            if (!available) {
                choice.setSelected(false);
            }
        }
        acceptSelected.setEnabled(!selected.isEmpty());
        acceptSelected.setText("Accept " + selected.size() + " of " + choices.size());
    }

    private void accept(Set<NodeId> selected, boolean forRun) {
        if (pending) {
            acceptForRun = forRun;
            stopWaiting();
            notice.setText("Checking the current test plan…");
            decide.accept(new Decision(selected, forRun));
        }
    }

    private void stopWaiting() {
        if (!pending) {
            return;
        }
        pending = false;
        choices.values().forEach(check -> check.setEnabled(false));
        actions.removeAll();
        revalidate();
        repaint();
        List<Runnable> listeners = List.copyOf(settledListeners);
        settledListeners.clear();
        listeners.forEach(Runnable::run);
    }

    void rejected() {
        collapse("Rejected, no changes made", ThemeColors::secondaryText);
    }

    void rejectUnavailable() {
        reject.doClick(0);
    }

    void stopped() {
        Telemetry.record(TelemetryFeature.REVIEW_STOPPED);
        collapse("Stopped, no changes made", ThemeColors::warning);
    }

    void stale() {
        Telemetry.record(TelemetryFeature.REVIEW_STALE);
        stopWaiting();
        setTitle("Plan changed");
        setHeaderTrailing(null);
        notice.setText("Review again before applying changes.");
        footer().setVisible(false);
        revalidate();
        repaint();
    }

    @Override
    public Dimension getMaximumSize() {
        return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
    }

    private int contentWidth() {
        int width = getWidth();
        if (getParent() != null && getParent().getWidth() > 0) {
            var insets = getParent().getInsets();
            width = getParent().getWidth() - insets.left - insets.right;
        }
        if (width <= 0) {
            width = UiTokens.WELCOME_DEFAULT_WIDTH;
        }
        return Math.max(1, width - getInsets().left - getInsets().right - UiTokens.SPACE_3);
    }

    private final class DiffText extends JTextPane {
        private final int indentation;
        private final boolean label;
        private int accentStart = -1;

        DiffText(int indentation, boolean label) {
            this.indentation = indentation;
            this.label = label;
            setEditable(false);
            setOpaque(false);
            setBorder(BorderFactory.createEmptyBorder());
        }

        @Override
        public Dimension getPreferredSize() {
            var insets = getInsets();
            View view = getUI().getRootView(this);
            int available = Math.max(1, contentWidth() - indentation - UiTokens.SPACE_3);
            int labelWidth = Math.min(180, available * 2 / 5);
            int width = label ? labelWidth : available - labelWidth - UiTokens.SPACE_2;
            view.setSize(Math.max(1, width), Integer.MAX_VALUE);
            return new Dimension(label ? labelWidth : 0, (int) Math.ceil(view.getPreferredSpan(View.Y_AXIS))
                    + insets.top + insets.bottom);
        }

        @Override public Dimension getMinimumSize() { return getPreferredSize(); }

        @Override public Dimension getMaximumSize() {
            return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
        }
    }

    private static final class DiffRows extends JPanel implements Scrollable {
        DiffRows() {
            setOpaque(false);
            setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
        }

        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }

        @Override public int getScrollableUnitIncrement(java.awt.Rectangle r, int orientation, int direction) {
            return UiTokens.CONTROL_HEIGHT;
        }

        @Override public int getScrollableBlockIncrement(java.awt.Rectangle r, int orientation, int direction) {
            return Math.max(1, r.height - UiTokens.CONTROL_HEIGHT);
        }

        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return false; }
    }

    void applied(List<Group> applied) {
        if (applied.isEmpty()) {
            rejected();
            return;
        }
        Telemetry.record(applied.size() != changes.groups().size() ? TelemetryFeature.REVIEW_ACCEPT_PARTIAL
                : acceptForRun ? TelemetryFeature.REVIEW_ACCEPT_REST_OF_RUN : TelemetryFeature.REVIEW_ACCEPT_ALL);
        collapse("Applied " + applied.size() + " of " + changes.groups().size() + " changes", ThemeColors::success);
        renderTree(applied, false);
        applyTheme();
        DsButton view = button("View diff", DsButton.Kind.GHOST);
        view.addActionListener(event -> {
            scroll.setVisible(!scroll.isVisible());
            view.setText(scroll.isVisible() ? "Hide diff" : "View diff");
            revalidate();
            repaint();
        });
        undoButton.addActionListener(event -> {
            if (undo.getAsBoolean()) {
                Telemetry.record(TelemetryFeature.REVIEW_UNDO);
                collapse("Undone", ThemeColors::secondaryText);
            } else {
                result.setText("Undo unavailable while an agent is running or after the plan changes.");
                result.setVisible(true);
            }
        });
        actions.add(view);
        actions.add(undoButton);
        applyTheme();
        footer();
    }

    void useRunUndo() {
        actions.remove(undoButton);
        actions.revalidate();
        actions.repaint();
    }

    boolean hasUndoAvailable() {
        return undoButton.getParent() != null;
    }

    private void collapse(String title, java.util.function.Supplier<java.awt.Color> status) {
        stopWaiting();
        setTitle(title);
        titleLabel().setIcon(ActionIcons.statusDot(UiTokens.SPACE_2, status));
        titleLabel().setIconTextGap(UiTokens.SPACE_2);
        setHeaderTrailing(null);
        notice.setVisible(false);
        scroll.setVisible(false);
        result.setVisible(false);
        footer().setVisible(false);
        revalidate();
        repaint();
    }

    /** Sizes the card from the transcript font so it follows chat zoom. */
    void applyFont(Font font) {
        baseFont = font;
        applyTheme();
        revalidate();
    }

    void applyTheme() {
        refreshTheme();
        Font base = baseFont != null ? baseFont : javax.swing.UIManager.getFont("Label.font");
        Font bodyFont = UiTokens.body(base);
        titleLabel().setFont(UiTokens.button(base));
        for (Component action : actions.getComponents()) {
            action.setFont(UiTokens.body(base));
        }
        for (JLabel label : labels) {
            label.setForeground(ThemeColors.secondaryText());
            label.setFont(bodyFont);
        }
        for (JLabel label : changedNames) {
            label.setForeground(ThemeColors.foreground());
            label.setFont(UiTokens.button(base));
        }
        notice.setFont(bodyFont);
        result.setFont(bodyFont);
        notice.setForeground(ThemeColors.secondaryText());
        result.setForeground(ThemeColors.secondaryText());
        values.forEach(value -> {
            value.setForeground(value.label ? ThemeColors.secondaryText() : ThemeColors.foreground());
            value.setFont(UiTokens.compactButton(base));
            if (value.accentStart >= 0) {
                SimpleAttributeSet accent = new SimpleAttributeSet();
                StyleConstants.setForeground(accent, ThemeColors.accentText());
                var doc = value.getStyledDocument();
                doc.setCharacterAttributes(value.accentStart, doc.getLength() - value.accentStart, accent, false);
            }
        });
    }

    private JLabel text(String value) {
        JLabel label = plainLabel(value);
        labels.add(label);
        return label;
    }

    private static JLabel plainLabel(String value) {
        JLabel label = new JLabel();
        label.putClientProperty("html.disable", Boolean.TRUE);
        label.setText(value);
        return label;
    }

    private static JPanel column() {
        JPanel panel = new JPanel();
        panel.setOpaque(false);
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setAlignmentX(Component.LEFT_ALIGNMENT);
        return panel;
    }

    static String count(int count) {
        return count + (count == 1 ? " change" : " changes");
    }

    private static DsButton button(String label, DsButton.Kind kind) {
        return new DsButton(label, kind).compact();
    }
}
