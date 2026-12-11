package org.qainsights.jmeter.ai.gui.ds;

import java.awt.GraphicsEnvironment;
import javax.swing.JTextField;
import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.gui.FieldComboBox;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

class DsPromptTest {

    @Test
    void textReturnsTheEnteredValueOnOk() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());

        assertEquals("custom id", DsDialogTestSupport.show("Text prompt", () -> DsPrompt.text(
                null, "Text prompt", "Model id", "initial"), dialog -> {
                    JTextField input = DsDialogTestSupport.component(dialog, JTextField.class);
                    assertNotNull(input);
                    assertEquals("OK", dialog.getRootPane().getDefaultButton().getText());
                    input.setText("custom id");
                    input.postActionEvent();
                }));
    }

    @Test
    void textCancelAndEscapeReturnNull() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());

        assertNull(DsDialogTestSupport.show("Text cancel", () -> DsPrompt.text(
                null, "Text cancel", "Model id", ""), dialog ->
                DsDialogTestSupport.button(dialog, "Cancel").doClick(0)));
        assertNull(DsDialogTestSupport.show("Text escape", () -> DsPrompt.text(
                null, "Text escape", "Model id", ""), DsDialogTestSupport::pressEscape));
    }

    @Test
    void choiceReturnsTheSelectedIndexAndCancelReturnsMinusOne() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());

        assertEquals(2, DsDialogTestSupport.show("Choice prompt", () -> DsPrompt.choice(
                null, "Choice prompt", "Choose a plan", new String[] {"First", "Second", "Third"}, 0), dialog -> {
                    FieldComboBox<?> combo = DsDialogTestSupport.component(dialog, FieldComboBox.class);
                    assertNotNull(combo);
                    assertEquals(0, combo.getSelectedIndex());
                    assertEquals("OK", dialog.getRootPane().getDefaultButton().getText());
                    combo.setSelectedIndex(2);
                    DsDialogTestSupport.button(dialog, "OK").doClick(0);
                }));

        assertEquals(-1, DsDialogTestSupport.show("Choice cancel", () -> DsPrompt.choice(
                null, "Choice cancel", "Choose a plan", new String[] {"First"}, 0), dialog -> {
                    DsDialogTestSupport.button(dialog, "Cancel").doClick(0);
                }));
    }
}
