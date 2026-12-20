package org.qainsights.jmeter.ai.gui;

import org.qainsights.jmeter.ai.service.apiimport.ApiSourceParser;
import org.qainsights.jmeter.ai.service.apiimport.HarParser;
import java.awt.Cursor;
import java.awt.BorderLayout;
import java.awt.Font;
import java.awt.Image;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.Timer;

import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.service.attach.Attachment;
import org.qainsights.jmeter.ai.service.attach.AttachmentRegistry;
import org.qainsights.jmeter.ai.service.attach.FileContentPreparer;
import org.qainsights.jmeter.ai.service.attach.ImageAttachmentCodec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Horizontal strip of pending-attachment chips shown above the message field.
 * Each chip shows the file name, size and processing mode; clicking a chip
 * cycles smart/raw (re-preparing the content), the × removes it. On send,
 * {@link #consumeMarkers()} hands the {@code [file:<id>]} markers to the
 * message and clears the strip. Hidden while empty.
 */
class AttachmentBar extends JPanel {

    /** Files larger than this are rejected (they're for the smart digests anyway). */
    static final long MAX_FILE_BYTES = 10L * 1024 * 1024;

    /** HAR recordings are mostly response bodies, which are stripped on attach, so they get a higher limit. */
    static final long MAX_HAR_BYTES = 50L * 1024 * 1024;

    private static final Logger log = LoggerFactory.getLogger(AttachmentBar.class);

    private final AttachmentRegistry registry;
    private final Consumer<String> systemMessage;
    private final List<JPanel> chips = new ArrayList<>();
    private final JLabel inlineNotice = new JLabel();
    private final Timer noticeTimer;
    private Runnable onAttachmentsChanged = () -> { };
    private Supplier<String> selectedModelSupplier = () -> null;

    AttachmentBar(AttachmentRegistry registry, Consumer<String> systemMessage) {
        super(new WrapLayout());
        this.registry = registry;
        this.systemMessage = systemMessage;
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(0, UiTokens.SPACE_1, 0, UiTokens.SPACE_1));
        inlineNotice.setFont(UiTokens.caption(inlineNotice.getFont()));
        inlineNotice.setForeground(ThemeColors.warning());
        inlineNotice.setVisible(false);
        noticeTimer = new Timer(4500, e -> clearInlineNotice());
        noticeTimer.setRepeats(false);
        add(inlineNotice);
        setVisible(false);
    }

    void setChangeListener(Runnable listener) {
        onAttachmentsChanged = listener;
    }

    void setSelectedModelSupplier(Supplier<String> supplier) {
        this.selectedModelSupplier = supplier == null ? () -> null : supplier;
    }

    /** Displays a swift, popup-free inline notice above the composer that auto-clears. */
    void showInlineNotice(String message) {
        inlineNotice.setText(message);
        inlineNotice.setForeground(ThemeColors.warning());
        inlineNotice.setVisible(true);
        setVisible(true);
        revalidate();
        repaint();
        noticeTimer.restart();
    }

    void clearInlineNotice() {
        noticeTimer.stop();
        inlineNotice.setVisible(false);
        inlineNotice.setText("");
        if (chips.isEmpty()) {
            setVisible(false);
        }
        revalidate();
        repaint();
    }

    boolean checkImageSupportedForCurrentModel() {
        String model = selectedModelSupplier.get();
        if (ImageAttachmentCodec.supportsImageInput(model)) {
            return true;
        }
        String label = (model == null || model.isBlank()) ? "Selected model" : ModelDisplay.parse(model)[0];
        showInlineNotice(label + " doesn't support images. Switch to a vision model (Claude, GPT-4o/5, Gemini).");
        return false;
    }

    /** Attaches an OS-agnostic clipboard image when the active model supports vision. */
    void addImageAsync(Image image) {
        if (!checkImageSupportedForCurrentModel()) {
            return;
        }
        if (!registry.canAddMore()) {
            showInlineNotice("Attachment limit reached (" + AttachmentRegistry.maxCount() + " per message).");
            return;
        }
        new javax.swing.SwingWorker<Attachment, Void>() {
            @Override
            protected Attachment doInBackground() throws Exception {
                byte[] pngBytes = ImageAttachmentCodec.toPngBytes(image);
                return registry.registerImage(null, "image/png", pngBytes);
            }

            @Override
            protected void done() {
                try {
                    clearInlineNotice();
                    addChip(get());
                } catch (java.util.concurrent.ExecutionException e) {
                    Throwable cause = e.getCause() == null ? e : e.getCause();
                    showInlineNotice("Couldn't attach image: " + cause.getMessage());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }.execute();
    }

    /**
     * Attaches a file from disk: reads it, registers it in the given mode
     * (property default), and adds a chip. Failures are reported via the
     * system-message consumer instead of throwing. Synchronous - for tests;
     * UI paths use {@link #addFileAsync} so the EDT never blocks on I/O.
     *
     * @return the created attachment, or null when rejected
     */
    Attachment addFile(File file) {
        if (!validate(file)) {
            return null;
        }
        try {
            String content = readCapped(file);
            Attachment attachment = registry.register(file.getName(), content, null);
            addChip(attachment);
            return attachment;
        } catch (Exception e) {
            log.warn("Failed to attach {}", file, e);
            systemMessage.accept("Couldn't read " + file.getName() + " as text (" + e.getMessage() + ").");
            return null;
        }
    }

    /**
     * EDT-safe variant of {@link #addFile}: cheap rejections (missing file,
     * oversize, cap) are reported synchronously; the actual read and register
     * happen on a background thread, with the chip added back on the EDT.
     */
    void addFileAsync(File file) {
        if (file != null && ImageAttachmentCodec.isImageFileName(file.getName())) {
            addImageFileAsync(file);
            return;
        }
        if (!validate(file)) {
            return;
        }
        new javax.swing.SwingWorker<Attachment, Void>() {
            @Override
            protected Attachment doInBackground() throws Exception {
                String content = readCapped(file);
                return registry.register(file.getName(), content, null);
            }

            @Override
            protected void done() {
                try {
                    addChip(get());
                } catch (java.util.concurrent.ExecutionException e) {
                    log.warn("Failed to attach {}", file, e.getCause());
                    Throwable cause = e.getCause() == null ? e : e.getCause();
                    systemMessage.accept("Couldn't read " + file.getName() + " as text ("
                            + cause.getMessage() + ").");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }.execute();
    }

    private void addImageFileAsync(File file) {
        if (!checkImageSupportedForCurrentModel()) {
            return;
        }
        if (!file.isFile()) {
            showInlineNotice("Couldn't read that image file.");
            return;
        }
        if (file.length() > ImageAttachmentCodec.MAX_IMAGE_BYTES) {
            showInlineNotice(file.getName() + " exceeds the 5 MB image limit.");
            return;
        }
        if (!registry.canAddMore()) {
            showInlineNotice("Attachment limit reached (" + AttachmentRegistry.maxCount() + " per message).");
            return;
        }
        String mime = ImageAttachmentCodec.mimeTypeForFileName(file.getName());
        new javax.swing.SwingWorker<Attachment, Void>() {
            @Override
            protected Attachment doInBackground() throws Exception {
                byte[] bytes = Files.readAllBytes(file.toPath());
                if (bytes.length > ImageAttachmentCodec.MAX_IMAGE_BYTES) {
                    throw new java.io.IOException("image exceeds 5 MB limit");
                }
                return registry.registerImage(file.getName(), mime, bytes);
            }

            @Override
            protected void done() {
                try {
                    clearInlineNotice();
                    addChip(get());
                } catch (java.util.concurrent.ExecutionException e) {
                    Throwable cause = e.getCause() == null ? e : e.getCause();
                    showInlineNotice("Couldn't attach " + file.getName() + ": " + cause.getMessage());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }.execute();
    }

    /**
     * Reads at most {@link #MAX_FILE_BYTES} + 1 bytes and decodes them as
     * strict UTF-8. Reading is capped so a file that grows between the cheap
     * pre-check and the read (TOCTOU) can never balloon memory, and the size
     * is re-verified on the bytes actually read; strict decoding keeps
     * binary files rejected with a friendly message.
     */
    static String readCapped(File file) throws java.io.IOException {
        if (ApiSourceParser.isHarFileName(file.getName())) {
            return readHar(file);
        }
        try (java.io.InputStream in = Files.newInputStream(file.toPath())) {
            byte[] bytes = in.readNBytes((int) MAX_FILE_BYTES + 1);
            if (bytes.length > MAX_FILE_BYTES) {
                throw new java.io.IOException("file exceeds 10 MB (re-verified at read time)");
            }
            try {
                return StandardCharsets.UTF_8.newDecoder()
                        .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                        .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                        .decode(java.nio.ByteBuffer.wrap(bytes))
                        .toString();
            } catch (java.nio.charset.CharacterCodingException e) {
                throw new java.io.IOException("not valid UTF-8 text", e);
            }
        }
    }

    /** Reads a HAR recording without its response bodies, refusing input past {@link #MAX_HAR_BYTES}. */
    private static String readHar(File file) throws java.io.IOException {
        try (java.io.InputStream raw = Files.newInputStream(file.toPath());
             java.io.InputStream in = new java.io.FilterInputStream(raw) {
                 private long read;

                 @Override
                 public int read() throws java.io.IOException {
                     int value = super.read();
                     count(value < 0 ? 0 : 1);
                     return value;
                 }

                 @Override
                 public int read(byte[] buffer, int offset, int length) throws java.io.IOException {
                     int count = super.read(buffer, offset, length);
                     count(Math.max(count, 0));
                     return count;
                 }

                 private void count(int bytes) throws java.io.IOException {
                     read += bytes;
                     if (read > MAX_HAR_BYTES) {
                         throw new java.io.IOException("file exceeds 50 MB (re-verified at read time)");
                     }
                 }
             }) {
            return HarParser.slim(in);
        } catch (com.fasterxml.jackson.core.JacksonException e) {
            throw new java.io.IOException("not a valid HAR (JSON) file", e);
        }
    }

    /** Cheap pre-read checks (no I/O beyond file.length()); reports and returns false on rejection. */
    private boolean validate(File file) {
        if (file == null || !file.isFile()) {
            systemMessage.accept("Couldn't read that file.");
            return false;
        }
        boolean har = ApiSourceParser.isHarFileName(file.getName());
        if (file.length() > (har ? MAX_HAR_BYTES : MAX_FILE_BYTES)) {
            systemMessage.accept(file.getName() + " is larger than " + (har ? "50" : "10")
                    + " MB - attach a smaller " + (har ? "recording" : "excerpt") + " instead.");
            return false;
        }
        if (!registry.canAddMore()) {
            systemMessage.accept("Attachment limit reached (" + AttachmentRegistry.maxCount() + " per message).");
            return false;
        }
        return true;
    }

    /** True when at least one attachment is pending. */
    boolean hasAttachments() {
        return !chips.isEmpty();
    }

    /**
     * Returns the marker string for this message's pending attachments (e.g.
     * {@code " [file:f1] [file:f2]"}), then clears the strip. The registry keeps
     * the prepared content so request-build time can resolve the markers, but
     * previously sent messages' attachments are NOT re-emitted.
     */
    String consumeMarkers() {
        StringBuilder sb = new StringBuilder();
        for (Attachment attachment : registry.consumePending()) {
            sb.append(' ').append(attachment.marker());
        }
        clear();
        return sb.toString();
    }

    /** Removes all chips (attachments stay in the registry unless cleared there). */
    void clear() {
        chips.clear();
        onAttachmentsChanged.run();
        removeAll();
        add(inlineNotice);
        clearInlineNotice();
    }

    void applyTheme() {
        inlineNotice.setForeground(ThemeColors.warning());
        for (JPanel chip : chips) {
            chip.setBackground(ThemeColors.subtleSurface());
            for (java.awt.Component child : chip.getComponents()) {
                if (child instanceof JLabel label) {
                    label.setForeground("×".equals(label.getText())
                            ? ThemeColors.secondaryText()
                            : ThemeColors.foreground());
                }
            }
        }
        repaint();
    }

    /** Number of visible chips (for tests). */
    int getChipCount() {
        return chips.size();
    }

    void addChip(Attachment attachment) {
        JPanel chip = new JPanel(new BorderLayout(UiTokens.SPACE_1, 0)) {
            @Override
            protected void paintComponent(java.awt.Graphics graphics) {
                java.awt.Graphics2D g2 = (java.awt.Graphics2D) graphics.create();
                try {
                    g2.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING,
                            java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
                    int arc = UiTokens.RADIUS_MEDIUM * 2;
                    g2.setColor(getBackground());
                    g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
                    g2.setColor(ThemeColors.separator());
                    g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
                } finally {
                    g2.dispose();
                }
                super.paintComponent(graphics);
            }
        };
        chip.setOpaque(false);
        chip.setBackground(ThemeColors.subtleSurface());
        chip.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_1, UiTokens.SPACE_2, UiTokens.SPACE_1, UiTokens.SPACE_2));

        // File names come from disk - never render them as HTML.
        JLabel label = LabelUtils.plain(attachment.chipLabel(), AttachIcons.document(12), JLabel.LEFT);
        label.setFont(UiTokens.caption(label.getFont()));
        if (attachment.isImage()) {
            label.setToolTipText("Attached image");
        } else {
            label.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            label.setToolTipText("Click to switch smart/raw processing");
            label.addMouseListener(new java.awt.event.MouseAdapter() {
                @Override
                public void mouseClicked(java.awt.event.MouseEvent e) {
                    attachment.setMode(attachment.getMode() == FileContentPreparer.Mode.SMART
                            ? FileContentPreparer.Mode.RAW : FileContentPreparer.Mode.SMART);
                    label.setText(attachment.chipLabel());
                }
            });
        }
        chip.add(label, BorderLayout.CENTER);

        JLabel remove = new JLabel("×");
        remove.setFont(remove.getFont().deriveFont(Font.BOLD, 12f));
        remove.setForeground(ThemeColors.secondaryText());
        remove.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        remove.setToolTipText("Remove attachment");
        remove.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                registry.remove(attachment.getId());
                chips.remove(chip);
                onAttachmentsChanged.run();
                remove(chip);
                if (chips.isEmpty()) {
                    setVisible(false);
                }
                revalidate();
                repaint();
            }
        });
        chip.add(remove, BorderLayout.EAST);

        chips.add(chip);
        onAttachmentsChanged.run();
        add(chip);
        setVisible(true);
        revalidate();
        repaint();
    }
}
