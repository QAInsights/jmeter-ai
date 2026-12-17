package org.qainsights.jmeter.ai.service.apiimport;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/** Recognizes an attached OpenAPI/Swagger document (JSON or YAML) or HAR recording and reads its requests. */
public final class ApiSourceParser {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final int SNIFF_CHARS = 4096;
    private static final Pattern YAML_SPEC = Pattern.compile("(?m)^\\s*[\"']?(openapi|swagger)[\"']?\\s*:");
    private static final Pattern JSON_SPEC = Pattern.compile("\"(openapi|swagger)\"\\s*:");
    private static final Pattern JSON_HAR = Pattern.compile("\"log\"\\s*:");

    private ApiSourceParser() {
    }

    /** True for file names that are HAR recordings and so get the larger attach limit. */
    public static boolean isHarFileName(String fileName) {
        return fileName != null && fileName.toLowerCase(Locale.ROOT).endsWith(".har");
    }

    /**
     * Reads {@code content} as an API description or HAR recording.
     *
     * @return the requests found, or empty when the file is something else or cannot be parsed
     */
    public static Optional<ApiSource> parse(String fileName, String content) {
        if (content == null || content.isBlank()) {
            return Optional.empty();
        }
        String head = content.substring(0, Math.min(content.length(), SNIFF_CHARS));
        boolean json = head.stripLeading().startsWith("{");
        String lower = fileName == null ? "" : fileName.toLowerCase(Locale.ROOT);
        try {
            if (json) {
                boolean har = lower.endsWith(".har") || JSON_HAR.matcher(head).find();
                if (!har && !JSON_SPEC.matcher(content).find()) {
                    return Optional.empty();
                }
                return fromTree(MAPPER.readTree(content));
            }
            if (!YAML_SPEC.matcher(content).find()) {
                return Optional.empty();
            }
            LoaderOptions options = new LoaderOptions();
            options.setCodePointLimit(Integer.MAX_VALUE);
            options.setMaxAliasesForCollections(200);
            Object loaded = new Yaml(new SafeConstructor(options)).load(content);
            return fromTree(MAPPER.valueToTree(loaded));
        } catch (Exception | StackOverflowError e) {
            return Optional.empty();
        }
    }

    private static Optional<ApiSource> fromTree(JsonNode root) {
        if (OpenApiParser.looksLikeSpec(root)) {
            return Optional.of(OpenApiParser.parse(root));
        }
        if (HarParser.looksLikeHar(root)) {
            return Optional.of(HarParser.parse(root));
        }
        return Optional.empty();
    }
}
