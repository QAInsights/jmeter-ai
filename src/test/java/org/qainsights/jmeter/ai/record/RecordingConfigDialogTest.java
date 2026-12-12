package org.qainsights.jmeter.ai.record;

import java.awt.GraphicsEnvironment;
import java.lang.reflect.Field;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import org.apache.jmeter.gui.GuiPackage;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.qainsights.jmeter.ai.gui.ds.DsCheckBox;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

class RecordingConfigDialogTest {

    @Test
    void discardChangesCheckboxUsesDesignSystemControl() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            RecordingConfigDialog dialog = new RecordingConfigDialog(null);
            try {
                JCheckBox discard = field(dialog, "discardChangesCheck", JCheckBox.class);
                assertTrue(discard instanceof DsCheckBox);
            } finally {
                dialog.dispose();
            }
        });
    }

    @Test
    void validationMessagesAppearInlineAndClearAfterEditingValidValues() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            GuiPackage guiPackage = mock(GuiPackage.class);
            when(guiPackage.isDirty()).thenReturn(true);
            try (MockedStatic<GuiPackage> gui = mockStatic(GuiPackage.class)) {
                gui.when(GuiPackage::getInstance).thenReturn(guiPackage);
                RecordingConfigDialog dialog = new RecordingConfigDialog(null);
                try {
                    JTextArea prompt = field(dialog, "promptArea", JTextArea.class);
                    JTextField baseUri = field(dialog, "baseUriField", JTextField.class);
                    JCheckBox discard = field(dialog, "discardChangesCheck", JCheckBox.class);
                    JButton start = dialog.getRootPane().getDefaultButton();

                    start.doClick(0);
                    assertEquals("Enter a prompt and a base URI.", dialog.validationMessageText());
                    prompt.setText("Record a checkout flow");
                    assertEquals("", dialog.validationMessageText());

                    baseUri.setText("ftp://example.com");
                    start.doClick(0);
                    assertEquals("Base URI must be an absolute http:// or https:// URL.",
                            dialog.validationMessageText());
                    baseUri.setText("https://example.com");
                    assertEquals("", dialog.validationMessageText());

                    start.doClick(0);
                    assertEquals("Save the test plan first, or tick the box to discard unsaved changes.",
                            dialog.validationMessageText());
                    discard.doClick(0);
                    assertEquals("", dialog.validationMessageText());
                    start.doClick(0);
                    assertEquals("", dialog.validationMessageText());
                    assertTrue(dialog.isConfirmed());
                } finally {
                    dialog.dispose();
                }
            }
        });
    }

    private static <T> T field(RecordingConfigDialog dialog, String name, Class<T> type) {
        try {
            Field field = RecordingConfigDialog.class.getDeclaredField(name);
            field.setAccessible(true);
            return type.cast(field.get(dialog));
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError(exception);
        }
    }
}
