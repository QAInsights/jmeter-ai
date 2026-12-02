package org.qainsights.jmeter.ai.service;

import org.apache.jmeter.gui.util.JSyntaxTextArea;
import org.apache.jmeter.util.JMeterUtils;
import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.qainsights.jmeter.ai.utils.AiConfig;

import javax.swing.*;
import java.awt.GraphicsEnvironment;
import java.awt.Toolkit;
import java.awt.event.KeyEvent;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CodeRefactorerTest {

    @Mock
    private AiService aiService;

    @Mock
    private RSyntaxTextArea textArea;

    private CodeRefactorer codeRefactorer;

    // Static mocks shared across all test methods
    private static MockedStatic<AiConfig> aiConfigMockedStatic;
    private static MockedStatic<JOptionPane> jOptionPaneMock;

    @BeforeAll
    static void setUpAll() {
        // Set up static mocks once for all tests
        aiConfigMockedStatic = mockStatic(AiConfig.class);

        jOptionPaneMock = mockStatic(JOptionPane.class);
    }

    @AfterAll
    static void tearDownAll() {
        // Close the static mocks after all tests
        if (aiConfigMockedStatic != null) {
            aiConfigMockedStatic.close();
        }
        if (jOptionPaneMock != null) {
            jOptionPaneMock.close();
        }
    }

    @BeforeEach
    void setUp() {
        aiConfigMockedStatic.reset();
        aiConfigMockedStatic.when(() -> AiConfig.getProperty("jmeter.ai.service.type", "openai")).thenReturn("openai");
        aiConfigMockedStatic.when(() -> AiConfig.getProperty("openai.default.model", "gpt-4o")).thenReturn("gpt-4o");
        codeRefactorer = new CodeRefactorer(aiService);
    }

    @Test
    void asyncRefactorDiscardsChangedDocumentsAndDoesNotStartAnotherRequest() throws Exception {
        CountDownLatch releaseResponse = new CountDownLatch(1);
        CountDownLatch restoredEditor = new CountDownLatch(1);
        RSyntaxTextArea editor = new RSyntaxTextArea();
        when(aiService.generateResponse(any(), eq("test-model"))).thenAnswer(invocation -> {
            assertTrue(releaseResponse.await(5, TimeUnit.SECONDS));
            return "refactored";
        });

        SwingUtilities.invokeAndWait(() -> {
            editor.setText("first script");
            editor.select(0, 5);
            editor.addPropertyChangeListener("editable", event -> {
                if (Boolean.TRUE.equals(event.getNewValue())) {
                    restoredEditor.countDown();
                }
            });
            new CodeRefactorer(aiService, "test-model").refactorSelectedCodeAsync(editor);
            new CodeRefactorer(aiService, "test-model").refactorTryCatchFinallyAsync(editor);
            editor.setText("second script");
        });
        releaseResponse.countDown();
        assertTrue(restoredEditor.await(5, TimeUnit.SECONDS));
        SwingUtilities.invokeAndWait(() -> assertEquals("second script", editor.getText()));
        verify(aiService, times(1)).generateResponse(any(), eq("test-model"));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void jsr223RefactorSupportsOneShortcutToUndoAndRedo(boolean priorScriptEdit) throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        if (JMeterUtils.getJMeterProperties() == null) {
            JMeterUtils.loadJMeterProperties("nonexistent.properties");
        }
        String original = "println 'original'";
        String refactored = "println('refactored')";
        when(aiService.generateResponse(any(), eq("test-model"))).thenReturn(refactored);
        CountDownLatch restoredEditor = new CountDownLatch(1);
        JSyntaxTextArea[] editor = new JSyntaxTextArea[1];
        SwingUtilities.invokeAndWait(() -> {
            var area = editor[0] = JSyntaxTextArea.getInstance(5, 30);
            area.setInitialText(priorScriptEdit ? "" : original);
            if (priorScriptEdit) {
                area.replaceSelection(original);
            }
            area.selectAll();
            area.addPropertyChangeListener("editable", event -> {
                if (Boolean.TRUE.equals(event.getNewValue())) {
                    restoredEditor.countDown();
                }
            });
            new CodeRefactorer(aiService, "test-model").refactorSelectedCodeAsync(area);
        });
        assertTrue(restoredEditor.await(5, TimeUnit.SECONDS));
        SwingUtilities.invokeAndWait(() -> {
            var area = editor[0];
            assertEquals(refactored, area.getText());
            pressEditorShortcut(area, KeyEvent.VK_Z);
            assertEquals(original, area.getText());
            assertEquals(priorScriptEdit, area.canUndo());
            pressEditorShortcut(area, KeyEvent.VK_Y);
            assertEquals(refactored, area.getText());
        });
    }

    private static void pressEditorShortcut(RSyntaxTextArea area, int keyCode) {
        int modifiers = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        KeyStroke key = KeyStroke.getKeyStroke(keyCode, modifiers);
        KeyEvent event = new KeyEvent(area, KeyEvent.KEY_PRESSED, 0, modifiers, keyCode, KeyEvent.CHAR_UNDEFINED);
        assertTrue(SwingUtilities.notifyAction(area.getActionMap().get(area.getInputMap().get(key)),
                key, event, area, modifiers));
    }

    /**
     * Test the cleanUpCodeResponse method with various input formats
     */
    @ParameterizedTest
    @MethodSource("provideCleanupTestCases")
    void testCleanUpCodeResponse(String input, String expected) throws Exception {
        // Use reflection to access the private method
        java.lang.reflect.Method cleanUpMethod = CodeRefactorer.class.getDeclaredMethod("cleanUpCodeResponse",
                String.class);
        cleanUpMethod.setAccessible(true);

        String result = (String) cleanUpMethod.invoke(codeRefactorer, input);

        // Debug output to see exact string representation
        System.out.println("Expected: '" + expected.replace("\n", "\\n") + "'");
        System.out.println("Result  : '" + result.replace("\n", "\\n") + "'");

        assertEquals(expected, result);
    }

    /**
     * Provide test cases for the cleanUpCodeResponse method
     */
    private static Stream<Arguments> provideCleanupTestCases() {
        return Stream.of(
                // Test case 1: Basic code block
                Arguments.of(
                        "```java\npublic void test() {\n    System.out.println(\"Hello\");\n}\n```",
                        "public void test() {\n    System.out.println(\"Hello\");\n}"),
                // Test case 2: Code with language tag and trailing backticks
                Arguments.of(
                        "```groovy\ndef x = 5\nprintln x\n```",
                        "def x = 5\nprintln x"),
                // Test case 3: Code with explanatory text - match actual implementation
                // behavior
                Arguments.of(
                        "Here's the refactored code:\n```\nint x = 10;\n```Hope this helps!",
                        "int x = 10;\nHope this helps!"),
                // Test case 4: Code with notes after it - notes are on new paragraph
                Arguments.of(
                        "function test() {\n  return true;\n}\n\nNote: I improved the function by...",
                        "function test() {\n  return true;\n}"),
                // Test case 5: Plain code without formatting
                Arguments.of(
                        "public class Test { }",
                        "public class Test { }"),
                // Test case 6: Empty string
                Arguments.of("", ""));
    }

    /**
     * Test refactoring with no text selected
     */
    @Test
    void testRefactorSelectedCode_NoSelection() {
        // Arrange
        when(textArea.getSelectedText()).thenReturn(null);

        // Act
        boolean result = codeRefactorer.refactorSelectedCode(textArea);

        // Assert
        assertFalse(result);
        verify(textArea, never()).replaceSelection(any());
    }

    /**
     * Test successful refactoring
     */
    @Test
    void testRefactorSelectedCode_Success() throws Exception {
        // Arrange
        String selectedCode = "function hello() { console.log('hello'); }";
        String refactoredCode = "function hello() {\n  console.log('hello');\n}";

        when(textArea.getSelectedText()).thenReturn(selectedCode);
        when(aiService.generateResponse(any(), any())).thenReturn(refactoredCode);

        // Act
        boolean result = codeRefactorer.refactorSelectedCode(textArea);

        // Assert
        assertTrue(result);

        // Verify the prompt sent to the AI service
        ArgumentCaptor<List<String>> promptCaptor = ArgumentCaptor.forClass(List.class);
        verify(aiService).generateResponse(promptCaptor.capture(), eq("gpt-4o"));

        // Check that the prompt contains the selected code
        String prompt = promptCaptor.getValue().get(0);
        assertTrue(prompt.contains(selectedCode));

        // Verify that the refactored code was applied to the text area
        verify(textArea).replaceSelection(eq(refactoredCode));
    }

    @Test
    void testRefactorSelectedCode_UsesAnthropicDefaultModel() throws Exception {
        String selectedCode = "log.info('hello')";
        String refactoredCode = "log.info('hello')";

        aiConfigMockedStatic.when(() -> AiConfig.getProperty("jmeter.ai.service.type", "openai")).thenReturn("anthropic");
        aiConfigMockedStatic.when(() -> AiConfig.getProperty("anthropic.default.model", "")).thenReturn("claude-sonnet-4-6");
        aiConfigMockedStatic.when(() -> AiConfig.getProperty("claude.default.model", "")).thenReturn("");
        aiConfigMockedStatic.when(() -> AiConfig.getProperty("anthropic.model", "claude-sonnet-4-6"))
                .thenReturn("claude-sonnet-4-6");
        when(textArea.getSelectedText()).thenReturn(selectedCode);
        when(aiService.generateResponse(any(), any())).thenReturn(refactoredCode);

        boolean result = codeRefactorer.refactorSelectedCode(textArea);

        assertTrue(result);
        verify(aiService).generateResponse(any(), eq("claude-sonnet-4-6"));
    }

    @Test
    void testRefactorSelectedCode_UsesGoogleDefaultModel() throws Exception {
        String selectedCode = "log.info('hello')";
        String refactoredCode = "log.info('hello')";

        aiConfigMockedStatic.when(() -> AiConfig.getProperty("jmeter.ai.service.type", "openai")).thenReturn("google");
        aiConfigMockedStatic.when(() -> AiConfig.getProperty("google.default.model", "gemini-2.5-flash"))
                .thenReturn("gemini-2.5-flash");
        when(textArea.getSelectedText()).thenReturn(selectedCode);
        when(aiService.generateResponse(any(), any())).thenReturn(refactoredCode);

        boolean result = codeRefactorer.refactorSelectedCode(textArea);

        assertTrue(result);
        verify(aiService).generateResponse(any(), eq("gemini-2.5-flash"));
    }

    /**
     * Test refactoring when an exception occurs
     */
    @Test
    void testRefactorSelectedCode_Exception() throws Exception {
        // Arrange
        String selectedCode = "function hello() { console.log('hello'); }";

        when(textArea.getSelectedText()).thenReturn(selectedCode);
        when(aiService.generateResponse(any(), any())).thenThrow(new RuntimeException("API error"));

        // Act
        boolean result = codeRefactorer.refactorSelectedCode(textArea);

        // Assert
        assertFalse(result);

        // Verify an error dialog was shown
        jOptionPaneMock.verify(() -> JOptionPane.showMessageDialog(
                eq(textArea),
                any(String.class),
                eq("Refactoring Error"),
                eq(JOptionPane.ERROR_MESSAGE)));

        // Verify no replacement was made
        verify(textArea, never()).replaceSelection(any());
    }
}
