package org.qainsights.jmeter.ai.gui;

import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.Timer;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.telemetry.Telemetry;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;

/**
 * Hover-revealed action strip placed beneath each {@link MessageCard}.
 * Keeps the transcript calm at rest while reserving a slim fixed height so
 * hovering never causes layout jump.
 */
final class MessageActionsBar extends JPanel {

    enum Rating { NONE, GOOD, BAD }

    private final QuietButton copyButton;
    private QuietButton editButton;
    private QuietButton savePromptButton;
    private QuietButton retryButton;
    private QuietButton streamStop;
    private QuietButton goodButton;
    private QuietButton badButton;
    private Timer copyResetTimer;

    private Consumer<String> editHandler;
    private Consumer<String> savePromptHandler;
    private Runnable retryHandler;
    private boolean hovered;
    private boolean childFocused;
    private boolean copiedFeedbackActive;
    private Rating rating = Rating.NONE;

    MessageActionsBar(
            MessageCard.Role role,
            Supplier<String> clipboardTextSupplier,
            Supplier<String> editTextSupplier,
            Supplier<String> promptTextSupplier) {
        super(new FlowLayout(
                role == MessageCard.Role.USER ? FlowLayout.RIGHT : FlowLayout.LEFT,
                UiTokens.SPACE_1, 0));
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(UiTokens.SPACE_1, 0, 0, 0));

        copyButton = new QuietButton("").compact().iconOnly(24);
        copyButton.setIcon(ActionIcons.copy(14));
        copyButton.setToolTipText("Copy this message");
        copyButton.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        copyButton.getAccessibleContext().setAccessibleName("Copy message");
        copyButton.addActionListener(e -> copyToClipboard(clipboardTextSupplier.get()));
        attachFocusTracking(copyButton);

        if (role == MessageCard.Role.USER) {
            editButton = new QuietButton("Edit").compact();
            editButton.setToolTipText("Load this prompt back into the message box");
            editButton.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            editButton.setVisible(false);
            editButton.addActionListener(e -> {
                if (editHandler != null) {
                    editHandler.accept(editTextSupplier.get());
                }
            });
            attachFocusTracking(editButton);
            add(editButton);

            savePromptButton = new QuietButton("Save prompt").compact();
            savePromptButton.setToolTipText("Save this message as a reusable prompt");
            savePromptButton.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            savePromptButton.setVisible(false);
            savePromptButton.addActionListener(e -> {
                if (savePromptHandler != null) {
                    savePromptHandler.accept(promptTextSupplier.get());
                }
            });
            attachFocusTracking(savePromptButton);
            add(savePromptButton);
            add(copyButton);
        } else {
            add(copyButton);

            retryButton = new QuietButton("Retry").compact();
            retryButton.setIcon(ActionIcons.regenerate(14));
            retryButton.setIconTextGap(UiTokens.SPACE_1);
            retryButton.setToolTipText("Regenerate the last response");
            retryButton.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            retryButton.setVisible(false);
            retryButton.addActionListener(e -> {
                if (retryHandler != null) {
                    retryHandler.run();
                }
            });
            attachFocusTracking(retryButton);
            add(retryButton);

            goodButton = new QuietButton("").compact().iconOnly(24);
            goodButton.setIcon(ActionIcons.thumbUp(14));
            goodButton.setToolTipText("Good response");
            goodButton.getAccessibleContext().setAccessibleName("Good response");
            goodButton.addActionListener(e -> setRating(Rating.GOOD));
            attachFocusTracking(goodButton);
            add(goodButton);

            badButton = new QuietButton("").compact().iconOnly(24);
            badButton.setIcon(ActionIcons.thumbDown(14));
            badButton.setToolTipText("Bad response");
            badButton.getAccessibleContext().setAccessibleName("Bad response");
            badButton.addActionListener(e -> setRating(Rating.BAD));
            attachFocusTracking(badButton);
            add(badButton);
        }
    }

    private void copyToClipboard(String text) {
        Toolkit.getDefaultToolkit()
                .getSystemClipboard()
                .setContents(new StringSelection(text), null);
        copyButton.setIcon(ActionIcons.check(14));
        copyButton.setForeground(ThemeColors.success());
        copyButton.setToolTipText("Copied");
        copyButton.getAccessibleContext().setAccessibleName("Copied message");
        copiedFeedbackActive = true;
        repaint();
        if (copyResetTimer == null) {
            copyResetTimer = new Timer(2000, ev -> resetCopyFeedback());
            copyResetTimer.setRepeats(false);
        }
        copyResetTimer.restart();
    }

    private void resetCopyFeedback() {
        copyButton.setIcon(ActionIcons.copy(14));
        copyButton.setForeground(ThemeColors.secondaryText());
        copyButton.setToolTipText("Copy this message");
        copyButton.getAccessibleContext().setAccessibleName("Copy message");
        copiedFeedbackActive = false;
        repaint();
    }

    private void setRating(Rating next) {
        if (rating == next) {
            rating = Rating.NONE;
            syncRatingAccessibility();
            applyTheme();
            return;
        }
        rating = next;
        if (next == Rating.GOOD) {
            Telemetry.record(TelemetryFeature.FEEDBACK_GOOD);
        } else if (next == Rating.BAD) {
            Telemetry.record(TelemetryFeature.FEEDBACK_BAD);
        }
        syncRatingAccessibility();
        applyTheme();
    }

    private void syncRatingAccessibility() {
        if (goodButton != null) {
            boolean selected = rating == Rating.GOOD;
            goodButton.setSelected(selected);
            goodButton.getAccessibleContext().setAccessibleName(
                    selected ? "Good response (selected)" : "Good response");
            goodButton.getAccessibleContext().setAccessibleDescription(
                    selected ? "Selected. Activate again to clear rating." : "Rate response as good");
        }
        if (badButton != null) {
            boolean selected = rating == Rating.BAD;
            badButton.setSelected(selected);
            badButton.getAccessibleContext().setAccessibleName(
                    selected ? "Bad response (selected)" : "Bad response");
            badButton.getAccessibleContext().setAccessibleDescription(
                    selected ? "Selected. Activate again to clear rating." : "Rate response as bad");
        }
    }

    private void attachFocusTracking(JButton button) {
        button.addFocusListener(new FocusAdapter() {
            @Override
            public void focusGained(FocusEvent e) {
                childFocused = true;
                repaint();
            }

            @Override
            public void focusLost(FocusEvent e) {
                childFocused = false;
                repaint();
            }
        });
    }

    void setHovered(boolean hovered) {
        if (this.hovered != hovered) {
            this.hovered = hovered;
            repaint();
        }
    }

    boolean isActionsVisible() {
        return streamStop != null || hovered || childFocused || copiedFeedbackActive || rating != Rating.NONE;
    }

    void setStreamStop(Runnable stop) {
        if (streamStop != null) {
            remove(streamStop);
            streamStop = null;
        }
        if (stop != null) {
            streamStop = new QuietButton("Stop").compact();
            streamStop.setToolTipText("Stop this response");
            streamStop.getAccessibleContext().setAccessibleName("Stop this response");
            streamStop.setFont(copyButton.getFont());
            streamStop.addActionListener(event -> stop.run());
            add(streamStop, 0);
        }
        revalidate();
        repaint();
    }

    Rating rating() {
        return rating;
    }

    void setEditHandler(Consumer<String> handler) {
        this.editHandler = handler;
        if (editButton != null) {
            editButton.setVisible(handler != null);
            revalidate();
            repaint();
        }
    }

    void setSavePromptHandler(Consumer<String> handler) {
        this.savePromptHandler = handler;
        if (savePromptButton != null) {
            savePromptButton.setVisible(handler != null);
            revalidate();
            repaint();
        }
    }

    void setRetryHandler(Runnable handler) {
        this.retryHandler = handler;
        if (retryButton != null) {
            retryButton.setVisible(handler != null);
            revalidate();
            repaint();
        }
    }

    void applyFont(Font font) {
        if (font == null) {
            return;
        }
        Font actionFont = UiTokens.caption(font);
        for (JButton action : new JButton[] {savePromptButton, editButton, retryButton, streamStop}) {
            if (action != null) {
                action.setFont(actionFont);
            }
        }
    }

    void applyTheme() {
        java.awt.Color defaultFg = ThemeColors.secondaryText(ThemeColors.canvas());
        copyButton.setForeground(copiedFeedbackActive ? ThemeColors.success() : defaultFg);
        for (JButton action : new JButton[] {retryButton, editButton, savePromptButton, streamStop}) {
            if (action != null) {
                action.setForeground(defaultFg);
            }
        }
        if (goodButton != null) {
            goodButton.setForeground(rating == Rating.GOOD ? ThemeColors.success() : defaultFg);
        }
        if (badButton != null) {
            badButton.setForeground(rating == Rating.BAD ? ThemeColors.error() : defaultFg);
        }
        repaint();
    }

    void stopTimers() {
        if (copyResetTimer != null) {
            copyResetTimer.stop();
        }
        if (copiedFeedbackActive) {
            resetCopyFeedback();
        }
    }

    @Override
    public void paint(Graphics g) {
        if (!isActionsVisible() && editButton != null) {
            // User-message actions stay out of the way until the card is hovered or focused.
            return;
        }
        if (!isActionsVisible() && g instanceof java.awt.Graphics2D g2d) {
            java.awt.Graphics2D muted = (java.awt.Graphics2D) g2d.create();
            try {
                muted.setComposite(java.awt.AlphaComposite.getInstance(
                        java.awt.AlphaComposite.SRC_OVER, 0.80f));
                super.paint(muted);
            } finally {
                muted.dispose();
            }
            return;
        }
        super.paint(g);
    }

    JButton goodButton() {
        return goodButton;
    }

    JButton badButton() {
        return badButton;
    }
}
