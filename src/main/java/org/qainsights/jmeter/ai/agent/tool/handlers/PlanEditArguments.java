package org.qainsights.jmeter.ai.agent.tool.handlers;

import java.io.IOException;
import java.util.List;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.util.TokenBuffer;

final class PlanEditArguments {

    private static final ObjectMapper JSON = new ObjectMapper()
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    private PlanEditArguments() {
    }

    static List<?> array(Object value) {
        if (value instanceof List<?> list) {
            return list;
        }
        if (value instanceof String text && text.stripLeading().startsWith("[")) {
            try (JsonParser parser = JSON.createParser(text); TokenBuffer tokens = new TokenBuffer(parser)) {
                JsonToken token;
                while ((token = parser.nextToken()) != null) {
                    if (token.isNumeric()) {
                        tokens.writeString(parser.getText());
                    } else {
                        tokens.copyCurrentEvent(parser);
                    }
                }
                try (JsonParser normalized = tokens.asParser()) {
                    return JSON.readValue(normalized, List.class);
                }
            } catch (IOException e) {
                return null;
            }
        }
        return null;
    }

    static boolean isScalar(Object value) {
        return value instanceof String || value instanceof Number || value instanceof Boolean;
    }
}
