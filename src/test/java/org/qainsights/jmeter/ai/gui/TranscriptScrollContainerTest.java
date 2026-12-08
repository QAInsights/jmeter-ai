package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Toolkit;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseMotionAdapter;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JFrame;
import javax.swing.JScrollPane;
import javax.swing.JTextPane;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

class TranscriptScrollContainerTest {
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
    void draggingAcrossTheViewportEdgeSelectsAndScrollsTheNestedMessagePane(boolean streaming) throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        JFrame frame = new JFrame();
        TranscriptView transcript = new TranscriptView(new Font(Font.DIALOG, Font.PLAIN, 14));
        JScrollPane scrollPane = new JScrollPane(transcript);
        TranscriptScrollContainer container = new TranscriptScrollContainer(scrollPane);
        var bar = scrollPane.getVerticalScrollBar();
        var viewport = scrollPane.getViewport();
        var body = new AtomicReference<JTextPane>();
        var start = new AtomicReference<Point>();
        var above = new AtomicReference<Point>();
        var initial = new java.util.concurrent.atomic.AtomicInteger();
        String reply = "Check these assertions for the sampler under test.\n".repeat(100);
        Robot robot = new Robot();
        try {
            SwingUtilities.invokeAndWait(() -> {
                var spacer = new javax.swing.JPanel();
                spacer.setPreferredSize(new java.awt.Dimension(1, 70));
                frame.add(spacer, BorderLayout.NORTH);
                frame.add(container, BorderLayout.CENTER);
                frame.setBounds(25, 25, 600, 360);
                frame.setVisible(true);
                transcript.addUserMessage("Show me a checklist");
                if (streaming) {
                    transcript.appendStreamToken(reply);
                } else {
                    transcript.addAssistantMessage(reply);
                }
            });
            robot.waitForIdle();
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(ChatScroller.isPinnedToBottom(scrollPane));
                initial.set(bar.getValue());
                assertTrue(initial.get() > 0);
                MessageCard card = transcript.getCard(1);
                body.set((JTextPane) ((BorderLayout) card.getLayout()).getLayoutComponent(BorderLayout.CENTER));
                Point top = viewport.getLocationOnScreen();
                start.set(new Point(top.x + 100, top.y + 65));
                above.set(new Point(top.x + 100, top.y - 35));
                Point inPane = new Point(start.get());
                SwingUtilities.convertPointFromScreen(inPane, body.get());
                assertTrue(body.get().getVisibleRect().contains(inPane));
            });
            robot.mouseMove(start.get().x, start.get().y);
            robot.mousePress(MouseEvent.BUTTON1_DOWN_MASK);
            try {
                robot.mouseMove(above.get().x, above.get().y);
                robot.waitForIdle();
                CountDownLatch continuedScrolling = new CountDownLatch(1);
                SwingUtilities.invokeAndWait(() -> {
                    assertNotNull(body.get().getSelectedText(), "The drag should select real message text");
                    assertTrue(bar.getValue() < initial.get(), "Selection did not scroll up");
                    assertTrue(container.jumpButton().isVisible(), "Selection did not unpin from live output");
                    int afterDrag = bar.getValue();
                    bar.addAdjustmentListener(event -> {
                        if (event.getValue() < afterDrag) {
                            continuedScrolling.countDown();
                        }
                    });
                });
                assertTrue(continuedScrolling.await(5, TimeUnit.SECONDS),
                        "Holding the drag above the viewport should keep scrolling without another mouse move");
            } finally {
                robot.mouseRelease(MouseEvent.BUTTON1_DOWN_MASK);
            }
            if (streaming) {
                var selection = new AtomicReference<String>();
                var position = new java.util.concurrent.atomic.AtomicInteger();
                robot.waitForIdle();
                SwingUtilities.invokeAndWait(() -> {
                    selection.set(body.get().getSelectedText());
                    assertNotNull(selection.get());
                    position.set(bar.getValue());
                    transcript.appendStreamToken("Final **check**.\n");
                });
                robot.waitForIdle();
                SwingUtilities.invokeAndWait(() -> {
                    assertEquals(position.get(), bar.getValue());
                    assertTrue(container.jumpButton().isVisible());
                    assertEquals(selection.get(), body.get().getSelectedText());
                    transcript.completeStream(reply + "Final **check**.\n");
                    assertEquals(selection.get(), body.get().getSelectedText());
                    body.get().setCaretPosition(body.get().getSelectionEnd());
                });
                SwingUtilities.invokeAndWait(() -> {
                    assertTrue(body.get().getText().contains("Final check."));
                    assertFalse(body.get().getText().contains("**check**"));
                });
            }
        } finally {
            SwingUtilities.invokeAndWait(frame::dispose);
        }
    }

    @Test
    void pinnedFollowUpAndFastReplyStayAtBottomAcrossLayoutChanges() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        JFrame frame = new JFrame();
        TranscriptView transcript = new TranscriptView(new Font(Font.DIALOG, Font.PLAIN, 14));
        JScrollPane scrollPane = new JScrollPane(transcript);
        TranscriptScrollContainer container = new TranscriptScrollContainer(scrollPane);
        var toolbar = new javax.swing.JPanel();
        toolbar.setPreferredSize(new java.awt.Dimension(1, 55));
        toolbar.setVisible(false);
        Robot robot = new Robot();
        try {
            SwingUtilities.invokeAndWait(() -> {
                frame.add(container, java.awt.BorderLayout.CENTER);
                frame.add(toolbar, java.awt.BorderLayout.SOUTH);
                frame.setBounds(25, 25, 600, 320);
                frame.setVisible(true);
                transcript.addUserMessage("Show me a checklist");
                transcript.addAssistantMessage("Check the sampler assertions.\n\n".repeat(25));
            });
            robot.waitForIdle();
            SwingUtilities.invokeAndWait(container::scrollToBottom);
            for (int i = 0; i < 2; i++) {
                SwingUtilities.invokeAndWait(() -> {
                    assertTrue(ChatScroller.isPinnedToBottom(scrollPane));
                    transcript.addUserMessage("What should I check next?");
                    transcript.showThinking();
                });
                SwingUtilities.invokeAndWait(() -> {
                    transcript.hideThinking();
                    transcript.addAssistantMessage("Check the response codes.");
                    // The surrounding chat layout can change when the reply is shown.
                    SwingUtilities.invokeLater(() -> toolbar.setVisible(true));
                });
                robot.waitForIdle();
                SwingUtilities.invokeAndWait(() -> {
                    assertTrue(ChatScroller.isPinnedToBottom(scrollPane));
                    assertFalse(container.jumpButton().isVisible());
                });
            }
        } finally {
            SwingUtilities.invokeAndWait(frame::dispose);
        }
    }

    @Test
    void pinnedAgentFollowUpKeepsReplyAndUndoFooterInView() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        JFrame frame = new JFrame();
        TranscriptView transcript = new TranscriptView(new Font(Font.DIALOG, Font.PLAIN, 14));
        JScrollPane scrollPane = new JScrollPane(transcript);
        TranscriptScrollContainer container = new TranscriptScrollContainer(scrollPane);
        var footer = new AtomicReference<QuietButton>();
        Robot robot = new Robot();
        try {
            SwingUtilities.invokeAndWait(() -> {
                frame.setContentPane(container);
                frame.setBounds(25, 25, 600, 320);
                frame.setVisible(true);
                transcript.addUserMessage("Show me the plan");
                transcript.addAssistantMessage("Here are the samplers.\n\n".repeat(25));
            });
            robot.waitForIdle();
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(ChatScroller.isPinnedToBottom(scrollPane));
                transcript.addUserMessage("Update Group A");
                for (int i = 0; i < 24; i++) {
                    transcript.addToolActivity("→ Inspect Group A");
                }
            });
            robot.waitForIdle();
            SwingUtilities.invokeAndWait(() -> {
                transcript.scrollRectToVisible(new Rectangle(0, 0, 1, 1));
                transcript.appendStreamToken("Updated Group A.");
                transcript.completeStream("Updated Group A.");
                footer.set(transcript.addAgentUndoFooter("Plan changes: 1 modified", () -> {}));
            });
            robot.waitForIdle();
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(ChatScroller.isPinnedToBottom(scrollPane));
                assertFalse(container.jumpButton().isVisible());
                var reply = transcript.getCard(3);
                assertEquals(reply.getSize(), reply.getVisibleRect().getSize());
                assertEquals(footer.get().getSize(), footer.get().getVisibleRect().getSize());
            });
        } finally {
            SwingUtilities.invokeAndWait(frame::dispose);
        }
    }

    @Test
    void liveTokensPreserveUserScrollUntilLatestOrKeyboardEnd() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        JFrame frame = new JFrame();
        TranscriptView transcript = new TranscriptView(new Font(Font.DIALOG, Font.PLAIN, 14));
        JScrollPane scrollPane = new JScrollPane(transcript);
        TranscriptScrollContainer container = new TranscriptScrollContainer(scrollPane);
        var bar = scrollPane.getVerticalScrollBar();
        var pill = container.jumpButton();
        String line = "Check the sampler assertions and expected response.\n";
        Robot robot = new Robot();
        CountDownLatch focused = new CountDownLatch(1);
        try {
            SwingUtilities.invokeAndWait(() -> {
                frame.setContentPane(container);
                frame.setBounds(25, 25, 600, 320);
                frame.setVisible(true);
                transcript.addUserMessage("Show me a checklist");
                transcript.appendStreamToken(line.repeat(50));
            });
            robot.waitForIdle();

            SwingUtilities.invokeAndWait(() -> {
                assertTrue(ChatScroller.isPinnedToBottom(scrollPane));
                transcript.appendStreamToken(line.repeat(4));
                // A scrollbar drag can begin before the token's deferred scroll runs.
                bar.setValueIsAdjusting(true);
                bar.setValue(10);
            });
            SwingUtilities.invokeAndWait(() -> {
                assertEquals(10, bar.getValue());
                assertTrue(pill.isVisible());
                bar.setValueIsAdjusting(false);
                transcript.appendStreamToken(line.repeat(8));
            });
            SwingUtilities.invokeAndWait(() -> {
                assertEquals(10, bar.getValue());
                assertTrue(pill.isVisible());
                pill.doClick();
                assertFalse(pill.isVisible());
                transcript.appendStreamToken(line.repeat(6));
            });
            robot.waitForIdle();
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(ChatScroller.isPinnedToBottom(scrollPane));
                transcript.addMouseMotionListener(new MouseMotionAdapter() {
                    @Override
                    public void mouseDragged(MouseEvent event) {
                        scrollPane.getViewport().setViewPosition(new Point(0, 20));
                    }
                });
                Toolkit.getDefaultToolkit().getSystemEventQueue().postEvent(new MouseEvent(transcript,
                        MouseEvent.MOUSE_DRAGGED, System.currentTimeMillis(), MouseEvent.BUTTON1_DOWN_MASK,
                        5, 5, 0, false, MouseEvent.NOBUTTON));
            });
            robot.waitForIdle();
            SwingUtilities.invokeAndWait(() -> {
                assertEquals(20, bar.getValue());
                assertTrue(pill.isVisible());
                transcript.appendStreamToken(line.repeat(6));
            });
            robot.waitForIdle();
            SwingUtilities.invokeAndWait(() -> {
                assertEquals(20, bar.getValue());
                pill.doClick();
                if (scrollPane.isFocusOwner()) {
                    focused.countDown();
                } else {
                    scrollPane.addFocusListener(new FocusAdapter() {
                        @Override
                        public void focusGained(FocusEvent event) {
                            focused.countDown();
                        }
                    });
                    frame.toFront();
                    scrollPane.requestFocus();
                }
            });
            assertTrue(focused.await(5, TimeUnit.SECONDS), "Scroll pane did not receive keyboard focus");
            robot.waitForIdle();
            robot.keyPress(KeyEvent.VK_UP);
            robot.keyRelease(KeyEvent.VK_UP);
            robot.waitForIdle();
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(pill.isVisible());
                transcript.appendStreamToken(line.repeat(6));
            });
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(pill.isVisible());
            });
            robot.keyPress(KeyEvent.VK_CONTROL);
            robot.keyPress(KeyEvent.VK_END);
            robot.keyRelease(KeyEvent.VK_END);
            robot.keyRelease(KeyEvent.VK_CONTROL);
            robot.waitForIdle();
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(ChatScroller.isPinnedToBottom(scrollPane));
                transcript.appendStreamToken(line.repeat(6));
            });
            robot.waitForIdle();
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(ChatScroller.isPinnedToBottom(scrollPane));
                assertFalse(pill.isVisible());
            });
        } finally {
            SwingUtilities.invokeAndWait(frame::dispose);
        }
    }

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

    @Test
    void wizardWelcomeStaysAtTopAndHidesLatestPillEvenWhenContentOverflows() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        JFrame frame = new JFrame();
        TranscriptView transcript = new TranscriptView(new Font(Font.DIALOG, Font.PLAIN, 14));
        JScrollPane scrollPane = new JScrollPane(transcript);
        TranscriptScrollContainer container = new TranscriptScrollContainer(scrollPane);
        Robot robot = new Robot();
        try {
            SwingUtilities.invokeAndWait(() -> {
                frame.add(container, BorderLayout.CENTER);
                frame.setBounds(25, 25, 420, 220);
                frame.setVisible(true);
                FirstRunWizardCard wizard = new FirstRunWizardCard(
                        new FirstRunWizardCard.State(FirstRunWizardCard.Step.PROVIDER, false, false, "Free",
                                true, false, org.qainsights.jmeter.ai.service.firstrun.FirstRunTarget.demoTarget()),
                        new Font(Font.DIALOG, Font.PLAIN, 13),
                        () -> { }, () -> { }, step -> { }, (choice, target) -> { });
                transcript.showWelcome("# Welcome", null, java.util.List.of(), null, wizard);
            });
            robot.waitForIdle();
            SwingUtilities.invokeAndWait(() -> { });
            robot.waitForIdle();
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(transcript.isWelcomeShowing());
                assertTrue(transcript.getPreferredSize().height > scrollPane.getViewport().getHeight(),
                        "content must overflow for this test to be meaningful");
                assertEquals(0, scrollPane.getViewport().getViewPosition().y);
                assertFalse(container.jumpButton().isVisible());
            });
        } finally {
            SwingUtilities.invokeAndWait(frame::dispose);
        }
    }
}
