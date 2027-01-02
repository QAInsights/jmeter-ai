package org.qainsights.jmeter.ai.gui.ds;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.IntStream;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JFrame;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

import static org.junit.jupiter.api.Assertions.*;

class DsHoverCardTest {

    private static final Dimension WINDOW = new Dimension(1000, 600);
    private static final Dimension CARD = new Dimension(240, 80);

    @Test
    void opensRightOfTheListLevelWithTheRow() {
        Rectangle placed = DsHoverCard.place(
                new Rectangle(4, 200, 190, 28), new Rectangle(0, 0, 216, 600), WINDOW, CARD);
        assertEquals(new Rectangle(216 + UiTokens.SPACE_1, 200, 240, 80), placed);
    }

    @Test
    void usesTheOtherSideWhenTheListIsAtTheRightEdge() {
        Rectangle list = new Rectangle(784, 0, 216, 600);
        Rectangle placed = DsHoverCard.place(new Rectangle(788, 200, 190, 28), list, WINDOW, CARD);
        assertEquals(list.x - UiTokens.SPACE_1, placed.x + placed.width);
    }

    @Test
    void staysInsideTheWindowAndOffTheRowWhenNeitherSideHasRoom() {
        Dimension narrow = new Dimension(300, 400);
        Rectangle list = new Rectangle(0, 0, 216, 400);
        Rectangle row = new Rectangle(4, 100, 190, 28);
        Rectangle under = DsHoverCard.place(row, list, narrow, CARD);
        assertTrue(new Rectangle(narrow).contains(under), under.toString());
        assertEquals(row.y + row.height + UiTokens.SPACE_1, under.y);

        Rectangle last = new Rectangle(4, 370, 190, 28);
        Rectangle over = DsHoverCard.place(last, list, narrow, CARD);
        assertTrue(new Rectangle(narrow).contains(over), over.toString());
        assertFalse(over.intersects(last));
    }

    @Test
    void shrinksToAWindowThatIsSmallerThanTheCard() {
        Dimension tiny = new Dimension(200, 60);
        Rectangle placed = DsHoverCard.place(
                new Rectangle(4, 20, 180, 28), new Rectangle(0, 0, 190, 60), tiny, CARD);
        assertTrue(new Rectangle(tiny).contains(placed), placed.toString());
    }

    @Test
    void movesUpForTheLastRowInTheWindow() {
        Rectangle placed = DsHoverCard.place(
                new Rectangle(4, 570, 190, 28), new Rectangle(0, 0, 216, 600), WINDOW, CARD);
        assertEquals(WINDOW.height - UiTokens.SPACE_2, placed.y + placed.height);
    }

    @Test
    void closesWhenItsRowScrollsOrGoesAway() throws Exception {
        inWindow(list -> {
            list.card.offer(list.rows[0], DsHoverCardTest::details);
            assertFalse(list.card.isOpen(), "waits before it opens");
            list.card.open();
            assertTrue(list.card.isOpenFor(list.rows[0]));
            list.scroll.getViewport().setViewPosition(new Point(0, 10));
        }, list -> {
            assertFalse(list.card.isOpen(), "closes on scroll");
            list.card.offer(list.rows[1], DsHoverCardTest::details);
            list.card.open();
            list.content.remove(list.rows[1]);
        }, list -> {
            assertFalse(list.card.isOpen(), "closes with its row");
            assertNull(list.card.getParent());
        });
    }

    @Test
    void followsThePointerFromRowToRowWithoutWaiting() throws Exception {
        inWindow(list -> {
            list.card.offer(list.rows[0], DsHoverCardTest::details);
            list.card.open();
            list.card.leave(list.rows[0]);
            assertFalse(list.card.isOpen());
            list.card.offer(list.rows[1], DsHoverCardTest::details);
            assertTrue(list.card.isOpenFor(list.rows[1]));

            list.card.leave(list.rows[0]);
            assertTrue(list.card.isOpen(), "another row cannot close it");

            list.card.dismiss();
            list.card.offer(list.rows[2], DsHoverCardTest::details);
            assertFalse(list.card.isOpen(), "a click starts over");
        });
    }

    @Test
    void staysOutOfTheWayOfMenusAndTheMouse() throws Exception {
        inWindow(list -> {
            list.card.offer(list.rows[0], DsHoverCardTest::details);
            list.card.open();
            assertTrue(list.card.isOpen());
            assertFalse(list.card.contains(5, 5));

            JPopupMenu menu = new JPopupMenu();
            menu.add(new JMenuItem("Rename"));
            menu.show(list.rows[0], 0, 0);
            list.card.offer(list.rows[1], DsHoverCardTest::details);
            list.card.open();
            assertFalse(list.card.isOpen());
            menu.setVisible(false);
        });
    }

    @Test
    void wrapsLongTextAndShowsMarkupAsText() throws Exception {
        inWindow(list -> {
            String title = "<html><b>checkout</b> " + "latency in the payment step ".repeat(20);
            String plan = "production-checkout-load-test-with-baseline-and-canary-for-eu-west-run-2027-01-02.jmx";
            list.card.offer(list.rows[0], () -> new DsHoverCard.Details(
                    new Font(Font.DIALOG, Font.PLAIN, 12), title, List.of("2h ago", plan), List.of()));
            list.card.open();
            List<JTextArea> texts = Arrays.stream(list.card.getComponents())
                    .filter(JTextArea.class::isInstance).map(JTextArea.class::cast).toList();
            assertTrue(texts.get(0).getText().startsWith("<html><b>checkout</b>"));
            assertTrue(texts.get(0).getText().endsWith("\u2026"));
            assertEquals(List.of("2h ago", plan), List.of(texts.get(1).getText(), texts.get(2).getText()));
            assertTrue(lines(texts.get(0)) > 2);
            assertEquals(1, lines(texts.get(1)));
            assertTrue(lines(texts.get(2)) > 1, "a file name has no spaces to break at");
            assertTrue(list.card.getWidth() <= Math.round(DsHoverCard.MAX_WIDTH * UiTokens.zoom()));
        });
    }

    @Test
    void putsPillsOnMoreRowsRatherThanCuttingThemOff() throws Exception {
        inWindow(list -> {
            List<DsPill> pills = IntStream.range(0, 9).mapToObj(i -> new DsPill("Correlate " + i)).toList();
            list.card.offer(list.rows[0], () -> new DsHoverCard.Details(
                    new Font(Font.DIALOG, Font.PLAIN, 12), "Fix the checkout errors", List.of("2h ago"), pills));
            list.card.open();
            list.card.getRootPane().validate();
            Rectangle inside = new Rectangle(list.card.getSize());
            for (DsPill pill : pills) {
                Rectangle bounds = SwingUtilities.convertRectangle(
                        pill.getParent(), pill.getBounds(), list.card);
                assertTrue(inside.contains(bounds), pill.getText() + " at " + bounds + " in " + inside);
                assertEquals(pill.getPreferredSize().width, pill.getWidth());
            }
            assertTrue(list.card.getWidth() <= Math.round(DsHoverCard.MAX_WIDTH * UiTokens.zoom()));
            assertTrue(pills.stream().map(pill -> SwingUtilities.convertRectangle(
                    pill.getParent(), pill.getBounds(), list.card).y).distinct().count() > 1);
        });
    }

    private static int lines(JTextArea text) {
        return text.getHeight() / text.getFontMetrics(text.getFont()).getHeight();
    }

    private static DsHoverCard.Details details() {
        return new DsHoverCard.Details(new Font(Font.DIALOG, Font.PLAIN, 12), "Fix the checkout errors",
                List.of("2h ago"), List.of(new DsPill("Fix", DsPill.Tone.WARNING)));
    }

    private record Scene(DsHoverCard card, JPanel content, JScrollPane scroll, JPanel[] rows) {
    }

    /** Each step is its own event, because Swing reports moved and removed components in a later one. */
    @SafeVarargs
    private static void inWindow(Consumer<Scene>... steps) throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Requires display (Xvfb)");
        JFrame[] frame = new JFrame[1];
        Scene[] scene = new Scene[1];
        try {
            SwingUtilities.invokeAndWait(() -> {
                JPanel content = new JPanel();
                content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
                JPanel[] rows = new JPanel[3];
                for (int i = 0; i < rows.length; i++) {
                    rows[i] = new JPanel();
                    rows[i].setPreferredSize(new Dimension(190, 28));
                    content.add(rows[i]);
                }
                content.add(Box.createVerticalStrut(1000));
                JScrollPane scroll = new JScrollPane(content);
                scroll.setPreferredSize(new Dimension(216, 400));
                frame[0] = new JFrame();
                frame[0].add(scroll, BorderLayout.WEST);
                frame[0].setSize(900, 500);
                frame[0].setVisible(true);
                frame[0].validate();
                scene[0] = new Scene(new DsHoverCard(scroll), content, scroll, rows);
            });
            new Robot().waitForIdle();
            for (Consumer<Scene> step : steps) {
                SwingUtilities.invokeAndWait(() -> step.accept(scene[0]));
            }
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                if (frame[0] != null) {
                    frame[0].dispose();
                }
            });
        }
    }
}
