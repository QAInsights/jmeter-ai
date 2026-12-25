package org.qainsights.jmeter.ai.gui;

import java.awt.Dimension;
import java.awt.Font;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.util.function.Supplier;
import javax.swing.Timer;
import org.qainsights.jmeter.ai.gui.theme.MotionTokens;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/** Shared clipboard confirmation for message actions, code headers, and inspector blocks. */
final class CopyButton extends QuietButton {
    private final Timer reset = new Timer(MotionTokens.COPY_CONFIRMATION_MILLIS, e -> clearFeedback());
    private final Supplier<String> textSupplier;
    private final String idleLabel;
    private final String idleTooltip;
    private final String idleAccessibleName;
    private final String copiedAccessibleName;
    private final int iconSize;
    private final boolean showLabel;
    private boolean copied;

    static CopyButton forCode(String code) {
        return new CopyButton(
                true, "Copy", "Copy code to clipboard", "Copy code", "Copied code",
                UiTokens.MESSAGE_ACTION_ICON_SIZE, 0, () -> code);
    }

    static CopyButton forMessage(Supplier<String> text) {
        return new CopyButton(
                false, "", "Copy this message", "Copy message", "Copied message",
                UiTokens.MESSAGE_ACTION_ICON_SIZE, UiTokens.MESSAGE_ACTION_SIZE, text);
    }

    static CopyButton compactIcon(
            int buttonSize, int iconSize, String tooltip, String accessibleName, Supplier<String> text) {
        return new CopyButton(false, "", tooltip, accessibleName, "Copied", iconSize, buttonSize, text);
    }

    static CopyButton compactLabeled(String label, String tooltip, Supplier<String> text) {
        return new CopyButton(true, label, tooltip, label, "Copied", 12, 0, text);
    }

    private CopyButton(
            boolean showLabel,
            String idleLabel,
            String idleTooltip,
            String idleAccessibleName,
            String copiedAccessibleName,
            int iconSize,
            int buttonSize,
            Supplier<String> text) {
        super("");
        this.showLabel = showLabel;
        this.idleLabel = idleLabel == null ? "" : idleLabel;
        this.idleTooltip = idleTooltip == null ? "Copy" : idleTooltip;
        this.idleAccessibleName = idleAccessibleName == null ? "Copy" : idleAccessibleName;
        this.copiedAccessibleName = copiedAccessibleName == null ? "Copied" : copiedAccessibleName;
        this.iconSize = iconSize;
        this.textSupplier = text;
        compact();
        if (showLabel) {
            setIconTextGap(UiTokens.SPACE_1);
            setFont(UiTokens.caption(getFont()));
        } else {
            iconOnly(buttonSize);
        }
        reset.setRepeats(false);
        showFeedback(false);
        addActionListener(e -> triggerCopy());
    }

    /** Copies non-blank text to the system clipboard and displays the confirmation tick. */
    boolean triggerCopy() {
        String value = textSupplier == null ? null : textSupplier.get();
        if (value == null || value.isBlank()) {
            return false;
        }
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(value), null);
        showFeedback(true);
        reset.restart();
        return true;
    }

    void applyFont(Font base) {
        if (showLabel) {
            setFont(UiTokens.caption(base));
        }
        showFeedback(copied);
    }

    @Override
    public Dimension getPreferredSize() {
        Dimension size = super.getPreferredSize();
        if (showLabel && !copied) {
            var metrics = getFontMetrics(getFont());
            int extra = metrics.stringWidth("Copied") - metrics.stringWidth(idleLabel);
            if (extra > 0) {
                size.width += extra;
            }
        }
        return size;
    }

    @Override
    public void updateUI() {
        super.updateUI();
        if (idleLabel != null) {
            showFeedback(copied);
        }
    }

    @Override
    public void removeNotify() {
        reset.stop();
        super.removeNotify();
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
        setIcon(active ? ActionIcons.check(iconSize) : ActionIcons.copy(iconSize));
        setForeground(active ? ThemeColors.success() : ThemeColors.secondaryText());
        if (showLabel) {
            setText(active ? "Copied" : idleLabel);
        }
        setToolTipText(active ? "Copied" : idleTooltip);
        getAccessibleContext().setAccessibleName(active ? copiedAccessibleName : idleAccessibleName);
        if (getParent() != null) {
            // Message actions stay visible for the whole confirmation.
            getParent().repaint();
        }
    }
}
