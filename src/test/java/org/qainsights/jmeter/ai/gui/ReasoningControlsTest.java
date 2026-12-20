package org.qainsights.jmeter.ai.gui;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.qainsights.jmeter.ai.service.reasoning.ReasoningSettings;
import org.qainsights.jmeter.ai.utils.AiConfig;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mockStatic;

/**
 * Unit tests for {@link ReasoningControls}: capability-driven visibility,
 * effort repopulation, and writing user choices into {@link ReasoningSettings}.
 */
class ReasoningControlsTest {

    private MockedStatic<AiConfig> aiConfigMockedStatic;
    private ReasoningSettings settings;
    private ReasoningControls controls;

    @BeforeEach
    void setUp() {
        aiConfigMockedStatic = mockStatic(AiConfig.class);
        aiConfigMockedStatic.when(() -> AiConfig.getProperty(anyString(), anyString()))
                .thenAnswer(invocation -> invocation.getArgument(1));
        settings = new ReasoningSettings();
        controls = new ReasoningControls(settings);
    }

    @AfterEach
    void tearDown() {
        aiConfigMockedStatic.close();
    }

    @Test
    void hiddenByDefaultBeforeModelKnown() {
        assertFalse(controls.isVisible());
    }

    @Test
    void modelWithNoReasoningHidesEverything() {
        controls.updateForModel("openai:gpt-4o");
        assertFalse(controls.isVisible());
        assertFalse(controls.getThinkingToggle().isVisible());
        assertFalse(controls.getEffortCombo().isVisible());
    }

    @Test
    void toggleableModelShowsToggleAndEffort() {
        controls.updateForModel("claude-sonnet-4-6");
        assertTrue(controls.isVisible());
        assertTrue(controls.getThinkingToggle().isVisible());
        assertTrue(controls.getEffortCombo().isVisible());
        // effort values come straight from the vendored catalog
        assertEquals(4, controls.getEffortCombo().getItemCount());
        assertEquals("medium", controls.getEffortCombo().getSelectedItem());
    }

    @Test
    void oneMenuHoldsToggleAndEffortAndKeepsOffExplicit() {
        controls.updateForModel("claude-sonnet-4-6");
        var button = controls.getEffortButton();
        assertNotNull(button.getIcon());
        assertEquals("Thinking Off", button.getText());
        var menu = controls.effortMenu();
        assertSame(controls.getThinkingToggle(), menu.getComponent(0));
        for (var child : menu.getComponents()) {
            if (child instanceof javax.swing.JRadioButtonMenuItem item && "high".equals(item.getText())) {
                item.doClick(0);
            }
        }
        assertTrue(settings.isThinkingEnabled());
        assertEquals("high", settings.getEffort());
        assertEquals("Thinking High", button.getText());
        controls.setCompact(true);
        assertEquals("High", button.getText());
        assertEquals("Thinking High", button.getAccessibleContext().getAccessibleName());
    }

    @Test
    void effortWidthTracksZoomEvenWhenTheModelDoesNotChange() {
        controls.updateForModel("claude-sonnet-4-6");
        var button = controls.getEffortButton();
        controls.getThinkingToggle().doClick(0);
        int originalWidth = button.getPreferredSize().width;
        controls.getEffortCombo().setSelectedItem("low");
        button.setFont(button.getFont().deriveFont(button.getFont().getSize2D() * 2));
        controls.setSize(controls.getPreferredSize());
        controls.doLayout();
        assertTrue(button.getWidth() > originalWidth);
        var metrics = button.getFontMetrics(button.getFont());
        for (int i = 0; i < controls.getEffortCombo().getItemCount(); i++) {
            controls.getEffortCombo().setSelectedIndex(i);
            int available = button.getPreferredSize().width - button.getInsets().left - button.getInsets().right
                    - button.getIcon().getIconWidth() - button.getIconTextGap();
            assertTrue(available >= metrics.stringWidth(button.getText()), button.getText());
        }
    }

    @Test
    void alwaysReasoningModelLabelsPillAsThinking() {
        controls.updateForModel("openai:o3");
        assertTrue(controls.isVisible());
        assertFalse(controls.getThinkingToggle().isVisible());
        assertTrue(controls.getEffortButton().isVisible());
        assertEquals("Thinking Medium", controls.getEffortButton().getText());
    }

    @Test
    void alwaysReasoningModelShowsEffortOnly() {
        controls.updateForModel("openai:o3");
        assertTrue(controls.isVisible());
        assertFalse(controls.getThinkingToggle().isVisible());
        assertTrue(controls.getEffortCombo().isVisible());
        assertEquals(3, controls.getEffortCombo().getItemCount());
    }

    @Test
    void noneDisablesThinkingAcrossModelChangesAndPreservesTheLastEffort() {
        controls.updateForModel("openai:gpt-5.1");
        var menu = controls.effortMenu();
        var none = (javax.swing.JRadioButtonMenuItem) menu.getComponent(2);
        assertEquals("none", none.getText());
        none.doClick(0);
        assertFalse(settings.isThinkingEnabled());
        controls.getThinkingToggle().doClick(0);
        assertTrue(settings.isThinkingEnabled());
        none.doClick(0);
        assertFalse(settings.isThinkingEnabled());
        controls.updateForModel("claude-sonnet-4-6");
        assertEquals("Thinking Off", controls.getEffortButton().getText());
        controls.getThinkingToggle().doClick(0);
        assertEquals("Thinking Medium", controls.getEffortButton().getText());
    }

    @Test
    void gpt5xShowsToggleWithNoneLevel() {
        controls.updateForModel("openai:gpt-5.1");
        assertTrue(controls.getThinkingToggle().isVisible());
        assertEquals("none", controls.getEffortCombo().getItemAt(0));
        // default selection skips "none" and lands on medium
        assertEquals("medium", controls.getEffortCombo().getSelectedItem());
    }

    @Test
    void twoLevelModelFallsBackToLastLevelWhenMediumMissing() {
        // gemini-3-pro-image has named levels [low, high] - no medium
        controls.updateForModel("google:gemini-3-pro-image");
        assertEquals(2, controls.getEffortCombo().getItemCount());
        assertEquals("high", controls.getEffortCombo().getSelectedItem());
        assertEquals("high", settings.getEffort());
    }

    @Test
    void toggleWritesIntoSettings() {
        controls.updateForModel("claude-sonnet-4-6");
        // doClick() simulates a real user press (setSelected alone only fires ItemEvents)
        controls.getThinkingToggle().doClick();
        assertTrue(settings.isThinkingEnabled());
        controls.getThinkingToggle().doClick();
        assertFalse(settings.isThinkingEnabled());
    }

    @Test
    void effortSelectionWritesIntoSettings() {
        controls.updateForModel("claude-sonnet-4-6");
        controls.getEffortCombo().setSelectedItem("high");
        assertEquals("high", settings.getEffort());
    }

    @Test
    void validEffortChoiceSurvivesModelSwitch() {
        settings.setEffort("high");
        controls.updateForModel("claude-sonnet-4-6");
        assertEquals("high", controls.getEffortCombo().getSelectedItem());
        controls.updateForModel("google:gemini-2.5-flash");
        assertEquals("high", controls.getEffortCombo().getSelectedItem());
    }

    @Test
    void nullModelHidesEverything() {
        controls.updateForModel(null);
        assertFalse(controls.isVisible());
    }

    @Test
    void ollamaPropertyDefaultsShownWhenUntouched() {
        aiConfigMockedStatic.when(() -> AiConfig.getProperty("ollama.thinking.mode", "DISABLED"))
                .thenReturn("ENABLED");
        aiConfigMockedStatic.when(() -> AiConfig.getProperty("ollama.thinking.level", "medium"))
                .thenReturn("HIGH");

        controls.updateForModel("ollama:qwen3:8b");

        assertTrue(controls.getThinkingToggle().isSelected(),
                "ollama.thinking.mode=ENABLED must preselect the toggle");
        assertEquals("high", controls.getEffortCombo().getSelectedItem(),
                "ollama.thinking.level must preselect the effort");
    }

    @Test
    void userChoiceBeatsOllamaPropertyDefault() {
        aiConfigMockedStatic.when(() -> AiConfig.getProperty("ollama.thinking.mode", "DISABLED"))
                .thenReturn("ENABLED");

        settings.userSetThinkingEnabled(false);
        settings.userSetEffort("low");
        controls.updateForModel("ollama:qwen3:8b");

        assertFalse(controls.getThinkingToggle().isSelected(),
                "a deliberate user toggle-off must win over the property default");
        assertEquals("low", controls.getEffortCombo().getSelectedItem());
    }

    @Test
    void toggleClickMarksThinkingToggled() {
        controls.updateForModel("claude-sonnet-4-6");
        assertFalse(settings.isThinkingToggled());
        controls.getThinkingToggle().doClick();
        assertTrue(settings.isThinkingToggled());
    }

    @Test
    void fableShowsToggleAndFullEffortRange() {
        // fable is adaptive-thinking with the full effort range (low..max)
        controls.updateForModel("claude-fable-5");
        assertTrue(controls.isVisible());
        assertTrue(controls.getThinkingToggle().isVisible());
        assertTrue(controls.getEffortCombo().isVisible());
        assertEquals(5, controls.getEffortCombo().getItemCount());
    }

    @Test
    void nonToggleableReasoningModelShowsEffortOnly() {
        // gemini-2.5-pro always thinks (no toggle in the data) - budget dropdown only
        controls.updateForModel("google:gemini-2.5-pro");
        assertTrue(controls.isVisible());
        assertFalse(controls.getThinkingToggle().isVisible());
        assertTrue(controls.getEffortCombo().isVisible());
    }
}
