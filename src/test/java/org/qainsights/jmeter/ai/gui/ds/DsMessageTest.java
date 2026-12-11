package org.qainsights.jmeter.ai.gui.ds;

import java.awt.GraphicsEnvironment;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

class DsMessageTest {

    @Test
    void usesTheSuppliedComponentAndAClosesDefaultButton() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        JPanel body = new JPanel();

        DsDialogTestSupport.show("Message body", () -> {
            DsMessage.show(null, "Message body", body);
            return null;
        }, dialog -> {
            assertEquals("Message body", dialog.getTitle());
            assertTrue(SwingUtilities.isDescendingFrom(body, dialog.bodyPanel()));
            DsButton close = DsDialogTestSupport.button(dialog, "Close");
            assertNotNull(close);
            assertEquals("Close", dialog.getRootPane().getDefaultButton().getText());
            close.doClick(0);
        });
    }

    @Test
    void escapeClosesTheMessage() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());

        DsDialogTestSupport.show("Message escape", () -> {
            DsMessage.show(null, "Message escape", "Information");
            return null;
        }, DsDialogTestSupport::pressEscape);
    }
}
