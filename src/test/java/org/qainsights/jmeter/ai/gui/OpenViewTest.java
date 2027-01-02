package org.qainsights.jmeter.ai.gui;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JComboBox;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;
import org.apache.jmeter.util.JMeterUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;
import org.qainsights.jmeter.ai.gui.ds.DsField;
import org.qainsights.jmeter.ai.gui.ds.DsToast;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;

/** The Settings row that chooses the view Feather Wand opens in. */
class OpenViewTest {

    @TempDir
    Path tempDir;

    private Properties snapshot;

    @BeforeEach
    void rememberProperties() throws Exception {
        if (JMeterUtils.getJMeterProperties() == null) {
            Path file = tempDir.resolve("jmeter.properties");
            Files.writeString(file, "");
            JMeterUtils.loadJMeterProperties(file.toString());
        }
        snapshot = new Properties();
        snapshot.putAll(JMeterUtils.getJMeterProperties());
        JMeterUtils.getJMeterProperties().remove(OpenView.KEY);
    }

    @AfterEach
    void restoreProperties() {
        JMeterUtils.getJMeterProperties().clear();
        JMeterUtils.getJMeterProperties().putAll(snapshot);
    }

    @Test
    void should_useTheChatPanel_when_valueIsMissingOrUnknown() {
        assertEquals(OpenView.CHAT, OpenView.configured());
        JMeterUtils.setProperty(OpenView.KEY, "sidebar");
        assertEquals(OpenView.CHAT, OpenView.configured());
        JMeterUtils.setProperty(OpenView.KEY, " Agent ");
        assertEquals(OpenView.AGENT, OpenView.configured());
    }

    @Test
    void should_saveAtOnce_when_agentViewIsChosen() throws Exception {
        Path props = tempDir.resolve("user.properties");
        SwingUtilities.invokeAndWait(() -> {
            SettingsDialog.Setting row = row(props);
            assertEquals(SettingsDialog.Section.INTERFACE, row.section());
            assertEquals("Open Feather Wand in", combo(row).getAccessibleContext().getAccessibleName());
            assertTrue(row.matches("agent view"), "search finds a choice");
            assertEquals("Chat panel", selected(combo(row)));
            combo(row).setSelectedIndex(1);
        });
        assertEquals(OpenView.AGENT, OpenView.configured());
        assertTrue(Files.readString(props).contains("jmeter.ai.panel.open.view=agent"));
    }

    @Test
    void should_keepTheOldChoice_when_saveFails() throws Exception {
        Path blocked = Files.writeString(tempDir.resolve("file"), "").resolve("user.properties");
        SwingUtilities.invokeAndWait(() -> {
            try (MockedStatic<DsToast> toast = mockStatic(DsToast.class)) {
                JComboBox<JMenuItem> combo = combo(row(blocked));
                combo.setSelectedIndex(1);
                assertEquals("Chat panel", selected(combo));
                toast.verify(() -> DsToast.error(any(), anyString()));
            }
        });
        assertEquals(OpenView.CHAT, OpenView.configured());
    }

    @Test
    void should_notOpenThePanel_when_viewIsChosenInSuperKey() throws Exception {
        Path props = tempDir.resolve("user.properties");
        SwingUtilities.invokeAndWait(() -> {
            JPopupMenu menu = new JPopupMenu();
            menu.add(PreferencesMenuBuilder.build(null, props));
            AtomicInteger opened = new AtomicInteger();
            AiChatPanel hidden = mock(AiChatPanel.class);
            for (CommandPalette.Command command : CommandPalette.fromMenu(menu)) {
                if (command.title().endsWith("Open Feather Wand in: Agent view")) {
                    AiMenuItem.withPanelOpen(command, hidden, opened::incrementAndGet).action().run();
                }
            }
            assertEquals(OpenView.AGENT, OpenView.configured());
            assertEquals(0, opened.get());

            AiMenuItem.withPanelOpen(new CommandPalette.Command("New conversation", "", null, () -> { }),
                    hidden, opened::incrementAndGet).action().run();
            assertEquals(1, opened.get());
        });
    }

    private static SettingsDialog.Setting row(Path props) {
        return SettingsDialog.fromMenu(PreferencesMenuBuilder.build(null, props), null).stream()
                .filter(setting -> setting.title().equals("Open Feather Wand in")).findFirst().orElseThrow();
    }

    @SuppressWarnings("unchecked")
    private static JComboBox<JMenuItem> combo(SettingsDialog.Setting row) {
        return (JComboBox<JMenuItem>) ((DsField) row.control()).control();
    }

    private static String selected(JComboBox<JMenuItem> combo) {
        return combo.getItemAt(combo.getSelectedIndex()).getText();
    }
}
