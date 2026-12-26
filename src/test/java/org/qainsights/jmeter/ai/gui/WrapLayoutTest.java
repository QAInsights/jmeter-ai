package org.qainsights.jmeter.ai.gui;

import java.awt.Dimension;
import java.awt.FlowLayout;

import javax.swing.BorderFactory;
import javax.swing.JPanel;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WrapLayoutTest {

    @Test
    void viewportCanShrinkAfterWideLayoutAndExpandAfterWrapping() {
        JPanel row = new JPanel(WrapLayout.forViewport());
        for (int i = 0; i < 3; i++) {
            JPanel option = new JPanel();
            option.setMinimumSize(new Dimension(90, 24));
            option.setPreferredSize(option.getMinimumSize());
            row.add(option);
        }
        row.setSize(300, 24);
        row.doLayout();
        assertEquals(90, row.getPreferredSize().width);

        row.setSize(200, 60);
        row.doLayout();
        assertTrue(row.getComponent(2).getY() >= 24);
        assertTrue(row.getPreferredSize().height >= 48);

        row.setSize(300, 24);
        row.doLayout();
        assertEquals(24, row.getPreferredSize().height);
        assertEquals(0, row.getComponent(2).getY());
    }

    @Test
    void capsOversizedComponentAtContainerContentWidth() {
        JPanel container = new JPanel(new WrapLayout(FlowLayout.LEFT, 2, 2));
        container.setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 8));
        JPanel pill = new JPanel();
        pill.setPreferredSize(new Dimension(240, 30));
        container.add(pill);
        container.setSize(100, 50);

        container.doLayout();

        int contentWidth = container.getWidth() - container.getInsets().left - container.getInsets().right;
        assertTrue(pill.getWidth() <= contentWidth);
    }
}
