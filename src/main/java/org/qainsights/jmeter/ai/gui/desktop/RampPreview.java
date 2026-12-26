package org.qainsights.jmeter.ai.gui.desktop;

import java.awt.*;
import java.awt.geom.Path2D;
import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.JTextComponent;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;

import static org.qainsights.jmeter.ai.gui.theme.UiTokens.*;

/** JMeter expressions remain editable. Only preview literal thread and ramp values. */
final class RampPreview extends JPanel implements DocumentListener {
    private final JTextComponent users;
    private final JTextComponent seconds;

    RampPreview(JTextComponent users, JTextComponent seconds, Appearance style) {
        this.users = users;
        this.seconds = seconds;
        setPreferredSize(new Dimension(style.scale(WELCOME_MIN_WIDTH), style.scale(WELCOME_MIN_HEIGHT)));
        setBorder(BorderFactory.createTitledBorder("Ramp-up"));
        users.getDocument().addDocumentListener(this);
        seconds.getDocument().addDocumentListener(this);
        update();
    }

    void detach() {
        users.getDocument().removeDocumentListener(this);
        seconds.getDocument().removeDocumentListener(this);
    }

    @Override public void insertUpdate(DocumentEvent event) { update(); }
    @Override public void removeUpdate(DocumentEvent event) { update(); }
    @Override public void changedUpdate(DocumentEvent event) { update(); }

    private void update() {
        boolean valid;
        try {
            valid = Integer.parseInt(users.getText().strip()) > 0 && Integer.parseInt(seconds.getText().strip()) >= 0;
        } catch (NumberFormatException expression) {
            valid = false;
        }
        setVisible(valid);
        getAccessibleContext().setAccessibleName(users.getText() + " users over " + seconds.getText() + " seconds");
        repaint();
    }

    @Override protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int left = SPACE_4;
            int right = getWidth() - left;
            int top = getFontMetrics(getFont()).getHeight() * 4;
            int bottom = Math.min(getHeight() - CONTROL_HEIGHT, top + getWidth() / 2);
            if (bottom <= top) return;
            g.setFont(heading(getFont()));
            g.setColor(ThemeColors.foreground());
            g.drawString(users.getText() + " users", left, top - SPACE_4);
            g.setFont(caption(getFont()));
            String duration = seconds.getText() + " s";
            g.drawString(duration, right - g.getFontMetrics().stringWidth(duration), bottom + SPACE_5);
            g.drawString("0", left, bottom + SPACE_5);
            g.setColor(ThemeColors.separator());
            for (int i = 0; i <= 4; i++) {
                int y = bottom - (bottom - top) * i / 4;
                g.drawLine(left, y, right, y);
            }
            var line = new Path2D.Float();
            line.moveTo(left, bottom);
            int count = Integer.parseInt(users.getText().strip());
            int steps = Integer.parseInt(seconds.getText().strip()) == 0 ? 1 : Math.min(count, right - left);
            for (int i = 0; i < steps; i++) {
                int y = bottom - (bottom - top) * (i + 1) / steps;
                line.lineTo(left + (right - left) * i / steps, y);
                line.lineTo(left + (right - left) * (i + 1) / steps, y);
            }
            g.setColor(ThemeColors.accent());
            g.setStroke(new BasicStroke(2f));
            g.draw(line);
        } finally {
            g.dispose();
        }
    }
}
