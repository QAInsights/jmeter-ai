package org.qainsights.jmeter.ai.service;

import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.qainsights.jmeter.ai.utils.AiConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.Document;
import java.util.List;

/**
 * Handles code refactoring operations using AI.
 */
public class CodeRefactorer {
    private static final Logger log = LoggerFactory.getLogger(CodeRefactorer.class);
    private static final String ACTIVE_REFACTOR = CodeRefactorer.class.getName() + ".active";

    // Prompt template for refactoring code
    private static final String REFACTOR_PROMPT = "Refactor the following code following best practices to improve its structure, readability, and maintainability. "
            + "IMPORTANT: Provide ONLY the refactored code without any explanations, introductions, commentary, or markdown formatting. "
            + "DO NOT include backticks, code block markers, or any additional text before or after the code. "
            + "Just return the raw refactored code that can be directly pasted into a code editor.\n\n"
            + "Focus on:\n"
            + "- Proper code organization and separation of concerns\n"
            + "- Meaningful naming conventions\n"
            + "- Reducing code duplication\n"
            + "- Improving error handling\n\n"
            + "CODE TO REFACTOR:";

    private static final String REFACTOR_TRY_CATCH_FINALLY_PROMPT = "Refactor the following code to use try, catch, finally blocks to handle errors. "
            + "IMPORTANT: Provide ONLY the refactored code without any explanations, introductions, commentary, or markdown formatting. "
            + "DO NOT include backticks, code block markers, or any additional text before or after the code. "
            + "Just return the raw refactored code that can be directly pasted into a code editor.\n\n"
            + "Focus on:\n"
            + "- Using try, catch, finally blocks to handle errors\n"
            + "- Meaningful naming conventions\n"
            + "- Improving error handling\n\n"
            + "CODE TO REFACTOR:";

    private final AiService aiService;
    private final String modelOverride;

    /**
     * Constructs a new CodeRefactorer with the specified AI service.
     *
     * @param aiService The AI service to use for refactoring
     */
    public CodeRefactorer(AiService aiService) {
        this(aiService, null);
    }

    public CodeRefactorer(AiService aiService, String modelOverride) {
        this.aiService = aiService;
        this.modelOverride = modelOverride;
    }

    /**
     * Refactors the selected code in the given text area.
     *
     * @param textArea The text area containing the code to refactor
     * @return true if refactoring was successful, false otherwise
     */
    public boolean refactorSelectedCode(RSyntaxTextArea textArea) {
        return processRefactoring(textArea, REFACTOR_PROMPT, "Refactor Code");
    }

    /**
     * Refactors the selected code to use try-catch-finally blocks.
     *
     * @param textArea The text area containing the code to refactor
     * @return true if refactoring was successful, false otherwise
     */
    public boolean refactorTryCatchFinally(RSyntaxTextArea textArea) {
        return processRefactoring(textArea, REFACTOR_TRY_CATCH_FINALLY_PROMPT, "Refactor Try, Catch, Finally");
    }

    public void refactorSelectedCodeAsync(RSyntaxTextArea textArea) {
        processRefactoringAsync(textArea, REFACTOR_PROMPT, "Refactor Code");
    }

    public void refactorTryCatchFinallyAsync(RSyntaxTextArea textArea) {
        processRefactoringAsync(textArea, REFACTOR_TRY_CATCH_FINALLY_PROMPT, "Refactor Try, Catch, Finally");
    }

    private void processRefactoringAsync(RSyntaxTextArea textArea, String promptTemplate, String messageTitle) {
        if (textArea.getClientProperty(ACTIVE_REFACTOR) != null) {
            return;
        }
        String selectedText = textArea.getSelectedText();
        if (selectedText == null || selectedText.isEmpty()) {
            JOptionPane.showMessageDialog(
                    textArea, "Please select some code first", messageTitle, JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        int selectionStart = textArea.getSelectionStart();
        int selectionEnd = textArea.getSelectionEnd();
        JMeterTreeNode targetNode = currentNode();
        Document document = textArea.getDocument();
        DocumentRevision revision = new DocumentRevision();
        document.addDocumentListener(revision);
        textArea.putClientProperty(ACTIVE_REFACTOR, revision);
        boolean wasEditable = textArea.isEditable();
        java.awt.Cursor previousCursor = textArea.getCursor();
        textArea.setEditable(false);
        textArea.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.WAIT_CURSOR));
        String prompt = promptTemplate + "\n\n" + selectedText;
        String model = resolveModel();

        new SwingWorker<String, Void>() {
            @Override
            protected String doInBackground() {
                return cleanUpCodeResponse(aiService.generateResponse(List.of(prompt), model));
            }

            @Override
            protected void done() {
                document.removeDocumentListener(revision);
                textArea.putClientProperty(ACTIVE_REFACTOR, null);
                textArea.setEditable(wasEditable);
                textArea.setCursor(previousCursor);
                if (revision.changed || textArea.getDocument() != document || currentNode() != targetNode) {
                    return;
                }
                try {
                    String refactoredCode = get();
                    if (refactoredCode != null) {
                        applyAtomicReplacement(textArea, refactoredCode, selectionStart, selectionEnd);
                    }
                } catch (Exception ex) {
                    Throwable cause = ex instanceof java.util.concurrent.ExecutionException && ex.getCause() != null
                            ? ex.getCause() : ex;
                    log.error("Error during code refactoring", cause);
                    JOptionPane.showMessageDialog(
                            textArea,
                            "Error during refactoring: " + cause.getMessage(),
                            "Refactoring Error",
                            JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private static void applyAtomicReplacement(
            RSyntaxTextArea textArea, String refactoredCode, int start, int end) {
        textArea.beginAtomicEdit();
        try {
            textArea.replaceRange(refactoredCode, start, end);
        } finally {
            textArea.endAtomicEdit();
        }
    }

    private static JMeterTreeNode currentNode() {
        GuiPackage gui = GuiPackage.getInstance();
        return gui == null ? null : gui.getTreeListener().getCurrentNode();
    }

    private static final class DocumentRevision implements DocumentListener {
        private boolean changed;

        @Override
        public void insertUpdate(DocumentEvent e) {
            changed = true;
        }

        @Override
        public void removeUpdate(DocumentEvent e) {
            changed = true;
        }

        @Override
        public void changedUpdate(DocumentEvent e) {
            changed = true;
        }
    }

    private String resolveModel() {
        if (modelOverride != null && !modelOverride.isBlank()) {
            return modelOverride;
        }
        String aiServiceType = AiConfig.getProperty("jmeter.ai.service.type", "openai");
        if ("openai".equalsIgnoreCase(aiServiceType)) {
            return AiConfig.getProperty("openai.default.model", "gpt-4o");
        } else if ("anthropic".equalsIgnoreCase(aiServiceType)) {
            return firstConfigured(
                    AiConfig.getProperty("anthropic.default.model", ""),
                    AiConfig.getProperty("claude.default.model", ""),
                    AiConfig.getProperty("anthropic.model", "claude-sonnet-4-6"));
        } else if ("google".equalsIgnoreCase(aiServiceType)) {
            return AiConfig.getProperty("google.default.model", "gemini-2.5-flash");
        } else if ("ollama".equalsIgnoreCase(aiServiceType)) {
            return AiConfig.getProperty("ollama.default.model", "deepseek-r1:1.5b");
        } else if ("deepseek".equalsIgnoreCase(aiServiceType)) {
            return AiConfig.getProperty("deepseek.default.model", "deepseek-chat");
        } else if ("apple".equalsIgnoreCase(aiServiceType)) {
            return "on-device";
        }
        return AiConfig.getProperty("openai.default.model", "gpt-4o");
    }

    /**
     * Processes the refactoring operation using the specified prompt and message
     * title.
     *
     * @param textArea       The text area containing the code to refactor
     * @param promptTemplate The prompt template to use for refactoring
     * @param messageTitle   The title to use for dialog messages
     * @return true if refactoring was successful, false otherwise
     */
    private boolean processRefactoring(RSyntaxTextArea textArea, String promptTemplate, String messageTitle) {
        String selectedText = textArea.getSelectedText();
        if (selectedText == null || selectedText.isEmpty()) {
            JOptionPane.showMessageDialog(
                    textArea,
                    "Please select some code first",
                    messageTitle,
                    JOptionPane.INFORMATION_MESSAGE);
            return false;
        }

        try {
            String prompt = promptTemplate + "\n\n" + selectedText;
            String refactoredCode = aiService.generateResponse(List.of(prompt), resolveModel());
            refactoredCode = cleanUpCodeResponse(refactoredCode);
            textArea.replaceSelection(refactoredCode);
            return true;
        } catch (Exception ex) {
            log.error("Error during code refactoring", ex);
            JOptionPane.showMessageDialog(
                    textArea,
                    "Error during refactoring: " + ex.getMessage(),
                    "Refactoring Error",
                    JOptionPane.ERROR_MESSAGE);
            return false;
        }
    }

    /**
     * Cleans up the AI response to remove markdown formatting and code block
     * markers.
     *
     * @param response The response from the AI service
     * @return The cleaned up code response
     */
    private String cleanUpCodeResponse(String response) {
        if (response == null || response.isEmpty()) {
            return response;
        }

        // Remove markdown code block markers
        String cleaned = response;

        // Remove "```groovy" or "```java" or any language identifier at the start
        cleaned = cleaned.replaceAll("^```\\w*\\s*\\n", "");

        // Remove closing "```" at the end
        cleaned = cleaned.replaceAll("```\\s*$", "");

        // Remove any triple backticks anywhere
        cleaned = cleaned.replace("```", "");

        // If the response starts with "Here's the refactored code:" or similar phrases,
        // remove them
        cleaned = cleaned.replaceAll("(?i)^.*?(here'?s\\s+the\\s+refactored\\s+code:?\\s*\\n)", "");

        // Remove explanations or notes that might appear after the code
        cleaned = cleaned.replaceAll("(?i)\\n\\s*\\n.*?(note|explanation|changes|improvements):?.*$", "");

        return cleaned.trim();
    }

    private static String firstConfigured(String... values) {
        for (String value : values) {
            if (value != null && !value.isEmpty()) {
                return value;
            }
        }
        return "";
    }
}
