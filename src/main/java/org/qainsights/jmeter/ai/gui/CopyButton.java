package org.qainsights.jmeter.ai.gui;

import java.awt.Dimension;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.util.function.Supplier;
import javax.swing.Timer;
import org.qainsights.jmeter.ai.gui.theme.MotionTokens;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/** Shared clipboard confirmation for message actions and code headers. */
final class CopyButton extends QuietButton {
    private final Timer reset = new Timer(MotionTokens.COPY_CONFIRMATION_MILLIS, e -> clearFeedback());
    private final boolean code;
    private boolean copied;

    static CopyButton forCode(String code) {
        return new CopyButton(true, () -> code);
    }

    static CopyButton forMessage(Supplier<String> text) {
        return new CopyButton(false, text);
    }

    private CopyButton(boolean code, Supplier<String> text) {
        super("");
        this.code = code;
        compact();
        if (code) {
            setIconTextGap(UiTokens.SPACE_1);
            setFont(UiTokens.caption(getFont()));
        } else {
            iconOnly(UiTokens.MESSAGE_ACTION_SIZE);
        }
        reset.setRepeats(false);
        showFeedback(false);
        addActionListener(e -> {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text.get()), null);
            showFeedback(true);
            reset.restart();
        });
    }

    @Override
    public Dimension getPreferredSize() {
        Dimension size = super.getPreferredSize();
        if (code && !copied) {
            var metrics = getFontMetrics(getFont());
            size.width += metrics.stringWidth("Copied") - metrics.stringWidth("Copy");
        }
        return size;
    }

    boolean isCopied() {
        return copied;
    }

    void clearFeedback() {
        reset.stop();
        if (copied) {
            showFeedback(false);
        }
    }

    private void showFeedback(boolean active) {
        copied = active;
        int size = UiTokens.MESSAGE_ACTION_ICON_SIZE;
        setIcon(active ? ActionIcons.check(size) : ActionIcons.copy(size));
        setForeground(active ? ThemeColors.success() : ThemeColors.secondaryText());
        String action = active ? "Copied" : "Copy";
        if (code) {
            setText(action);
        }
        String tooltip = code ? "Copy code to clipboard" : "Copy this message";
        setToolTipText(active ? "Copied" : tooltip);
        getAccessibleContext().setAccessibleName(action + (code ? " code" : " message"));
        if (getParent() != null) {
            // Message actions stay visible for the whole confirmation.
            getParent().repaint();
        }
    }
}
