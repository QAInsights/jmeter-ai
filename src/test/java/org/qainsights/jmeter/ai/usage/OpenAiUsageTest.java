package org.qainsights.jmeter.ai.usage;

import java.lang.reflect.Field;
import java.util.List;

import com.openai.models.completions.CompletionUsage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OpenAiUsageTest {

    @BeforeEach
    void clearUsageHistory() throws Exception {
        Field field = OpenAiUsage.class.getDeclaredField("usageHistory");
        field.setAccessible(true);
        ((List<?>) field.get(OpenAiUsage.getInstance())).clear();
    }

    @Test
    void streamingUsageChunkAppearsInUsageSummary() {
        CompletionUsage usage = CompletionUsage.builder()
                .promptTokens(1000)
                .completionTokens(100)
                .totalTokens(1100)
                .build();

        OpenAiUsage.getInstance().recordUsage(usage, "openai:gpt-4o");

        String summary = OpenAiUsage.getInstance().getUsageSummary();
        assertFalse(summary.startsWith("No OpenAI usage data available"), summary);
        assertTrue(summary.contains("**Model**: gpt-4o"), summary);
        assertTrue(summary.contains("**Input Tokens**: 1000"), summary);
        assertTrue(summary.contains("**Output Tokens**: 100"), summary);
        assertTrue(summary.contains("**Total Tokens**: 1100"), summary);
    }
}
