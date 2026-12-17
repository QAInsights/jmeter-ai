package org.qainsights.jmeter.ai.agent.tool.handlers;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.qainsights.jmeter.ai.agent.tool.ParamType;
import org.qainsights.jmeter.ai.agent.tool.Tool;
import org.qainsights.jmeter.ai.agent.tool.ToolParameter;
import org.qainsights.jmeter.ai.agent.tool.ToolResult;
import org.qainsights.jmeter.ai.agent.tool.ToolSpec;
import org.qainsights.jmeter.ai.agent.tool.UserQuestionGate;
import org.qainsights.jmeter.ai.agent.tool.UserQuestionGate.Answer;
import org.qainsights.jmeter.ai.agent.tool.UserQuestionGate.Question;

import com.fasterxml.jackson.core.JacksonException;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * The {@code ask_user} agent tool. Pauses the run, shows the user one or more
 * questions (choices, multi-select, free-form text) and returns the answers as
 * the tool result so the same run continues.
 */
public final class AskUserHandler {

    public static final String ASK_USER = "ask_user";

    public static final String ERR_INVALID_QUESTIONS = "invalid_questions";
    public static final String ERR_CANCELLED = "cancelled";

    public static final int MAX_QUESTIONS = 4;
    public static final int MAX_OPTIONS = 6;

    static final String SKIP_NOTE = "For each skipped question, continue with your best guess and state the "
            + "assumption you made in your final reply. Do not ask the same question again.";

    private static final ObjectMapper JSON = new ObjectMapper();

    private final UserQuestionGate gate;

    public AskUserHandler(UserQuestionGate gate) {
        if (gate == null) {
            throw new IllegalArgumentException("gate must not be null");
        }
        this.gate = gate;
    }

    public Tool tool() {
        ToolSpec spec = ToolSpec.builder(ASK_USER)
                .description("Asks the user one or more questions and waits for the answers. Use it when required "
                        + "intent is missing and cannot be read from the test plan (for example a target URL, "
                        + "credentials, load numbers, or a choice between approaches). Put all related questions "
                        + "in one call (at most " + MAX_QUESTIONS + "). Offer short, concrete options whenever "
                        + "the likely answers are known; the user can also type their own answer. Returns the "
                        + "answer to each question; a question may come back as skipped.")
                .addParameter(ToolParameter.builder("questions", ParamType.OBJECT_ARRAY)
                        .description("Questions to ask: [{question: string, options?: string[], "
                                + "allow_multiple?: boolean, allow_free_text?: boolean}]. options holds up to "
                                + MAX_OPTIONS + " short labels; omit it for a purely free-form question. "
                                + "allow_multiple (default false) lets the user pick several options. "
                                + "allow_free_text (default true) adds a text field for a custom answer.")
                        .itemSchema(itemSchema())
                        .required(true)
                        .build())
                .build();

        return new Tool() {
            @Override
            public ToolSpec getSpec() {
                return spec;
            }

            @Override
            public ToolResult execute(Map<String, Object> arguments) {
                return handle(arguments);
            }
        };
    }

    private static Map<String, Object> itemSchema() {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("question", Map.of("type", "string", "description", "The question text."));
        properties.put("options", Map.of("type", "array", "items", Map.of("type", "string"),
                "description", "Short answer choices."));
        properties.put("allow_multiple", Map.of("type", "boolean",
                "description", "True if several options may be selected."));
        properties.put("allow_free_text", Map.of("type", "boolean",
                "description", "True (default) to let the user type a custom answer."));
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", properties);
        schema.put("required", List.of("question"));
        return schema;
    }

    private ToolResult handle(Map<String, Object> args) {
        List<Question> questions;
        try {
            questions = parse(args.get("questions"));
        } catch (IllegalArgumentException invalid) {
            return ToolResult.error(ERR_INVALID_QUESTIONS, invalid.getMessage());
        }
        List<Answer> answers = gate.ask(questions);
        if (answers == null) {
            return ToolResult.error(ERR_CANCELLED, "The user stopped the run before answering.");
        }
        List<Map<String, Object>> rendered = new ArrayList<>();
        boolean anySkipped = false;
        for (int i = 0; i < questions.size(); i++) {
            Answer answer = i < answers.size() && answers.get(i) != null ? answers.get(i) : Answer.skip();
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("question", questions.get(i).question());
            if (answer.skipped()) {
                anySkipped = true;
                entry.put("skipped", true);
            } else {
                if (!answer.selected().isEmpty()) {
                    entry.put("selected", answer.selected());
                }
                if (!answer.text().isEmpty()) {
                    entry.put("text", answer.text());
                }
            }
            rendered.add(entry);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("answers", rendered);
        if (anySkipped) {
            result.put("note", SKIP_NOTE);
        }
        try {
            return ToolResult.ok(JSON.writeValueAsString(result));
        } catch (JacksonException e) {
            return ToolResult.error(ERR_INVALID_QUESTIONS, "Could not encode the answers: " + e.getMessage());
        }
    }

    static List<Question> parse(Object raw) {
        if (!(raw instanceof List<?> items) || items.isEmpty()) {
            throw new IllegalArgumentException("questions must be a non-empty array of {question, options?, "
                    + "allow_multiple?, allow_free_text?} objects.");
        }
        if (items.size() > MAX_QUESTIONS) {
            throw new IllegalArgumentException("Ask at most " + MAX_QUESTIONS + " questions per call; got "
                    + items.size() + ".");
        }
        List<Question> questions = new ArrayList<>();
        for (Object item : items) {
            String text;
            Object rawOptions = null;
            boolean multiple = false;
            boolean freeText = true;
            if (item instanceof Map<?, ?> map) {
                text = string(map.get("question"));
                rawOptions = map.get("options");
                multiple = bool(map.get("allow_multiple"), false);
                freeText = bool(map.get("allow_free_text"), true);
            } else {
                text = string(item);
            }
            if (text.isEmpty()) {
                throw new IllegalArgumentException("Every question needs a non-empty 'question' text.");
            }
            List<String> options = options(rawOptions);
            if (options.isEmpty()) {
                freeText = true;
                multiple = false;
            }
            questions.add(new Question(text, options, multiple, freeText));
        }
        return questions;
    }

    private static List<String> options(Object raw) {
        if (!(raw instanceof List<?> items)) {
            return List.of();
        }
        Set<String> options = new LinkedHashSet<>();
        for (Object item : items) {
            String label = item instanceof Map<?, ?> map
                    ? string(map.get("label") != null ? map.get("label") : map.get("value"))
                    : string(item);
            if (!label.isEmpty()) {
                options.add(label);
            }
        }
        if (options.size() > MAX_OPTIONS) {
            throw new IllegalArgumentException("A question may offer at most " + MAX_OPTIONS + " options.");
        }
        return List.copyOf(options);
    }

    private static boolean bool(Object value, boolean fallback) {
        if (value instanceof Boolean flag) {
            return flag;
        }
        String text = string(value);
        return text.isEmpty() ? fallback : Boolean.parseBoolean(text);
    }

    private static String string(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }
}
