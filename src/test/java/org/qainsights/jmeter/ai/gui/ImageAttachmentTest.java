package org.qainsights.jmeter.ai.gui;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.service.MultimodalPayloadSupport;
import org.qainsights.jmeter.ai.service.attach.Attachment;
import org.qainsights.jmeter.ai.service.attach.AttachmentRegistry;
import org.qainsights.jmeter.ai.service.attach.ImageAttachmentCodec;
import org.qainsights.jmeter.ai.service.attach.ImageAttachmentCodec.ContentPart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ImageAttachmentTest {

    private static BufferedImage sampleImage() {
        BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.BLUE);
        g.fillRect(0, 0, 16, 16);
        g.dispose();
        return img;
    }

    @Test
    void encodesPngAndParsesInlineImageBlocks() throws Exception {
        byte[] png = ImageAttachmentCodec.toPngBytes(sampleImage());
        assertTrue(png.length > 0);

        AttachmentRegistry registry = new AttachmentRegistry();
        Attachment attachment = registry.registerImage("screen.png", "image/png", png);
        assertTrue(attachment.isImage());
        assertTrue(registry.hasPendingImages());
        assertTrue(attachment.chipLabel().contains("image"));

        String resolved = registry.resolveInlineMarkers("Check this error " + attachment.marker());
        assertTrue(ImageAttachmentCodec.containsImageBlocks(resolved));

        List<ContentPart> parts = ImageAttachmentCodec.parseParts(resolved);
        assertEquals(2, parts.size());
        assertFalse(parts.get(0).isImage());
        assertEquals("Check this error", parts.get(0).text());
        assertTrue(parts.get(1).isImage());
        assertEquals("image/png", parts.get(1).mimeType());
        assertEquals(png.length, parts.get(1).decodedBytes().length);
    }

    @Test
    void gatesUnsupportedModelsWithoutUploadingOrPopups() {
        assertFalse(ImageAttachmentCodec.supportsImageInput(null));
        assertFalse(ImageAttachmentCodec.supportsImageInput("free:feather-wand"));
        assertFalse(ImageAttachmentCodec.supportsImageInput("ollama:llama3"));

        AttachmentRegistry registry = new AttachmentRegistry();
        AttachmentBar bar = new AttachmentBar(registry, msg -> { });
        bar.setSelectedModelSupplier(() -> "free:feather-wand");

        bar.addImageAsync(sampleImage());
        assertFalse(registry.hasPendingImages(), "Unsupported model must not register/upload the image");
        assertEquals(0, bar.getChipCount());
        assertTrue(bar.isVisible(), "Inline notice should be visible above the composer");
    }

    @Test
    void buildsMultimodalPayloadsForAnthropicOpenAiAndGemini() throws Exception {
        byte[] png = ImageAttachmentCodec.toPngBytes(sampleImage());
        AttachmentRegistry registry = new AttachmentRegistry();
        Attachment attachment = registry.registerImage("shot.png", "image/png", png);
        String resolved = registry.resolveInlineMarkers("Describe this " + attachment.marker());

        assertNotNull(MultimodalPayloadSupport.toAnthropicUserParam(resolved));
        assertNotNull(MultimodalPayloadSupport.toOpenAiUserParam(resolved));
        var geminiContent = MultimodalPayloadSupport.toGeminiContent("user", resolved);
        assertEquals(2, geminiContent.parts().orElse(List.of()).size());
    }
}
