package org.qainsights.jmeter.ai.gui;

import org.junit.jupiter.api.Test;

import java.awt.Font;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TranscriptViewStopTest {

    @Test
    void abandonedStreamKeepsItsTextAndTheNextReplyGetsANewCard() {
        TranscriptView view = new TranscriptView(new Font(Font.DIALOG, Font.PLAIN, 13));
        view.appendStreamToken("Partial ");
        view.appendStreamToken("answer");

        assertEquals("Partial answer", view.abandonStream(true));

        view.appendStreamToken("Next reply");
        view.completeStream("Next reply");

        assertEquals("Partial answer", view.getCard(0).getText());
        assertEquals("Next reply", view.getCard(1).getText());
    }

    @Test
    void abandonWithoutAStreamReturnsEmptyText() {
        TranscriptView view = new TranscriptView(new Font(Font.DIALOG, Font.PLAIN, 13));
        assertEquals("", view.abandonStream(true));
    }

    @Test
    void onlyAUserStopLabelsAgentActivityStopped() throws Exception {
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            for (boolean stopped : new boolean[]{true, false}) {
                TranscriptView view = new TranscriptView(new Font(Font.DIALOG, Font.PLAIN, 13));
                view.addToolActivity("→ Inspect test plan tree");
                view.abandonStream(stopped);
                var group = java.util.Arrays.stream(view.getComponents())
                        .filter(ToolActivityGroup.class::isInstance).findFirst().orElseThrow();
                var header = (javax.swing.JLabel) ((ToolActivityGroup) group).getComponent(0);
                assertEquals(stopped, header.getText().contains("stopped after"));
                assertTrue(header.getText().contains("1 tool call"));
            }
        });
    }
}
