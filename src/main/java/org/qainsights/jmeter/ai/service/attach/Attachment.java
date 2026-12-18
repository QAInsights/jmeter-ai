package org.qainsights.jmeter.ai.service.attach;

/**
 * One attached file: its identity (id, name, size), the user's chosen
 * processing mode (smart/raw), and the prepared content that gets inlined
 * into prompts. The {@link #marker()} string is what travels inside the user
 * message through conversation history; the prepared content is substituted
 * back in at request-build time via the {@link AttachmentRegistry}.
 */
public final class Attachment {

    private final String id;
    private final String fileName;
    private final String rawContent;
    private final long sizeBytes;
    private final boolean image;
    private final String mimeType;
    private final String base64Data;
    private final org.qainsights.jmeter.ai.service.apiimport.ApiSource apiSource;
    private FileContentPreparer.Mode mode;
    private String preparedContent;

    public Attachment(String id, String fileName, String rawContent, FileContentPreparer.Mode mode) {
        this.id = id;
        this.fileName = fileName == null ? "file" : fileName;
        this.rawContent = rawContent == null ? "" : rawContent;
        this.sizeBytes = this.rawContent.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        this.image = false;
        this.mimeType = null;
        this.base64Data = null;
        this.apiSource = org.qainsights.jmeter.ai.service.apiimport.ApiSourceParser
                .parse(this.fileName, this.rawContent).orElse(null);
        setMode(mode);
    }

    private Attachment(String id, String fileName, String mimeType, String base64Data, long sizeBytes) {
        this.id = id;
        this.fileName = fileName == null ? "pasted-image.png" : fileName;
        this.rawContent = "";
        this.apiSource = null;
        this.sizeBytes = sizeBytes;
        this.image = true;
        this.mimeType = mimeType == null ? "image/png" : mimeType;
        this.base64Data = base64Data == null ? "" : base64Data;
        this.mode = FileContentPreparer.Mode.RAW;
        this.preparedContent = ImageAttachmentCodec.encodeInlineBlock(this.mimeType, this.fileName, this.base64Data);
    }

    public static Attachment image(String id, String fileName, String mimeType, byte[] imageBytes) {
        String encoded = imageBytes == null ? "" : java.util.Base64.getEncoder().encodeToString(imageBytes);
        long size = imageBytes == null ? 0 : imageBytes.length;
        return new Attachment(id, fileName, mimeType, encoded, size);
    }

    public static Attachment imageFromBase64(String id, String fileName, String mimeType, String base64Data) {
        String safeBase64 = base64Data == null ? "" : base64Data;
        long size = 0;
        if (!safeBase64.isEmpty()) {
            try {
                size = java.util.Base64.getDecoder().decode(safeBase64).length;
            } catch (IllegalArgumentException ignored) {
                size = 0;
            }
        }
        return new Attachment(id, fileName, mimeType, safeBase64, size);
    }

    public boolean isImage() {
        return image;
    }

    public String getMimeType() {
        return mimeType;
    }

    public String getBase64Data() {
        return base64Data;
    }

    public String getId() {
        return id;
    }

    public String getFileName() {
        return fileName;
    }

    public long getSizeBytes() {
        return sizeBytes;
    }

    public FileContentPreparer.Mode getMode() {
        return mode;
    }

    /** Switches the processing mode and re-prepares the content. */
    public void setMode(FileContentPreparer.Mode mode) {
        if (image) {
            return;
        }
        this.mode = mode == null ? FileContentPreparer.defaultMode() : mode;
        this.preparedContent = FileContentPreparer.prepare(fileName, rawContent, this.mode,
                this.mode == FileContentPreparer.Mode.RAW ? null : apiSource);
    }

    /** The processed text to inline into a request (already wrapped in {@code <attached>}). */
    public String getPreparedContent() {
        return preparedContent;
    }

    /** The original file content (preparation re-runs from this on mode change or restore). */
    public String getRawContent() {
        return rawContent;
    }

    /** The marker referencing this attachment inside a message string. */
    public String marker() {
        return "[file:" + id + "]";
    }

    /** Human-readable chip label: name + size + mode. */
    public String chipLabel() {
        boolean har = apiSource != null
                && apiSource.kind() == org.qainsights.jmeter.ai.service.apiimport.ApiSource.Kind.HAR;
        return fileName + " · " + formatSize(sizeBytes) + (har ? " without responses" : "") + " · " + modeLabel()
                + (apiSource == null ? "" : " · " + apiSource.chipLabel());
    }

    /** The requests read from this file when it is an OpenAPI/Swagger document or HAR recording, else null. */
    public org.qainsights.jmeter.ai.service.apiimport.ApiSource getApiSource() {
        return apiSource;
    }

    private String modeLabel() {
        if (image) {
            return "image";
        }
        return mode == FileContentPreparer.Mode.RAW ? "raw" : "smart";
    }

    static String formatSize(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        if (bytes < 1024 * 1024) {
            return String.format(java.util.Locale.ROOT, "%.1f KB", bytes / 1024.0);
        }
        return String.format(java.util.Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0));
    }
}
