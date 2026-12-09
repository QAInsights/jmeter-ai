package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import javax.swing.BorderFactory;
import javax.swing.Box;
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
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.Group;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.Kind;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.NodeChange;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.NodeId;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.PathEntry;
import org.qainsights.jmeter.ai.gui.ds.DsButton;
import org.qainsights.jmeter.ai.gui.ds.DsCard;
import org.qainsights.jmeter.ai.gui.ds.DsPill;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

final class PlanReviewCard extends DsCard {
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
    private final Map<NodeId, JPanel> groupRows = new LinkedHashMap<>();
    private final List<JLabel> labels = new ArrayList<>();
    private final List<DiffText> values = new ArrayList<>();
    private final DsButton reject = button("Reject", DsButton.Kind.GHOST);
    private final DsButton acceptRun = button("Accept all for the rest of this run", DsButton.Kind.GHOST);
    private final DsButton acceptSelected = button("Accept selected", DsButton.Kind.OUTLINED);
    private final DsButton acceptAll = button("Accept all", DsButton.Kind.PRIMARY);
    private boolean pending = true;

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
        scroll.getVerticalScrollBar().setUnitIncrement(UiTokens.CONTROL_HEIGHT);
        body().add(scroll, BorderLayout.CENTER);
        body().add(result, BorderLayout.SOUTH);
        actions.setOpaque(false);
        footer().add(actions, BorderLayout.CENTER);
        for (Group group : changes.groups()) {
            addGroup(group);
        }
        reject.addActionListener(event -> {
            stopWaiting();
            rejected();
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

    private void addGroup(Group group) {
        JPanel entry = column();
        entry.setBorder(BorderFactory.createEmptyBorder(UiTokens.SPACE_2, 0, UiTokens.SPACE_2, 0));
        groupRows.put(group.id(), entry);
        JCheckBox check = new JCheckBox();
        check.setOpaque(false);
        check.setSelected(true);
        check.getAccessibleContext().setAccessibleName("Select " + group.nodes().get(0).name());
        check.addActionListener(event -> updateChoices());
        choices.put(group.id(), check);
        List<PathEntry> previous = List.of();
        for (int i = 0; i < group.nodes().size(); i++) {
            NodeChange node = group.nodes().get(i);
            List<PathEntry> path = node.afterPath().isEmpty() ? node.beforePath() : node.afterPath();
            int depth = Math.max(0, path.size() - 1);
            boolean shared = true;
            for (int j = 0; j < depth; j++) {
                PathEntry ancestor = path.get(j);
                shared &= j < previous.size() && previous.get(j).equals(ancestor);
                if (!shared) {
                    JLabel context = text(ancestor.name());
                    context.setIcon(icon(ancestor));
                    context.setBorder(BorderFactory.createEmptyBorder(0, indent(j), 0, 0));
                    entry.add(context);
                }
            }
            previous = path;
            JPanel heading = new JPanel(new WrapLayout(FlowLayout.LEFT, UiTokens.SPACE_1, 0));
            heading.setOpaque(false);
            heading.setBorder(BorderFactory.createEmptyBorder(0, indent(depth), 0, 0));
            heading.setAlignmentX(Component.LEFT_ALIGNMENT);
            if (i == 0 && changes.groups().size() > 1) {
                heading.add(check);
            } else if (changes.groups().size() > 1) {
                heading.add(Box.createHorizontalStrut(UiTokens.SPACE_4));
            }
            JLabel name = plainLabel(node.name());
            if (!path.isEmpty()) {
                name.setIcon(icon(path.get(depth)));
            }
            heading.add(name);
            for (Kind kind : Kind.values()) {
                if (node.kinds().contains(kind)) {
                    heading.add(pill(kind));
                }
            }
            entry.add(heading);
            if (node.kinds().contains(Kind.MOVED)) {
                entry.add(text(position(node.beforePath(), node.before().index()) + " → "
                        + position(node.afterPath(), node.after().index())));
            }
            node.properties().stream()
                    .filter(property -> !"TestElement.gui_class".equals(property.name())
                            && !"TestElement.test_class".equals(property.name())
                            && (!"TestElement.name".equals(property.name()) || node.kinds().contains(Kind.CHANGED)))
                    .forEach(property -> addValue(entry, indent(depth) + UiTokens.SPACE_4, propertyLabel(property.name()),
                            property.displayBefore(), property.displayAfter()));
        }
        rows.add(entry);
    }

    private static int indent(int depth) {
        return Math.min(depth, 4) * UiTokens.SPACE_4;
    }

    private static Icon icon(PathEntry item) {
        if (item.guiClass().isEmpty()) {
            return null;
        }
        try {
            return GUIFactory.getIcon(Class.forName(item.guiClass(), false, PlanReviewCard.class.getClassLoader()));
        } catch (ClassNotFoundException | LinkageError unavailable) {
            return null;
        }
    }

    private static String position(List<PathEntry> path, int index) {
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

    private static String propertyLabel(String name) {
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
            stopWaiting();
            notice.setText("Checking the current test plan…");
            decide.accept(new Decision(selected, forRun));
        }
    }

    private void stopWaiting() {
        pending = false;
        choices.values().forEach(check -> check.setEnabled(false));
        actions.removeAll();
        revalidate();
        repaint();
    }

    void rejected() {
        collapse("Rejected, no changes made");
    }

    void rejectUnavailable() {
        reject.doClick(0);
    }

    void stopped() {
        collapse("Stopped, no changes made");
    }

    void stale() {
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
            int labelWidth = Math.min(120, available / 3);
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
        collapse("Applied " + applied.size() + " of " + changes.groups().size() + " changes");
        groupRows.values().forEach(row -> row.setVisible(false));
        applied.forEach(group -> groupRows.get(group.id()).setVisible(true));
        choices.values().forEach(check -> check.setVisible(false));
        DsButton view = button("View diff", DsButton.Kind.GHOST);
        view.addActionListener(event -> {
            scroll.setVisible(!scroll.isVisible());
            view.setText(scroll.isVisible() ? "Hide diff" : "View diff");
            revalidate();
            repaint();
        });
        DsButton undoButton = button("Undo", DsButton.Kind.OUTLINED);
        undoButton.addActionListener(event -> {
            if (undo.getAsBoolean()) {
                collapse("Undone");
            } else {
                result.setText("Undo unavailable while an agent is running or after the plan changes.");
                result.setVisible(true);
            }
        });
        actions.add(view);
        actions.add(undoButton);
        footer();
    }

    private void collapse(String title) {
        stopWaiting();
        setTitle(title);
        setHeaderTrailing(null);
        notice.setVisible(false);
        scroll.setVisible(false);
        result.setVisible(false);
        footer().setVisible(false);
        revalidate();
        repaint();
    }

    void applyTheme() {
        refreshTheme();
        for (JLabel label : labels) {
            label.setForeground(ThemeColors.secondaryText());
            label.setFont(UiTokens.caption(label.getFont()));
        }
        notice.setForeground(ThemeColors.secondaryText());
        result.setForeground(ThemeColors.secondaryText());
        values.forEach(value -> {
            value.setForeground(value.label ? ThemeColors.secondaryText() : ThemeColors.foreground());
            value.setFont(UiTokens.caption(value.getFont()));
            if (value.accentStart >= 0) {
                SimpleAttributeSet accent = new SimpleAttributeSet();
                StyleConstants.setForeground(accent, ThemeColors.accent());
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
        JLabel label = new JLabel(value);
        label.putClientProperty("html.disable", Boolean.TRUE);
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
