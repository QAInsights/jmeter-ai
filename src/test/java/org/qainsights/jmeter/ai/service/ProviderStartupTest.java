package org.qainsights.jmeter.ai.service;

import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Creating the providers, as the chat panel does when it opens, must not load their client libraries. */
class ProviderStartupTest {

    private static final List<String> CLIENTS = List.of(
            "com.anthropic.client.okhttp.AnthropicOkHttpClient",
            "com.openai.client.okhttp.OpenAIOkHttpClient",
            "com.google.genai.Client",
            "io.github.ollama4j.Ollama",
            "software.amazon.awssdk.services.bedrockruntime.DefaultBedrockRuntimeClient");

    @Test
    void creatingEveryProviderLoadsNoClientLibrary() throws Exception {
        Process process = new ProcessBuilder(
                System.getProperty("java.home") + File.separator + "bin" + File.separator + "java",
                "-Djava.awt.headless=true", "-Xlog:class+init=info", "-cp", System.getProperty("java.class.path"),
                CreateProviders.class.getName())
                .redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes());
        assertTrue(process.waitFor(60, TimeUnit.SECONDS));
        assertEquals(0, process.exitValue(), output);
        assertTrue(output.contains("providers created"), output);
        for (String client : CLIENTS) {
            assertTrue(!output.contains("'" + client + "'") && !output.contains(client.replace('.', '/')),
                    client + " was started before anyone used it");
        }
    }

    /** Runs in a Java process of its own, where no other test has loaded the clients. */
    public static final class CreateProviders {
        public static void main(String[] args) {
            new ClaudeService();
            new OpenAiService();
            new OllamaAiService();
            new DeepseekAiService();
            new OpenRouterAiService();
            new BedrockAiService();
            GoogleAiService.forApiKey("test");
            System.out.println("providers created");
        }
    }
}
