package org.qainsights.jmeter.ai.service;

import org.apache.jmeter.util.JMeterUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Creating the providers, as the chat panel does when it opens, must not load their client libraries. */
class ProviderStartupTest {

    /** Classes that Java loads only when a client is built. */
    private static final List<String> CLIENTS = List.of(
            "com.anthropic.client.okhttp.AnthropicOkHttpClient",
            "com.openai.client.okhttp.OpenAIOkHttpClient",
            "com.google.genai.HttpApiClient",
            "io.github.ollama4j.tools.ToolRegistry",
            "software.amazon.awssdk.services.bedrockruntime.DefaultBedrockRuntimeClient");

    @Test
    void creatingEveryProviderLoadsNoClientLibrary(@TempDir Path folder) throws Exception {
        File log = folder.resolve("output.txt").toFile();
        Process process = new ProcessBuilder(
                System.getProperty("java.home") + File.separator + "bin" + File.separator + "java",
                "-Djava.awt.headless=true", "-Xlog:class+load=info", "-cp", System.getProperty("java.class.path"),
                CreateProviders.class.getName(), folder.toString())
                .redirectErrorStream(true).redirectOutput(log).start();
        try {
            assertTrue(process.waitFor(60, TimeUnit.SECONDS), "the providers took over a minute to start");
        } finally {
            process.destroyForcibly();
        }
        String output = Files.readString(log.toPath());
        assertEquals(0, process.exitValue(), output);
        assertTrue(output.contains("providers created"), output);
        for (String client : CLIENTS) {
            assertFalse(output.contains(client + " source:"), client + " was loaded before anyone used it");
        }
    }

    /** Runs in a Java process of its own, where no other test has loaded the clients. */
    public static final class CreateProviders {
        public static void main(String[] args) throws Exception {
            // OpenRouter only has a chat client when it has a key.
            JMeterUtils.loadJMeterProperties(Files.createFile(Path.of(args[0], "test.properties")).toString());
            JMeterUtils.setProperty("openrouter.api.key", "test");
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
