package org.qainsights.jmeter.ai.agent.tool.handlers;

import java.util.List;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;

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
            try {
                return JSON.readValue(text, List.class);
            } catch (JsonProcessingException e) {
                return null;
            }
        }
        return null;
    }

    static boolean isScalar(Object value) {
        return value instanceof String || value instanceof Number || value instanceof Boolean;
    }
}
