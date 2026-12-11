package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.event.InputEvent;
import java.awt.event.MouseWheelEvent;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class HorizontalBlockScrollPaneTest {
    @Test
    void scrollbarHeightIsReservedOnlyWhenNeededAndDoesNotHideContent() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JPanel content = new JPanel();
            content.setPreferredSize(new Dimension(400, 75));
            var block = new HorizontalBlockScrollPane(content);
            block.setBorder(null);

            block.setSize(220, 75);
            int narrowHeight = block.getPreferredSize().height;
            assertEquals(75 + block.getHorizontalScrollBar().getPreferredSize().height, narrowHeight);
            block.setSize(220, narrowHeight);
            block.doLayout();
            assertTrue(block.getHorizontalScrollBar().isVisible());
            assertEquals(75, block.getViewport().getExtentSize().height);

            block.setSize(430, 75);
            block.doLayout();
            assertFalse(block.getHorizontalScrollBar().isVisible());
            assertEquals(75, block.getPreferredSize().height);
        });
    }

    @Test
    void wrappingTextViewGrowsTallerInsteadOfScrollingSideways() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var area = new javax.swing.JTextArea("def token = prev.getResponseDataAsString() =~ /\"token\":\"(.+?)\"/");
            area.setLineWrap(true);
            var block = new HorizontalBlockScrollPane(area);
            block.setBorder(null);
            block.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);

            block.setSize(2000, 40);
            int oneLine = block.getPreferredSize().height;
            block.setSize(120, 40);
            Dimension narrow = block.getPreferredSize();

            assertEquals(0, area.getWidth(), "measuring must not resize the live text area");
            assertEquals(120, narrow.width);
            assertTrue(narrow.height > oneLine, "wrapped code should need more rows");
            block.setSize(narrow);
            block.doLayout();
            assertFalse(block.getHorizontalScrollBar().isVisible());
        });
    }

    @Test
    void regularWheelReachesOuterScrollPaneButShiftWheelStaysHorizontal() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JPanel view = new JPanel();
            view.setPreferredSize(new Dimension(600, 80));
            var block = new HorizontalBlockScrollPane(view);
            JPanel parent = new JPanel(new BorderLayout());
            parent.add(block, BorderLayout.NORTH);
            JScrollPane transcript = new JScrollPane(parent);
            int[] events = {0};
            transcript.addMouseWheelListener(event -> events[0]++);
            block.setSize(220, 100);
            block.doLayout();

            block.dispatchEvent(wheel(block, 0));
            assertEquals(1, events[0]);
            block.dispatchEvent(wheel(block, InputEvent.SHIFT_DOWN_MASK));
            assertEquals(1, events[0]);
            assertTrue(block.getHorizontalScrollBar().getValue() > 0);
        });
    }

    private static MouseWheelEvent wheel(JScrollPane block, int modifiers) {
        return new MouseWheelEvent(block, MouseWheelEvent.MOUSE_WHEEL, 0, modifiers,
                5, 5, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, 1);
    }
}
