package org.qainsights.jmeter.ai.gui;

import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JFrame;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

class TranscriptScrollContainerTest {
    @Test
    void latestRemainsPaintedAfterTheViewportRepaints() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        JFrame frame = new JFrame();
        TranscriptView transcript = new TranscriptView(new Font(Font.DIALOG, Font.PLAIN, 14));
        JScrollPane scrollPane = new JScrollPane(transcript);
        TranscriptScrollContainer container = new TranscriptScrollContainer(scrollPane);
        try {
            SwingUtilities.invokeAndWait(() -> {
                transcript.addUserMessage("Show me a test plan checklist");
                StringBuilder reply = new StringBuilder("## Checklist\n\n");
                for (int i = 1; i <= 50; i++) {
                    reply.append(i).append(". Check the sampler assertions and expected response.\n");
                }
                transcript.addAssistantMessage(reply.toString());
                frame.setContentPane(container);
                frame.setBounds(25, 25, 600, 320);
                frame.setVisible(true);
            });

            Robot robot = new Robot();
            robot.waitForIdle();
            var bar = scrollPane.getVerticalScrollBar();
            var pill = container.jumpButton();
            var buttonBounds = new AtomicReference<Rectangle>();
            SwingUtilities.invokeAndWait(() -> {
                container.scrollToBottom();
                assertFalse(pill.isVisible());
                bar.setValue(bar.getMinimum());
                assertTrue(pill.isVisible());
            });
            robot.waitForIdle();
            SwingUtilities.invokeAndWait(() -> {
                Point origin = pill.getLocationOnScreen();
                buttonBounds.set(new Rectangle(origin, pill.getSize()));
                container.paintImmediately(container.getVisibleRect());
            });
            Rectangle bounds = buttonBounds.get();
            var before = robot.createScreenCapture(bounds);
            SwingUtilities.invokeAndWait(() -> {
                var viewport = scrollPane.getViewport();
                viewport.paintImmediately(viewport.getVisibleRect());
            });
            robot.waitForIdle();
            var after = robot.createScreenCapture(bounds);
            assertArrayEquals(before.getRGB(0, 0, bounds.width, bounds.height, null, 0, bounds.width),
                    after.getRGB(0, 0, bounds.width, bounds.height, null, 0, bounds.width));
            SwingUtilities.invokeAndWait(() -> {
                pill.doClick();
                assertTrue(ChatScroller.isPinnedToBottom(scrollPane));
                assertFalse(pill.isVisible());
            });
        } finally {
            SwingUtilities.invokeAndWait(frame::dispose);
        }
    }
}
