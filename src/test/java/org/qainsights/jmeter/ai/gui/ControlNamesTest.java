package org.qainsights.jmeter.ai.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.KeyboardFocusManager;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.prefs.Preferences;
import javax.swing.AbstractButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JScrollBar;
import javax.swing.JTable;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;
import org.apache.jmeter.control.LoopController;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.protocol.http.sampler.HTTPSamplerProxy;
import org.apache.jmeter.threads.ThreadGroup;
import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.load.LoadCommandHandler;

/** A screen reader reads the accessible name, so every control needs one. */
class ControlNamesTest {

    @Test
    void everyWorkloadDesignerControlHasAName() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        Preferences preferences = Preferences.userRoot().node("org/qainsights/jmeter/ai/gui/names-" + UUID.randomUUID());
        try {
            SwingUtilities.invokeAndWait(() -> {
                JMeterTreeModel model = new JMeterTreeModel();
                JMeterTreeNode plan = (JMeterTreeNode) model.getChild(model.getRoot(), 0);
                ThreadGroup threads = new ThreadGroup();
                threads.setName("Checkout");
                threads.setSamplerController(new LoopController());
                JMeterTreeNode group = new JMeterTreeNode(threads, model);
                model.insertNodeInto(group, plan, 0);
                model.insertNodeInto(new JMeterTreeNode(new HTTPSamplerProxy(), model), group, 0);
                var dialog = new WorkloadDesignerDialog(LoadCommandHandler.prepare("@load", group, model),
                        ignored -> { }, ignored -> "", preferences);
                try {
                    assertEquals(List.of(), unnamed(dialog.getContentPane()));
                    assertEquals(List.of(), tabTraps(dialog.getContentPane()));
                    List<String> names = names(dialog.getContentPane());
                    assertTrue(names.containsAll(List.of("Thread Group", "Target value", "Ramp-up", "Ramp-up, seconds",
                            "Hold, minutes", "Generator hosts", "Show advanced settings")), names.toString());

                    AbstractButton advanced = named(dialog.getContentPane(), "Show advanced settings");
                    advanced.doClick();
                    assertEquals("Hide advanced settings", advanced.getAccessibleContext().getAccessibleName());

                    JTextComponent target = named(dialog.getContentPane(), "Target value");
                    JComboBox<?> type = named(dialog.getContentPane(), "Target type");
                    for (int i = 0; i < type.getItemCount(); i++) {
                        type.setSelectedIndex(i);
                        assertTrue(shownUnits(dialog.getContentPane()).contains(
                                target.getAccessibleContext().getAccessibleDescription()), "unit follows the type");
                    }
                } finally {
                    dialog.dispose();
                }
            });
        } finally {
            preferences.removeNode();
        }
    }

    @Test
    void headerShortcutsAreOneTabStop() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            HeaderShortcutBar bar = new HeaderShortcutBar(shortcut -> { },
                    HeaderShortcut.parse("", "none"));
            List<Component> shown = shown(bar);
            assertTrue(shown.size() > 2);
            assertEquals(List.of(shown.get(0)), focusable(bar));

            bar.moveFocus(1);
            assertEquals(List.of(shown.get(1)), focusable(bar));
            bar.moveFocus(-1);
            bar.moveFocus(-1);
            assertEquals(List.of(shown.get(0)), focusable(bar), "stays at the end of the row");

            bar.fitToWidth(bar.minimumWidth());
            assertEquals(1, focusable(bar).size(), "More is reachable when it is all that fits");
            assertEquals(shown(bar), focusable(bar));
            assertEquals(List.of(), unnamed(bar));
        });
    }

    private static List<Component> shown(Container bar) {
        return java.util.Arrays.stream(bar.getComponents()).filter(Component::isVisible).toList();
    }

    private static List<Component> focusable(Container bar) {
        return shown(bar).stream().filter(Component::isFocusable).toList();
    }

    @SuppressWarnings("unchecked")
    private static <T extends Component> T named(Container parent, String name) {
        for (Component child : parent.getComponents()) {
            if (!(child instanceof JLabel) && child.isFocusable() && child.getAccessibleContext() != null
                    && name.equals(child.getAccessibleContext().getAccessibleName())) {
                return (T) child;
            }
            T found = child instanceof Container container ? named(container, name) : null;
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static List<String> shownUnits(Container parent) {
        List<String> units = new ArrayList<>();
        for (Component child : parent.getComponents()) {
            if (child instanceof JLabel label && label.isVisible()) {
                units.add(label.getText());
            }
            if (child instanceof Container container) {
                units.addAll(shownUnits(container));
            }
        }
        return units;
    }

    private static List<String> names(Container parent) {
        List<String> names = new ArrayList<>();
        for (Component child : parent.getComponents()) {
            if (!(child instanceof JLabel) && child.isFocusable() && child.getAccessibleContext() != null) {
                names.add(String.valueOf(child.getAccessibleContext().getAccessibleName()));
            }
            if (child instanceof Container container) {
                names.addAll(names(container));
            }
        }
        return names;
    }

    /** Text that takes the focus and then keeps Tab, so the keyboard can't leave it. */
    private static List<String> tabTraps(Container parent) {
        List<String> traps = new ArrayList<>();
        for (Component child : parent.getComponents()) {
            if (child instanceof JTextComponent && child.isFocusable() && !child.getFocusTraversalKeys(
                    KeyboardFocusManager.FORWARD_TRAVERSAL_KEYS).contains(KeyStroke.getKeyStroke("pressed TAB"))) {
                traps.add(child.getAccessibleContext().getAccessibleName());
            }
            if (child instanceof Container container) {
                traps.addAll(tabTraps(container));
            }
        }
        return traps;
    }

    private static List<String> unnamed(Container parent) {
        List<String> missing = new ArrayList<>();
        for (Component child : parent.getComponents()) {
            boolean control = child instanceof SegmentedControl && child.isFocusable() || child instanceof AbstractButton || child instanceof JTextComponent && child.isFocusable()
                    || child instanceof JComboBox || child instanceof JTable;
            if (control && !(child.getParent() instanceof JScrollBar) && !(child.getParent() instanceof JComboBox)) {
                String name = child.getAccessibleContext().getAccessibleName();
                if (name == null || name.isBlank()) {
                    missing.add(child.getClass().getSimpleName() + " in " + parent.getClass().getSimpleName()
                            + (child instanceof JTextComponent text ? " " + text.getText() : ""));
                }
            }
            if (child instanceof Container container && !(child instanceof JComboBox) && !(child instanceof JScrollBar)) {
                missing.addAll(unnamed(container));
            }
        }
        return missing;
    }
}
