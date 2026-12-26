package org.qainsights.jmeter.ai.gui;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.apache.jmeter.gui.plugin.MenuCreator.MENU_LOCATION;
import org.qainsights.jmeter.ai.utils.AiConfig;

import javax.swing.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;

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

    @Test
    void testGetMenuItemsAtLocation_Run_defaultHidesDevMenus() {
        // default mock returns property defaults → jmeter.ai.dev.menu=false
        AiMenuCreator creator = new AiMenuCreator();
        JMenuItem[] items = creator.getMenuItemsAtLocation(MENU_LOCATION.RUN);

        assertNotNull(items);
        assertEquals(6, items.length);
        assertTrue(items[0] instanceof AiMenuItem);
        assertTrue(items[1] instanceof org.qainsights.jmeter.ai.correlation.CorrelationMenuItem);
        assertTrue(items[2] instanceof org.qainsights.jmeter.ai.claudecode.ClaudeCodeMenuItem);
        assertTrue(items[3] instanceof WorkloadDesignerMenuItem);
        assertEquals("Chaos Test...", items[4].getText());
        assertTrue(items[5] instanceof McpServerMenuItem);
    }

    @Test
    void testGetMenuItemsAtLocation_Run_devMenusWhenEnabled() {
        aiConfigMockedStatic.when(() -> AiConfig.getProperty(anyString(), anyString())).thenAnswer(invocation -> {
            String key = invocation.getArgument(0);
            String defaultValue = invocation.getArgument(1);
            if (key.equals(AiMenuCreator.DEV_MENU_PROPERTY)) return "true";
            if (key.equals("jmeter.ai.service.type")) return "openai";
            if (key.equals("openai.api.key")) return "test-key";
            if (key.equals("openai.default.model")) return "gpt-4o";
            return defaultValue;
        });

        AiMenuCreator creator = new AiMenuCreator();
        JMenuItem[] items = creator.getMenuItemsAtLocation(MENU_LOCATION.RUN);

        assertNotNull(items);
        assertEquals(11, items.length);
        assertTrue(items[0] instanceof AiMenuItem);
        assertTrue(items[1] instanceof org.qainsights.jmeter.ai.correlation.CorrelationMenuItem);
        assertTrue(items[2] instanceof org.qainsights.jmeter.ai.claudecode.ClaudeCodeMenuItem);
        assertTrue(items[3] instanceof WorkloadDesignerMenuItem);
        assertEquals("Chaos Test...", items[4].getText());
        assertTrue(items[5] instanceof McpServerMenuItem);
        assertTrue(items[6] instanceof org.qainsights.jmeter.ai.agent.dev.AddElementDevMenuItem);
        assertTrue(items[7] instanceof org.qainsights.jmeter.ai.agent.dev.UpdateElementPropertyDevMenuItem);
        assertTrue(items[8] instanceof org.qainsights.jmeter.ai.agent.dev.DeleteElementDevMenuItem);
        assertTrue(items[9] instanceof org.qainsights.jmeter.ai.agent.dev.ToggleElementDevMenuItem);
        assertTrue(items[10] instanceof org.qainsights.jmeter.ai.agent.dev.MoveElementDevMenuItem);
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
    void testGetTopLevelMenus() {
        AiMenuCreator creator = new AiMenuCreator();
        JMenu[] menus = creator.getTopLevelMenus();

        assertNotNull(menus);
        assertEquals(0, menus.length);
    }

    @Test
    void testLocaleChanged() {
        AiMenuCreator creator = new AiMenuCreator();
        assertFalse(creator.localeChanged(new JMenu()));
        
        // This should run without throwing exceptions
        assertDoesNotThrow(() -> creator.localeChanged());
    }
}
