package org.qainsights.jmeter.ai.gui.desktop;

import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Window;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import javax.swing.*;
import net.miginfocom.swing.MigLayout;
import org.qainsights.jmeter.ai.gui.BrandLogo;
import org.qainsights.jmeter.ai.gui.SettingsIcon;
import org.qainsights.jmeter.ai.gui.ZoomIcon;
import org.qainsights.jmeter.ai.gui.ds.*;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;

import static org.qainsights.jmeter.ai.gui.theme.UiTokens.*;

final class AppearanceDialog extends DsDialog {
    private final JComboBox<String> mode = new JComboBox<>(new String[]{"Light", "Dark"});
    private final JComboBox<WorkspaceTheme> theme = new JComboBox<>();
    private final JComboBox<String> density = new JComboBox<>(new String[]{"Compact", "Comfortable"});
    private final JComboBox<String> family = new JComboBox<>(Appearance.INTERFACE_FONTS.toArray(String[]::new));
    private final JComboBox<String> editorFamily = new JComboBox<>(Appearance.EDITOR_FONTS.toArray(String[]::new));
    private final JSpinner size = new JSpinner(new SpinnerNumberModel(14, 12, 18, 1));
    private final JSpinner editorSize = new JSpinner(new SpinnerNumberModel(15, 11, Appearance.MAX_EDITOR_SIZE, 1));
    private final CodeSample sample = new CodeSample();
    private final JSlider zoom = new JSlider(Appearance.MIN_ZOOM, Appearance.MAX_ZOOM);
    private final JCheckBox methods = new DsCheckBox("Show HTTP methods", true);
    private final JCheckBox guides = new DsCheckBox("Show tree guides", true);
    private final JCheckBox results = new DsCheckBox("Show last run", true);
    private final JCheckBox aggregate = new DsCheckBox("Aggregate results across runs", false);
    private final DsButton custom = new DsButton("Custom", DsButton.Kind.OUTLINED);
    private final Map<Color, DsButton> swatches = new LinkedHashMap<>();
    private Color accent;
    private WorkspaceTheme lightTheme;
    private WorkspaceTheme darkTheme;
    private final Timer previewTimer;
    private Appearance accepted;

    AppearanceDialog(Window owner, Appearance current, Consumer<Appearance> preview) {
        super(owner, "Appearance", "Feather Wand · Enhanced UI",
                headerIcon(), true, false);
        // Coalesce spinner clicks and Restore defaults. Refresh after Swing has
        // finished dispatching the event, since the refresh replaces UI delegates.
        previewTimer = new Timer(60, event -> {
            if (!isShowing() || zoom.getValueIsAdjusting()) return;
            // Updating the spinner UI temporarily removes its editor, which
            // otherwise transfers keyboard focus on the first arrow press.
            Component focus = getFocusOwner();
            preview.accept(selection());
            dialogHeader().setIcon(headerIcon());
            refreshSwatches();
            // After the new look and feel, which resets the sample's colors.
            sample.preview(selection());
            fit(usableScreen());
            keepOnScreen();
            if (focus != null && focus.isShowing()) focus.requestFocusInWindow();
        });
        previewTimer.setRepeats(false);

        JPanel body = bodyPanel();
        body.setLayout(new MigLayout("fillx, wrap 3, insets " + SPACE_4 + ", gap " + SPACE_3,
                "[][grow,fill,180:220:][fill]"));
        body.add(label("Mode", mode));
        body.add(mode, "span 2");
        body.add(label("Theme", theme));
        body.add(theme, "span 2");
        body.add(label("Accent", custom));
        body.add(palette(), "span 2");
        body.add(label("Interface font", family));
        body.add(family);
        size.getAccessibleContext().setAccessibleName("Interface font size");
        body.add(size);
        body.add(label("Editor font", editorFamily));
        body.add(editorFamily);
        editorSize.getAccessibleContext().setAccessibleName("Editor font size");
        body.add(editorSize);
        body.add(sample, "span 3, growx, hidemode 3");
        body.add(label("Zoom", zoom));
        zoom.setMajorTickSpacing(Appearance.ZOOM_STEP);
        zoom.setSnapToTicks(true);
        var percent = new DsButton("100%", DsButton.Kind.TONAL);
        percent.setToolTipText("Reset zoom");
        percent.addActionListener(event -> zoom.setValue(100));
        zoom.addChangeListener(event -> {
            percent.setText(zoom.getValue() + "%");
            if (!zoom.getValueIsAdjusting()) schedulePreview();
        });
        body.add(zoom);
        body.add(percent);
        body.add(label("Spacing", density));
        body.add(density, "span 2");
        body.add(methods, "skip, span 2");
        body.add(guides, "skip, span 2");
        body.add(results, "skip, span 2");
        body.add(aggregate, "skip, span 2");
        body.add(new JSeparator(), "span, growx");
        var defaults = new DsButton("Restore defaults", DsButton.Kind.GHOST);
        defaults.addActionListener(event -> load(Appearance.defaults(current.dark())));
        body.add(defaults);
        var cancel = new DsButton("Cancel", DsButton.Kind.OUTLINED);
        cancel.addActionListener(event -> dispose());
        body.add(cancel, "alignx right, growx 0");
        var save = new DsButton("Apply", DsButton.Kind.PRIMARY);
        save.addActionListener(event -> {
            accepted = selection();
            dispose();
        });
        body.add(save);
        getRootPane().setDefaultButton(save);
        load(current);
        refreshSwatches();
        sample.preview(current);
        mode.addActionListener(event -> {
            showThemes();
            schedulePreview();
        });
        theme.addActionListener(event -> {
            if (theme.getSelectedItem() instanceof WorkspaceTheme chosen) {
                if (chosen.dark) darkTheme = chosen;
                else lightTheme = chosen;
                showAccent();
                schedulePreview();
            }
        });
        for (var combo : java.util.List.of(family, editorFamily, density)) {
            combo.addActionListener(event -> schedulePreview());
        }
        for (var check : java.util.List.of(methods, guides, results, aggregate)) {
            check.addItemListener(event -> {
                aggregate.setEnabled(results.isSelected());
                schedulePreview();
            });
        }
        for (var spinner : java.util.List.of(size, editorSize)) {
            var editor = (JSpinner.NumberEditor) spinner.getEditor();
            var formatter = (javax.swing.text.DefaultFormatter) editor.getTextField().getFormatter();
            formatter.setCommitsOnValidEdit(true);
            spinner.addChangeListener(event -> schedulePreview());
        }
        fit(usableScreen());
        centerOnOwnerWhenOpened();
        // Centering ignores the taskbar. This listener runs after the one that centers.
        addWindowListener(new WindowAdapter() {
            @Override public void windowOpened(WindowEvent event) {
                keepOnScreen();
            }
        });
    }

    /** Pack, but no taller than the screen while the sample still has lines to give up. */
    void fit(Rectangle screen) {
        measureAgain();
        int excess = getPreferredSize().height - screen.height;
        if (excess > 0) {
            sample.shorten(excess);
            measureAgain();
        }
        pack();
    }

    /** MigLayout checks for new component sizes once per layout. Setting its constraints makes it check again. */
    private void measureAgain() {
        var form = (MigLayout) bodyPanel().getLayout();
        form.setLayoutConstraints(form.getLayoutConstraints());
    }

    private void keepOnScreen() {
        setLocation(getX(), yOnScreen(getY(), getHeight(), usableScreen()));
    }

    /** Move only as far as needed to show the bottom edge. The top edge wins when both can't fit. */
    static int yOnScreen(int y, int height, Rectangle screen) {
        return Math.max(screen.y, Math.min(y, screen.y + screen.height - height));
    }

    /** The screen without the taskbar or menu bar. */
    private Rectangle usableScreen() {
        Rectangle screen = getGraphicsConfiguration().getBounds();
        Insets insets = getToolkit().getScreenInsets(getGraphicsConfiguration());
        return new Rectangle(screen.x + insets.left, screen.y + insets.top,
                screen.width - insets.left - insets.right, screen.height - insets.top - insets.bottom);
    }

    /** Modal return covers Cancel, Escape and the window close button alike. */
    Appearance showPreview() {
        try {
            setVisible(true);
            return accepted;
        } finally {
            previewTimer.stop();
        }
    }

    private void schedulePreview() {
        if (isShowing()) previewTimer.restart();
    }

    private Appearance selection() {
        return new Appearance(mode.getSelectedIndex() == 1, accent, (String) family.getSelectedItem(),
                (Integer) size.getValue(), (String) editorFamily.getSelectedItem(), (Integer) editorSize.getValue(),
                zoom.getValue(), density.getSelectedIndex() == 0, methods.isSelected(), guides.isSelected(),
                results.isSelected(), aggregate.isSelected(), lightTheme, darkTheme);
    }

    private static Icon headerIcon() {
        return new ZoomIcon(SettingsIcon.APPEARANCE.at(DIALOG_HEADER_ICON_SIZE));
    }

    private static JLabel label(String text, JComponent target) {
        var label = new JLabel(text);
        label.setLabelFor(target);
        return label;
    }

    private JPanel palette() {
        JPanel row = new JPanel(new MigLayout("insets 0, gap " + SPACE_1));
        row.setOpaque(false);
        for (Color color : ThemeColors.ACCENT_PRESETS) {
            var button = new DsButton(new Swatch(color, null), hex(color));
            button.round();
            button.addActionListener(event -> select(color));
            swatches.put(color, button);
            row.add(button);
        }
        custom.addActionListener(event -> {
            Color chosen = JColorChooser.showDialog(this, "Choose accent", accent);
            if (chosen != null) {
                select(chosen);
            }
        });
        row.add(custom, "pushx, growx");
        return row;
    }

    private void refreshSwatches() {
        swatches.forEach((color, button) -> {
            Color fill = ThemeColors.readable(color, ThemeColors.surface());
            var check = BrandLogo.actionIcon("check", SPACE_4, ThemeColors.readable(Color.WHITE, fill));
            button.setIcon(new Swatch(fill, null));
            button.setSelectedIcon(new Swatch(fill, check));
        });
    }

    private record Swatch(Color color, Icon check) implements Icon {
        @Override public int getIconWidth() { return SPACE_5; }
        @Override public int getIconHeight() { return SPACE_5; }

        @Override public void paintIcon(Component component, Graphics graphics, int x, int y) {
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                if (!component.isEnabled()) g.setComposite(AlphaComposite.SrcOver.derive(0.35f));
                g.setColor(color);
                g.fillOval(x, y, getIconWidth(), getIconHeight());
                if (check != null) {
                    check.paintIcon(component, g, x + (getIconWidth() - check.getIconWidth()) / 2,
                            y + (getIconHeight() - check.getIconHeight()) / 2);
                }
            } finally {
                g.dispose();
            }
        }
    }

    private static String hex(Color color) {
        return String.format("#%06X", color.getRGB() & 0xffffff);
    }

    private void select(Color color) {
        accent = color;
        showAccent();
        schedulePreview();
    }

    /** JMeter Studio themes supply their own accent. The saved one returns with the Feather Wand theme. */
    private void showAccent() {
        boolean choose = theme.getSelectedItem() instanceof WorkspaceTheme chosen && chosen.takesAccent();
        String reason = "This theme sets its own accent. Choose the Feather Wand theme to change it.";
        swatches.forEach((preset, button) -> {
            button.setEnabled(choose);
            button.setSelected(choose && preset.equals(accent));
            button.setToolTipText(choose ? hex(preset) : reason);
        });
        custom.setEnabled(choose);
        custom.setIcon(!choose || swatches.containsKey(accent) ? null : new Swatch(accent, null));
        custom.setText(choose ? hex(accent) : "Set by theme");
        custom.setToolTipText(choose ? "Choose custom accent" : reason);
    }

    private void showThemes() {
        boolean dark = mode.getSelectedIndex() == 1;
        WorkspaceTheme current = dark ? darkTheme : lightTheme;
        var choices = new DefaultComboBoxModel<>(WorkspaceTheme.choices(dark).toArray(WorkspaceTheme[]::new));
        choices.setSelectedItem(current);
        theme.setModel(choices);
        showAccent();
    }

    private void load(Appearance value) {
        accent = value.accent();
        lightTheme = value.lightTheme();
        darkTheme = value.darkTheme();
        mode.setSelectedIndex(value.dark() ? 1 : 0);
        showThemes();
        density.setSelectedIndex(value.compact() ? 0 : 1);
        family.setSelectedItem(value.family());
        editorFamily.setSelectedItem(value.editorFamily());
        size.setValue(value.size());
        editorSize.setValue(value.editorSize());
        zoom.setValue(value.zoom());
        methods.setSelected(value.methods());
        guides.setSelected(value.guides());
        results.setSelected(value.lastRun());
        aggregate.setSelected(value.lastRunAggregate());
        aggregate.setEnabled(value.lastRun());
        schedulePreview();
    }
}
