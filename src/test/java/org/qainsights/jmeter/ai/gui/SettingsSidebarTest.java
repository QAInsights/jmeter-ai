package org.qainsights.jmeter.ai.gui;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import javax.swing.JCheckBoxMenuItem;
import javax.swing.JLabel;
import javax.swing.JList;

import org.apache.jmeter.util.JMeterUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.qainsights.jmeter.ai.gui.theme.MotionTokens;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Settings sidebar: width clamping, collapse to an icon rail, and persistence. */
class SettingsSidebarTest {

    @TempDir
    Path tempDir;

    @Test
    void should_clampSidebarWidth_withinBounds() {
        assertEquals(SettingsDialog.SIDEBAR_MIN_WIDTH, SettingsDialog.clampedWidth(40));
        assertEquals(SettingsDialog.SIDEBAR_MAX_WIDTH, SettingsDialog.clampedWidth(900));
        assertEquals(220, SettingsDialog.clampedWidth(220));
    }

    @Test
    void should_collapseToIconRailAndExpandBack_when_toggled() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        Path props = tempDir.resolve("user.properties");
        Files.writeString(props, "");
        if (JMeterUtils.getJMeterProperties() == null) {
            JMeterUtils.loadJMeterProperties(props.toString());
        }
        // Writes land in the temp file, and Reduce Motion makes the width transition synchronous.
        JMeterUtils.getJMeterProperties().put("user.properties", props.toString());
        JMeterUtils.getJMeterProperties().put(MotionTokens.REDUCE_MOTION_KEY, "true");
        JMeterUtils.getJMeterProperties().remove(SettingsDialog.SIDEBAR_WIDTH_KEY);
        JMeterUtils.getJMeterProperties().remove(SettingsDialog.SIDEBAR_COLLAPSED_KEY);
        try {
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                JCheckBoxMenuItem telemetry = new JCheckBoxMenuItem("Send anonymous usage telemetry", true);
                List<SettingsDialog.Setting> settings = new java.util.ArrayList<>(
                        SettingsDialog.fromMenu(PreferencesMenuBuilder.build(null, props), telemetry));
                SettingsDialog dialog = new SettingsDialog(null, settings);
                try {
                    JList<SettingsDialog.Section> sections = dialog.sectionList();
                    int expanded = sections.getPreferredSize().width;
                    assertEquals(Math.round(200 * UiTokens.zoom()), expanded);
                    assertFalse(dialog.sidebarCollapsed());

                    dialog.setSidebarCollapsed(true);

                    assertTrue(dialog.sidebarCollapsed());
                    int rail = sections.getPreferredSize().width;
                    assertEquals(Math.round(SettingsDialog.SIDEBAR_COLLAPSED_WIDTH * UiTokens.zoom()), rail);
                    assertTrue(rail < expanded, "the rail is narrower than the expanded sidebar");
                    JLabel cell = (JLabel) sections.getCellRenderer().getListCellRendererComponent(
                            sections, SettingsDialog.Section.INTERFACE, 0, false, false);
                    assertNull(cell.getText(), "collapsed cells show no label");
                    assertEquals(SettingsDialog.Section.INTERFACE.title, cell.getToolTipText(),
                            "the label moves to the tooltip");

                    dialog.setSidebarCollapsed(false);

                    assertFalse(dialog.sidebarCollapsed());
                    assertEquals(expanded, sections.getPreferredSize().width);
                    JLabel labeled = (JLabel) sections.getCellRenderer().getListCellRendererComponent(
                            sections, SettingsDialog.Section.INTERFACE, 0, false, false);
                    assertEquals(SettingsDialog.Section.INTERFACE.title, labeled.getText());
                } finally {
                    dialog.dispose();
                }
            });
            String saved = Files.readString(props);
            assertTrue(saved.contains("jmeter.ai.ui.settings.sidebar.width=200"),
                    "the width persists to user.properties");
            assertTrue(saved.contains("jmeter.ai.ui.settings.sidebar.collapsed=false"),
                    "the last toggle wins in user.properties");
        } finally {
            if (JMeterUtils.getJMeterProperties() != null) {
                JMeterUtils.getJMeterProperties().remove("user.properties");
                JMeterUtils.getJMeterProperties().remove(MotionTokens.REDUCE_MOTION_KEY);
                JMeterUtils.getJMeterProperties().remove(SettingsDialog.SIDEBAR_WIDTH_KEY);
                JMeterUtils.getJMeterProperties().remove(SettingsDialog.SIDEBAR_COLLAPSED_KEY);
            }
        }
    }
}
