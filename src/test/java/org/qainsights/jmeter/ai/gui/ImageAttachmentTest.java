package org.qainsights.jmeter.ai.gui;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.net.http.HttpRequest;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.qainsights.jmeter.ai.service.MultimodalPayloadSupport;
import org.qainsights.jmeter.ai.service.ProviderConnectionTester;
import org.qainsights.jmeter.ai.service.ProviderSetupOption;
import org.qainsights.jmeter.ai.service.attach.Attachment;
import org.qainsights.jmeter.ai.service.attach.AttachmentRegistry;
import org.qainsights.jmeter.ai.service.attach.ImageAttachmentCodec;
import org.qainsights.jmeter.ai.service.attach.ImageAttachmentCodec.ContentPart;
import org.qainsights.jmeter.ai.service.session.ConversationSession;
import org.qainsights.jmeter.ai.service.session.ConversationStore;
import org.qainsights.jmeter.ai.utils.GatewayConfig;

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
        assertNotNull(MultimodalPayloadSupport.toResponsesUserItem(resolved));
        var geminiContent = MultimodalPayloadSupport.toGeminiContent("user", resolved);
        assertEquals(2, geminiContent.parts().orElse(List.of()).size());
    }

    @Test
    void savedChatRoundTripPreservesAttachedImages(@TempDir Path tempDir) throws Exception {
        byte[] png = ImageAttachmentCodec.toPngBytes(sampleImage());
        AttachmentRegistry original = new AttachmentRegistry();
        Attachment img = original.registerImage("err.png", "image/png", png);

        ConversationSession session = ConversationSession.fromHistory(
                "s-img", 100L, "openai:gpt-4o",
                List.of("See error " + img.marker(), "Looks like 500"),
                List.of(100L, 200L),
                original.all());
        ConversationStore store = new ConversationStore(tempDir);
        store.save(session);

        ConversationSession loaded = store.load("s-img").orElseThrow();
        assertEquals(1, loaded.attachments().size());
        assertTrue(loaded.attachments().get(0).image());
        assertEquals("image/png", loaded.attachments().get(0).mimeType());

        AttachmentRegistry restored = new AttachmentRegistry();
        var snap = loaded.attachments().get(0);
        restored.restoreImage(snap.id(), snap.fileName(), snap.mimeType(), snap.content());
        assertFalse(restored.hasPendingImages(), "Restored images must not be pending");

        String resolved = restored.resolveInlineMarkers("See error " + img.marker(), true);
        List<ContentPart> parts = ImageAttachmentCodec.parseParts(resolved);
        assertEquals(2, parts.size());
        assertTrue(parts.get(1).isImage());
        assertEquals(png.length, parts.get(1).decodedBytes().length);
    }

    @Test
    void textOnlyFollowUpOmitsEarlierImagesAndRedactsLogs() throws Exception {
        byte[] png = ImageAttachmentCodec.toPngBytes(sampleImage());
        AttachmentRegistry registry = new AttachmentRegistry();
        Attachment img = registry.registerImage("shot.png", "image/png", png);

        String omitted = registry.resolveInlineMarkers("Explain " + img.marker(), false);
        assertFalse(ImageAttachmentCodec.containsImageBlocks(omitted));
        assertTrue(omitted.contains("[attached image omitted: shot.png]"));

        String withImage = registry.resolveInlineMarkers("Explain " + img.marker(), true);
        String redacted = ImageAttachmentCodec.redactImagesForLog(withImage);
        assertFalse(ImageAttachmentCodec.containsImageBlocks(redacted));
        assertTrue(redacted.contains("[image: shot.png]"));
    }

    @Test
    void openRouterMapsKnownVisionAndRejectsUnknownModels() {
        assertTrue(ImageAttachmentCodec.supportsImageInput("openrouter:openai/gpt-4o"));
        assertFalse(ImageAttachmentCodec.supportsImageInput("openrouter:unknown-vendor/text-only-model"));
    }

    @Test
    void explicitBlankGatewayOverrideResetsToVendorEndpoint() {
        AtomicReference<HttpRequest> captured = new AtomicReference<>();
        ProviderConnectionTester tester = new ProviderConnectionTester(req -> {
            captured.set(req);
            return new ProviderConnectionTester.Response(200, "{\"data\":[]}");
        });
        tester.test(ProviderSetupOption.OPENAI, "sk-test", null, -1, "", "");
        assertNotNull(captured.get());
        assertTrue(captured.get().uri().toString().startsWith(GatewayConfig.OPENAI_DEFAULT_BASE_URL));
    }
}
