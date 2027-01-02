package org.qainsights.jmeter.ai.gui;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.apache.jmeter.gui.plugin.MenuCreator.MENU_LOCATION;
import org.qainsights.jmeter.ai.gui.desktop.EnhancedUi;
import org.qainsights.jmeter.ai.utils.AiConfig;

import java.awt.Component;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.swing.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AiMenuCreatorTest {

    @Test
    void copyingMcpSetupAgainRestartsTheSameFeedbackTimer() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try (var timers = mockConstruction(Timer.class)) {
                JButton copy = McpServerMenuItem.McpServerDialog.createCopyButton(() -> { });
                var listener = copy.getActionListeners()[0];
                listener.actionPerformed(null);
                listener.actionPerformed(null);

                assertEquals("Copied", copy.getText());
                assertEquals(1, timers.constructed().size());
                verify(timers.constructed().get(0), times(2)).restart();
            }
        });
    }

    private MockedStatic<AiConfig> aiConfigMockedStatic;

    @BeforeEach
    void setUp() {
        aiConfigMockedStatic = mockStatic(AiConfig.class);
        aiConfigMockedStatic.when(() -> AiConfig.getProperty(anyString(), anyString())).thenAnswer(invocation -> {
            String key = invocation.getArgument(0);
            String defaultValue = invocation.getArgument(1);
            if (key.equals("jmeter.ai.service.type")) return "openai";
            if (key.equals("openai.api.key")) return "test-key";
            if (key.equals("openai.default.model")) return "gpt-4o";
            return defaultValue;
        });
    }

    @AfterEach
    void tearDown() {
        if (aiConfigMockedStatic != null) {
            aiConfigMockedStatic.close();
        }
    }

    private static List<String> labels(JMenu menu) {
        List<String> labels = new ArrayList<>();
        for (Component child : menu.getMenuComponents()) {
            labels.add(child instanceof JMenuItem item ? item.getText() : "-");
        }
        return labels;
    }

    @Test
    void runKeepsOnlyTheEntryThatOpensTheChat() {
        AiMenuCreator creator = new AiMenuCreator();
        JMenuItem[] items = creator.getMenuItemsAtLocation(MENU_LOCATION.RUN);

        assertEquals(1, items.length);
        assertInstanceOf(AiMenuItem.class, items[0]);
        assertEquals("Open Feather Wand", items[0].getText());
        assertEquals(FeatherWandToolbar.toggleKeyStroke(), items[0].getAccelerator());
        assertEquals(0, creator.getMenuItemsAtLocation(MENU_LOCATION.SEARCH).length);
    }

    @Test
    void oneTopLevelMenuHoldsEveryTool() {
        JMenu[] menus = new AiMenuCreator().getTopLevelMenus();

        assertEquals(1, menus.length);
        assertEquals("Feather Wand", menus[0].getText());
        assertEquals(List.of("Open Feather Wand", "Agent view", "Super Key", "-",
                "Record browser flow\u2026", "Workload Designer\u2026", "Correlation Studio\u2026",
                "Parameterize this\u2026", "Chaos Test\u2026", "-",
                "AI CLI Terminal", "MCP Server\u2026", "-",
                "Enhanced UI", "Appearance\u2026", "Settings\u2026", "-",
                "Guided first run", "Help"), labels(menus[0]));
        assertEquals(List.of("Documentation", "Keyboard shortcuts", "What's new", "-", "About Feather Wand"),
                labels((JMenu) menus[0].getMenuComponent(menus[0].getMenuComponentCount() - 1)));
    }

    @Test
    void menuRowsHaveIconsAndDistinctMnemonics() {
        JMenu menu = new AiMenuCreator().getTopLevelMenus()[0];
        Set<Integer> mnemonics = new HashSet<>();
        for (Component child : menu.getMenuComponents()) {
            if (child instanceof JMenuItem item) {
                // Enhanced UI shows its check mark where the other rows show an icon.
                assertTrue(item instanceof JCheckBoxMenuItem || item.getIcon() != null, item.getText());
                assertTrue(FeatherWandToolbar.isMac() || mnemonics.add(item.getMnemonic()), item.getText());
            }
        }
    }

    @Test
    void openingTheMenuDisablesWhatCannotRunNow() {
        JMenu menu = new AiMenuCreator().getTopLevelMenus()[0];
        ((FeatherWandMenu) menu).menuSelected(null);

        for (Component child : menu.getMenuComponents()) {
            if (child instanceof JMenuItem item) {
                // Outside JMeter there is no tree selection and no Enhanced UI.
                boolean expected = !List.of("Parameterize this\u2026", "Enhanced UI", "Appearance\u2026")
                        .contains(item.getText());
                assertEquals(expected, item.isEnabled(), item.getText());
            }
        }
    }

    @Test
    void enhancedUiAndAppearanceReachEnhancedUi() {
        EnhancedUi ui = mock(EnhancedUi.class);
        try (MockedStatic<EnhancedUi> current = mockStatic(EnhancedUi.class)) {
            current.when(EnhancedUi::current).thenReturn(ui);
            var menu = (FeatherWandMenu) new AiMenuCreator().getTopLevelMenus()[0];
            JMenuItem enhanced = row(menu, "Enhanced UI");
            JMenuItem appearance = row(menu, "Appearance\u2026");

            menu.menuSelected(null);
            assertFalse(enhanced.isSelected());
            assertFalse(appearance.isEnabled(), "Appearance belongs to Enhanced UI");
            when(ui.isEnabled()).thenReturn(true);
            enhanced.doClick(0);
            verify(ui).toggleEnabledFromShortcut();
            assertTrue(enhanced.isSelected());

            menu.menuSelected(null);
            assertTrue(appearance.isEnabled());
            appearance.doClick(0);
            verify(ui).openAppearanceFromShortcut();
        }
    }

    private static JMenuItem row(JMenu menu, String label) {
        return java.util.Arrays.stream(menu.getMenuComponents())
                .filter(child -> child instanceof JMenuItem item && label.equals(item.getText()))
                .map(JMenuItem.class::cast).findFirst().orElseThrow();
    }

    @Test
    void developerItemsJoinTheMenuOnlyWhenTurnedOn() {
        int normal = new AiMenuCreator().getTopLevelMenus()[0].getMenuComponentCount();
        aiConfigMockedStatic.when(() -> AiConfig.getProperty(anyString(), anyString())).thenAnswer(invocation ->
                invocation.getArgument(0).equals(AiMenuCreator.DEV_MENU_PROPERTY) ? "true" : invocation.getArgument(1));

        JMenu menu = new AiMenuCreator().getTopLevelMenus()[0];
        assertEquals(normal + 6, menu.getMenuComponentCount());
        assertEquals(List.of(org.qainsights.jmeter.ai.agent.dev.AddElementDevMenuItem.class,
                org.qainsights.jmeter.ai.agent.dev.UpdateElementPropertyDevMenuItem.class,
                org.qainsights.jmeter.ai.agent.dev.DeleteElementDevMenuItem.class,
                org.qainsights.jmeter.ai.agent.dev.ToggleElementDevMenuItem.class,
                org.qainsights.jmeter.ai.agent.dev.MoveElementDevMenuItem.class),
                java.util.Arrays.stream(menu.getMenuComponents()).skip(normal + 1).map(Object::getClass).toList());
    }

    @Test
    void isDevMenuEnabled_defaultsFalse() {
        assertFalse(AiMenuCreator.isDevMenuEnabled());
    }

    @Test
    void testGetMenuItemsAtLocation_Other() {
        AiMenuCreator creator = new AiMenuCreator();
        JMenuItem[] items = creator.getMenuItemsAtLocation(MENU_LOCATION.EDIT);

        assertNotNull(items);
        assertEquals(0, items.length);
    }

    @Test
    void testLocaleChanged() {
        AiMenuCreator creator = new AiMenuCreator();
        assertFalse(creator.localeChanged(new JMenu()));
        
        // This should run without throwing exceptions
        assertDoesNotThrow(() -> creator.localeChanged());
    }
}
