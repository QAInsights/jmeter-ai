package org.qainsights.jmeter.ai.gui;

import java.awt.GraphicsEnvironment;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.KeyStroke;

/**
 * The Run-menu entry. {@link AiMenuItem} does the work. JMeter's Plugins Manager looks for this class to
 * tell whether Feather Wand is installed, so keep its name.
 */
class AI extends AbstractAction {

    /** The first shortcut Feather Wand had. It still works, and the menus show the newer one. */
    static final KeyStroke LEGACY_KEY = KeyStroke.getKeyStroke(KeyEvent.VK_V, InputEvent.ALT_DOWN_MASK);

    AI() {
        super(AiMenuItem.OPEN_LABEL);
        putValue(Action.ACTION_COMMAND_KEY, "ai");
        // The headless daemon loads this class too, when it parameterizes a plan, and has no menu key to ask for.
        if (!GraphicsEnvironment.isHeadless()) {
            putValue(Action.ACCELERATOR_KEY, FeatherWandToolbar.toggleKeyStroke());
        }
        putValue(Action.SMALL_ICON, AiMenuItem.getButtonIcon(16));
    }

    @Override public void actionPerformed(ActionEvent event) {
        // AiMenuItem listens to its own clicks.
    }
}
