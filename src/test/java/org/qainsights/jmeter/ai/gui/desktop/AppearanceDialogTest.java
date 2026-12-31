package org.qainsights.jmeter.ai.gui.desktop;

import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

class AppearanceDialogTest {
    @Test
    void studioThemesReplaceTheAccentAndEachModeKeepsItsChoice() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            var dialog = new AppearanceDialog(null, Appearance.defaults(true), next -> { });
            try {
                JComboBox<?> mode = combo(dialog, "Mode");
                JComboBox<?> theme = combo(dialog, "Theme");
                var accent = (JButton) labelled(dialog, "Accent");
                assertEquals(WorkspaceTheme.choices(true).size(), theme.getItemCount());
                assertTrue(accent.isEnabled());
                String chosen = accent.getText();

                theme.setSelectedItem(WorkspaceTheme.NORD);
                assertFalse(accent.isEnabled());
                assertEquals("Set by theme", accent.getText());

                mode.setSelectedItem("Light");
                assertEquals(WorkspaceTheme.FEATHER_WAND_LIGHT, theme.getSelectedItem());
                assertTrue(accent.isEnabled());
                assertEquals(chosen, accent.getText());

                mode.setSelectedItem("Dark");
                assertEquals(WorkspaceTheme.NORD, theme.getSelectedItem());
            } finally {
                dialog.dispose();
            }
        });
    }

    private static JComboBox<?> combo(Container root, String text) {
        return (JComboBox<?>) labelled(root, text);
    }

    private static Component labelled(Container root, String text) {
        return descendants(root).stream()
                .filter(component -> component instanceof JLabel label && text.equals(label.getText()) && label.getLabelFor() != null)
                .map(component -> ((JLabel) component).getLabelFor()).findFirst().orElseThrow();
    }

    private static List<Component> descendants(Container root) {
        var found = new ArrayList<Component>();
        for (Component child : root.getComponents()) {
            found.add(child);
            if (child instanceof Container nested) found.addAll(descendants(nested));
        }
        return found;
    }
}
