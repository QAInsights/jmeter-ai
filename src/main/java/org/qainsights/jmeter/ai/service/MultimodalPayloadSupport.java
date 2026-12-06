package org.qainsights.jmeter.ai.service;

import java.util.ArrayList;
import java.util.List;

import com.anthropic.models.messages.Base64ImageSource;
import com.anthropic.models.messages.ContentBlockParam;
import com.anthropic.models.messages.ImageBlockParam;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.MessageParam;
import com.anthropic.models.messages.TextBlockParam;
import com.google.genai.types.Content;
import com.google.genai.types.Part;
import com.openai.models.chat.completions.ChatCompletionContentPart;
import com.openai.models.chat.completions.ChatCompletionContentPartImage;
import com.openai.models.chat.completions.ChatCompletionContentPartText;
import com.openai.models.chat.completions.ChatCompletionCreateParams;
import com.openai.models.chat.completions.ChatCompletionMessageParam;
import com.openai.models.chat.completions.ChatCompletionUserMessageParam;
import com.openai.models.responses.EasyInputMessage;
import com.openai.models.responses.ResponseInputContent;
import com.openai.models.responses.ResponseInputImage;
import com.openai.models.responses.ResponseInputItem;
import com.openai.models.responses.ResponseInputText;
import org.qainsights.jmeter.ai.service.attach.ImageAttachmentCodec;
import org.qainsights.jmeter.ai.service.attach.ImageAttachmentCodec.ContentPart;

/**
 * Converts user messages containing inline {@code <fw-image>} blocks into native
 * multimodal content parts for Anthropic Claude, OpenAI-compatible SDKs (OpenAI,
 * OpenRouter, Grok, Meta Muse), and Google Gemini. Plain text messages pass
 * straight through unchanged.
 */
public final class MultimodalPayloadSupport {

    private MultimodalPayloadSupport() {
    }

    public static MessageParam toAnthropicUserParam(String message) {
        if (!ImageAttachmentCodec.containsImageBlocks(message)) {
            return MessageParam.builder().role(MessageParam.Role.USER).content(message).build();
        }
        List<ContentBlockParam> blocks = toAnthropicBlocks(message);
        return blocks.isEmpty()
                ? MessageParam.builder().role(MessageParam.Role.USER).content(message).build()
                : MessageParam.builder().role(MessageParam.Role.USER).contentOfBlockParams(blocks).build();
    }

    public static ResponseInputItem toResponsesUserItem(String message) {
        if (!ImageAttachmentCodec.containsImageBlocks(message)) {
            return ResponseInputItem.ofEasyInputMessage(EasyInputMessage.builder()
                    .role(EasyInputMessage.Role.USER)
                    .content(message)
                    .build());
        }
        List<ResponseInputContent> parts = new ArrayList<>();
        for (ContentPart part : ImageAttachmentCodec.parseParts(message)) {
            if (part.isImage()) {
                String dataUrl = "data:" + part.mimeType() + ";base64," + part.base64();
                parts.add(ResponseInputContent.ofInputImage(ResponseInputImage.builder()
                        .detail(ResponseInputImage.Detail.AUTO)
                        .imageUrl(dataUrl)
                        .build()));
            } else if (part.text() != null && !part.text().isEmpty()) {
                parts.add(ResponseInputContent.ofInputText(ResponseInputText.builder()
                        .text(part.text())
                        .build()));
            }
        }
        if (parts.isEmpty()) {
            return ResponseInputItem.ofEasyInputMessage(EasyInputMessage.builder()
                    .role(EasyInputMessage.Role.USER)
                    .content(message)
                    .build());
        }
        return ResponseInputItem.ofEasyInputMessage(EasyInputMessage.builder()
                .role(EasyInputMessage.Role.USER)
                .contentOfResponseInputMessageContentList(parts)
                .build());
    }

    public static ChatCompletionMessageParam toOpenAiUserParam(String message) {
        if (!ImageAttachmentCodec.containsImageBlocks(message)) {
            return ChatCompletionMessageParam.ofUser(
                    ChatCompletionUserMessageParam.builder().content(message).build());
        }
        List<ChatCompletionContentPart> parts = toOpenAiParts(message);
        return parts.isEmpty()
                ? ChatCompletionMessageParam.ofUser(
                        ChatCompletionUserMessageParam.builder().content(message).build())
                : ChatCompletionMessageParam.ofUser(
                        ChatCompletionUserMessageParam.builder().contentOfArrayOfContentParts(parts).build());
    }

    public static void addAnthropicUserMessage(MessageCreateParams.Builder builder, String message) {
        if (!ImageAttachmentCodec.containsImageBlocks(message)) {
            builder.addUserMessage(message);
            return;
        }
        List<ContentBlockParam> blocks = toAnthropicBlocks(message);
        if (blocks.isEmpty()) {
            builder.addUserMessage(message);
        } else {
            builder.addUserMessageOfBlockParams(blocks);
        }
    }

    public static void addOpenAiUserMessage(ChatCompletionCreateParams.Builder builder, String message) {
        if (!ImageAttachmentCodec.containsImageBlocks(message)) {
            builder.addUserMessage(message);
            return;
        }
        List<ChatCompletionContentPart> parts = toOpenAiParts(message);
        if (parts.isEmpty()) {
            builder.addUserMessage(message);
        } else {
            builder.addUserMessageOfArrayOfContentParts(parts);
        }
    }

    private static List<ContentBlockParam> toAnthropicBlocks(String message) {
        List<ContentBlockParam> blocks = new ArrayList<>();
        for (ContentPart part : ImageAttachmentCodec.parseParts(message)) {
            if (part.isImage()) {
                Base64ImageSource source = Base64ImageSource.builder()
                        .mediaType(anthropicMediaType(part.mimeType()))
                        .data(part.base64())
                        .build();
                blocks.add(ContentBlockParam.ofImage(ImageBlockParam.builder().source(source).build()));
            } else if (part.text() != null && !part.text().isEmpty()) {
                blocks.add(ContentBlockParam.ofText(TextBlockParam.builder().text(part.text()).build()));
            }
        }
        return blocks;
    }

    private static List<ChatCompletionContentPart> toOpenAiParts(String message) {
        List<ChatCompletionContentPart> parts = new ArrayList<>();
        for (ContentPart part : ImageAttachmentCodec.parseParts(message)) {
            if (part.isImage()) {
                String dataUrl = "data:" + part.mimeType() + ";base64," + part.base64();
                ChatCompletionContentPartImage.ImageUrl imageUrl = ChatCompletionContentPartImage.ImageUrl.builder()
                        .url(dataUrl)
                        .build();
                parts.add(ChatCompletionContentPart.ofImageUrl(
                        ChatCompletionContentPartImage.builder().imageUrl(imageUrl).build()));
            } else if (part.text() != null && !part.text().isEmpty()) {
                parts.add(ChatCompletionContentPart.ofText(
                        ChatCompletionContentPartText.builder().text(part.text()).build()));
            }
        }
        return parts;
    }

    public static Content toGeminiContent(String role, String message) {
        if (!"user".equals(role) || !ImageAttachmentCodec.containsImageBlocks(message)) {
            return Content.builder()
                    .role(role)
                    .parts(List.of(Part.builder().text(message).build()))
                    .build();
        }
        List<Part> parts = new ArrayList<>();
        for (ContentPart part : ImageAttachmentCodec.parseParts(message)) {
            if (part.isImage()) {
                parts.add(Part.fromBytes(part.decodedBytes(), part.mimeType()));
            } else if (part.text() != null && !part.text().isEmpty()) {
                parts.add(Part.fromText(part.text()));
            }
        }
        if (parts.isEmpty()) {
            parts.add(Part.builder().text(message).build());
        }
        return Content.builder().role(role).parts(parts).build();
    }

    private static Base64ImageSource.MediaType anthropicMediaType(String mimeType) {
        if ("image/jpeg".equalsIgnoreCase(mimeType)) {
            return Base64ImageSource.MediaType.IMAGE_JPEG;
        }
        if ("image/webp".equalsIgnoreCase(mimeType)) {
            return Base64ImageSource.MediaType.IMAGE_WEBP;
        }
        if ("image/gif".equalsIgnoreCase(mimeType)) {
            return Base64ImageSource.MediaType.IMAGE_GIF;
        }
        return Base64ImageSource.MediaType.IMAGE_PNG;
    }
}
