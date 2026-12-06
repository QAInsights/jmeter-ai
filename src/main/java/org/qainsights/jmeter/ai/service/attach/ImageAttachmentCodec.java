package org.qainsights.jmeter.ai.service.attach;

import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.image.BufferedImage;
import java.awt.image.MultiResolutionImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.imageio.ImageIO;

import org.qainsights.jmeter.ai.service.OpenRouterAiService;
import org.qainsights.jmeter.ai.service.reasoning.ModelCapabilityCatalog;

/**
 * Encodes and parses inline image attachments, converts OS clipboard images
 * (Windows, macOS Retina {@link MultiResolutionImage}, Linux) to PNG bytes,
 * and checks whether a selected model supports multimodal image input.
 */
public final class ImageAttachmentCodec {

    /** Maximum raw image size accepted (5 MB). */
    public static final int MAX_IMAGE_BYTES = 5 * 1024 * 1024;

    private static final Pattern IMAGE_TAG_PATTERN = Pattern.compile(
            "<fw-image\\s+mime=\"([^\"]+)\"\\s+name=\"([^\"]*)\">([A-Za-z0-9+/=\\r\\n]+)</fw-image>");

    public record ContentPart(boolean isImage, String text, String mimeType, String name, String base64) {
        public static ContentPart text(String value) {
            return new ContentPart(false, value, null, null, null);
        }

        public static ContentPart image(String mimeType, String name, String base64) {
            return new ContentPart(true, null, mimeType, name, base64);
        }

        public byte[] decodedBytes() {
            return base64 == null ? new byte[0] : Base64.getDecoder().decode(base64);
        }
    }

    private ImageAttachmentCodec() {
    }

    /**
     * True when the model is marked vision-capable in {@link ModelCapabilityCatalog}
     * and routed to a provider whose wire client sends multimodal image blocks.
     */
    public static boolean supportsImageInput(String prefixedModel) {
        if (prefixedModel == null || prefixedModel.isBlank()) {
            return false;
        }
        if (!isVisionWiredProvider(prefixedModel)) {
            return false;
        }
        String catalogId = prefixedModel.startsWith(OpenRouterAiService.MODEL_PREFIX)
                ? mapOpenRouterToCatalogId(prefixedModel)
                : prefixedModel;
        if (catalogId == null) {
            return false;
        }
        return ModelCapabilityCatalog.getInstance().supportsVision(catalogId);
    }

    static String mapOpenRouterToCatalogId(String openRouterModel) {
        if (openRouterModel == null || !openRouterModel.startsWith(OpenRouterAiService.MODEL_PREFIX)) {
            return null;
        }
        String slug = openRouterModel.substring(OpenRouterAiService.MODEL_PREFIX.length()).trim();
        int variantSep = slug.indexOf(':');
        if (variantSep >= 0) {
            slug = slug.substring(0, variantSep);
        }
        int slash = slug.indexOf('/');
        if (slash <= 0 || slash + 1 >= slug.length()) {
            return null;
        }
        String vendor = slug.substring(0, slash).toLowerCase(Locale.ROOT);
        String model = slug.substring(slash + 1);
        return switch (vendor) {
            case "anthropic" -> model;
            case "openai" -> "openai:" + model;
            case "google" -> "google:" + model;
            case "x-ai" -> "grok:" + model;
            case "deepseek" -> "deepseek:" + model;
            case "meta", "meta-llama" -> "meta:" + model;
            default -> null;
        };
    }

    /** Replaces inline Base64 image payloads with a short placeholder safe for logs. */
    public static String redactImagesForLog(String message) {
        if (!containsImageBlocks(message)) {
            return message;
        }
        return IMAGE_TAG_PATTERN.matcher(message).replaceAll("[image: $2]");
    }

    static boolean isVisionWiredProvider(String prefixedModel) {
        if (!prefixedModel.contains(":")) {
            return true; // Anthropic Claude
        }
        return prefixedModel.startsWith("openai:")
                || prefixedModel.startsWith("google:")
                || prefixedModel.startsWith(OpenRouterAiService.MODEL_PREFIX)
                || prefixedModel.startsWith("grok:")
                || prefixedModel.startsWith("meta:");
    }

    public static String mimeTypeForFileName(String fileName) {
        if (fileName == null) {
            return null;
        }
        String lower = fileName.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".png")) {
            return "image/png";
        }
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) {
            return "image/jpeg";
        }
        if (lower.endsWith(".webp")) {
            return "image/webp";
        }
        if (lower.endsWith(".gif")) {
            return "image/gif";
        }
        return null;
    }

    public static boolean isImageFileName(String fileName) {
        return mimeTypeForFileName(fileName) != null;
    }

    public static String encodeInlineBlock(String mimeType, String name, String base64) {
        String safeName = name == null ? "image.png" : name.replace("\"", "").replace("<", "").replace(">", "");
        String safeMime = mimeType == null ? "image/png" : mimeType.replace("\"", "");
        return "<fw-image mime=\"" + safeMime + "\" name=\"" + safeName + "\">" + base64 + "</fw-image>";
    }

    public static boolean containsImageBlocks(String message) {
        return message != null && message.contains("<fw-image ");
    }

    public static List<ContentPart> parseParts(String message) {
        List<ContentPart> parts = new ArrayList<>();
        if (message == null || message.isEmpty()) {
            return parts;
        }
        Matcher matcher = IMAGE_TAG_PATTERN.matcher(message);
        int cursor = 0;
        while (matcher.find()) {
            if (matcher.start() > cursor) {
                String text = message.substring(cursor, matcher.start()).trim();
                if (!text.isEmpty()) {
                    parts.add(ContentPart.text(text));
                }
            }
            parts.add(ContentPart.image(
                    matcher.group(1),
                    matcher.group(2),
                    matcher.group(3).replaceAll("\\s+", "")));
            cursor = matcher.end();
        }
        if (cursor < message.length()) {
            String tail = message.substring(cursor).trim();
            if (!tail.isEmpty()) {
                parts.add(ContentPart.text(tail));
            }
        }
        return parts;
    }

    /**
     * Converts any AWT {@link Image} (including macOS {@link MultiResolutionImage})
     * into PNG bytes, enforcing {@link #MAX_IMAGE_BYTES}.
     */
    public static byte[] toPngBytes(Image image) throws IOException {
        if (image == null) {
            throw new IOException("Clipboard image is empty");
        }
        Image resolved = unwrapImage(image);
        BufferedImage buffered = toBufferedImage(resolved);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (!ImageIO.write(buffered, "png", out)) {
            throw new IOException("PNG encoder is unavailable");
        }
        byte[] bytes = out.toByteArray();
        if (bytes.length > MAX_IMAGE_BYTES) {
            throw new IOException("Image exceeds 5 MB limit");
        }
        return bytes;
    }

    private static Image unwrapImage(Image image) {
        if (image instanceof MultiResolutionImage multi) {
            List<Image> variants = multi.getResolutionVariants();
            if (variants != null && !variants.isEmpty()) {
                return variants.get(0);
            }
        }
        return image;
    }

    private static BufferedImage toBufferedImage(Image image) throws IOException {
        if (image instanceof BufferedImage buffered) {
            return buffered;
        }
        int width = image.getWidth(null);
        int height = image.getHeight(null);
        if (width <= 0 || height <= 0) {
            throw new IOException("Could not determine clipboard image dimensions");
        }
        BufferedImage copy = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g2 = copy.createGraphics();
        try {
            g2.drawImage(image, 0, 0, null);
        } finally {
            g2.dispose();
        }
        return copy;
    }
}
