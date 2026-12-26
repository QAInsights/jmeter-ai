package org.qainsights.jmeter.ai.gui.ds;

import java.awt.Insets;
import javax.swing.BorderFactory;
import javax.swing.JTextArea;
import javax.swing.UIManager;
import javax.swing.text.DefaultCaret;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/** Wrapping helper text that stays borderless when Swing changes look and feel. */
public final class DsDescription extends JTextArea {
    private final int indent;

    public DsDescription(String text) {
        this(text, 0);
    }

    public DsDescription(String text, int indent) {
        super(text);
        this.indent = indent;
        putClientProperty("html.disable", Boolean.TRUE);
        setEditable(false);
        setFocusable(false);
        setLineWrap(true);
        setWrapStyleWord(true);
        setMargin(new Insets(0, 0, 0, 0));
        setBorder(BorderFactory.createEmptyBorder(0, indent, 0, 0));
    }

    @Override public void updateUI() {
        super.updateUI();
        setBorder(BorderFactory.createEmptyBorder(0, indent, 0, 0));
        setOpaque(false);
        setFont(UiTokens.caption(UIManager.getFont("Label.font")));
        setForeground(ThemeColors.secondaryText(ThemeColors.surface()));
        // Keep the scroll position when a long list of descriptions is mounted.
        if (getCaret() instanceof DefaultCaret caret) caret.setUpdatePolicy(DefaultCaret.NEVER_UPDATE);
    }
}
