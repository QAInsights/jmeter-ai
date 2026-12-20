package org.qainsights.jmeter.ai.gui;

import java.awt.Graphics;
import java.awt.Insets;
import javax.swing.Icon;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/** Keeps the leading icon, text and trailing chevron in one keyboard and mouse target. */
final class ComposerMenuButton extends QuietButton {
    private static final Icon CHEVRON = ChevronIcons.down(UiTokens.THINKING_ICON_SIZE);
    private static final int TRAILING = CHEVRON.getIconWidth() + UiTokens.SPACE_1;

    ComposerMenuButton(String label) {
        super(label);
        compact();
        setIconTextGap(UiTokens.SPACE_1);
    }

    @Override
    public Insets getInsets(Insets insets) {
        Insets result = super.getInsets(insets);
        result.right += TRAILING;
        return result;
    }

    @Override
    public Insets getInsets() {
        return getInsets(new Insets(0, 0, 0, 0));
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        CHEVRON.paintIcon(this, graphics, getWidth() - getInsets().right + UiTokens.SPACE_1,
                (getHeight() - CHEVRON.getIconHeight()) / 2);
    }
}
