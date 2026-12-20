package org.qainsights.jmeter.ai.intellisense;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import javax.swing.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for InputBoxIntellisense
 * Note: This test uses Mockito to mock JTextArea and KeyEvent interactions
 */
public class InputBoxIntellisenseTest {
    
    private InputBoxIntellisense intellisense;
    
    @BeforeEach
    public void setUp() {
        // We can't directly test the InputBoxIntellisense with mocks due to its design
        // Instead, we'll create a real instance but test limited functionality
        intellisense = new InputBoxIntellisense(new JTextArea());
    }
    
    @Test
    public void testConstructorDoesNotThrowException() {
        // Simply verify that constructing the class doesn't throw an exception
        assertNotNull(intellisense);
    }
    
    /**
     * Test that demonstrates how the class should work with keyboard events.
     * This is more of a documentation test than an actual functional test
     * since we can't easily simulate keyboard events in a unit test.
     */
    @Test
    public void testKeyboardEventHandling() {
        // Create a text area for demonstration
        JTextArea textArea = new JTextArea();
        
        // Set some text with a command
        textArea.setText("Hello @c");
        textArea.setCaretPosition(textArea.getText().length());
        
        // Create the intellisense
        InputBoxIntellisense intellisense = new InputBoxIntellisense(textArea);
        
        // In a real scenario:
        // 1. When user types '@', suggestions would appear
        // 2. When user presses down arrow, selection would move down
        // 3. When user presses up arrow, selection would move up
        // 4. When user presses Tab or Enter, selected command would be inserted
        // 5. When user presses Escape, popup would be hidden
        
        // This test just verifies the class can be instantiated and used
        assertNotNull(intellisense);
    }
    
    /**
     * Tests the behavior of the insertSelectedCommand method indirectly.
     * Note: This test is limited since we can't easily test private methods
     * or simulate the full keyboard interaction.
     */
    @Test
    public void testCommandInsertion() {
        // Create a real text area for testing
        JTextArea textArea = new JTextArea();
        textArea.setText("Hello @code");
        textArea.setCaretPosition(textArea.getText().length());
        
        // Create intellisense
        InputBoxIntellisense intellisense = new InputBoxIntellisense(textArea);
        
        // In a real scenario, when Tab or Enter is pressed with a suggestion selected,
        // the text would be replaced with the selected command
        
        // We can't directly test this without refactoring the class to make methods public
        // or adding specific test hooks, but the class should handle this scenario
        assertNotNull(intellisense);
    }

    @Test
    public void anchorForUsesViewportWhenTextAreaIsScrolled() {
        JTextArea textArea = new JTextArea();
        assertSame(textArea, InputBoxIntellisense.anchorFor(textArea));

        JScrollPane scrollPane = new JScrollPane(textArea);
        assertSame(scrollPane.getViewport(), InputBoxIntellisense.anchorFor(textArea));
    }

    @Test
    void mentionButtonSeparatesTheTriggerAndPreservesSurroundingText() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JTextArea input = new JTextArea("CheckLogin");
            InputBoxIntellisense picker = new InputBoxIntellisense(input);
            input.setCaretPosition(5);
            picker.insertMention();
            assertEquals("Check @ Login", input.getText());
            assertEquals(7, input.getCaretPosition());
            picker.insertMention();
            assertEquals("Check @ Login", input.getText());
            input.select(6, 7);
            picker.insertMention();
            assertEquals("Check @ Login", input.getText());
            picker.withoutSuggestions(() -> input.setText(""));
        });
    }

    @Test
    void commandInsertionAddsOneTrailingSpaceAndPlacesTheCaret() {
        assertEquals(new InputBoxIntellisense.Insertion("@load ", 6),
                InputBoxIntellisense.insert("@lo", 3, "@load"));
        assertEquals(new InputBoxIntellisense.Insertion("@load ", 6),
                InputBoxIntellisense.insert("@load", 3, "@load"));
        assertEquals(new InputBoxIntellisense.Insertion("@load ", 6),
                InputBoxIntellisense.insert("@load", 5, "@load"));
        assertEquals(new InputBoxIntellisense.Insertion("@load rest", 6),
                InputBoxIntellisense.insert("@load rest", 3, "@load"));
        assertEquals(new InputBoxIntellisense.Insertion("@load rest", 6),
                InputBoxIntellisense.insert("@lo rest", 3, "@load"));
        assertEquals(new InputBoxIntellisense.Insertion("hi @fix ", 8),
                InputBoxIntellisense.insert("hi @f", 5, "@fix"));
    }

    @Test
    void promptsCommandInsertionDoesNotDuplicateItsTrailingSpace() {
        assertEquals(new InputBoxIntellisense.Insertion("@prompts ", 9),
                InputBoxIntellisense.insert("@prompts", 8, "@prompts "));
    }

    @Test
    void promptBodyInsertionReplacesTheEntireActiveToken() {
        assertEquals(new InputBoxIntellisense.Insertion("BODY", 4),
                InputBoxIntellisense.insert("@prompts analyze", 12, "BODY", false));
    }

    @Test
    void recognizesOnlyCompleteCommandMatches() {
        assertTrue(InputBoxIntellisense.isCompleteCommand("@load", 5, "@load"));
        assertTrue(InputBoxIntellisense.isCompleteCommand("@load rest", 5, "@load"));
        assertFalse(InputBoxIntellisense.isCompleteCommand("@lo", 3, "@load"));
        assertFalse(InputBoxIntellisense.isCompleteCommand("@loadx", 5, "@load"));
        assertFalse(InputBoxIntellisense.isCompleteCommand("@loadx", 6, "@load"));
        assertFalse(InputBoxIntellisense.isCompleteCommand("@prompts", 8, "@prompts"));
    }

    @Test
    void refreshesSuggestionsOnlyAfterPickingPromptsCommand() {
        assertTrue(InputBoxIntellisense.shouldRefreshAfterPick("@prompts"));
        assertFalse(InputBoxIntellisense.shouldRefreshAfterPick("@load"));
        assertFalse(InputBoxIntellisense.shouldRefreshAfterPick("Run @load"));
    }

    @Test
    void completedCommandPrefixHasNoSuggestions() {
        assertTrue(new CommandIntellisenseProvider().getSuggestions("@load ").isEmpty());
    }
}
