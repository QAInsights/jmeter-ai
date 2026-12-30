package org.qainsights.jmeter.ai.intellisense;

import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for CommandIntellisenseProvider
 */
public class CommandIntellisenseProviderTest {

    @Test
    public void testGetSuggestionsWithExactMatch() {
        CommandIntellisenseProvider provider = new CommandIntellisenseProvider();
        List<String> suggestions = provider.getSuggestions("@code");
        
        assertEquals(1, suggestions.size());
        assertEquals("@code", suggestions.get(0));
    }
    
    @Test
    public void testGetSuggestionsWithPartialMatch() {
        CommandIntellisenseProvider provider = new CommandIntellisenseProvider();
        List<String> suggestions = provider.getSuggestions("@c");
        
        assertTrue(suggestions.contains("@code"));
        // Should not contain commands that don't start with @c
        assertFalse(suggestions.contains("@wrap"));
    }
    
    @Test
    public void testGetSuggestionsWithNoMatch() {
        CommandIntellisenseProvider provider = new CommandIntellisenseProvider();
        List<String> suggestions = provider.getSuggestions("@xyz");
        
        assertTrue(suggestions.isEmpty());
    }
    
    @Test
    public void testGetSuggestionsWithAtSymbolOnly() {
        CommandIntellisenseProvider provider = new CommandIntellisenseProvider();
        List<String> suggestions = provider.getSuggestions("@");
        
        // Should return all available commands
        assertTrue(suggestions.contains("@code"));
        assertTrue(suggestions.contains("@wrap"));
        assertTrue(suggestions.contains("@lint"));
        assertTrue(suggestions.contains("@usage"));
        assertTrue(suggestions.contains("@optimize"));
        assertTrue(suggestions.contains("@this"));
        assertTrue(suggestions.contains("@testplan"));
        assertTrue(suggestions.contains("@fix"));
        assertTrue(suggestions.contains("@load"));
        assertEquals("Design samples, messages, threads and generator setup, e.g. @load 200 rps for 1 hour",
                CommandIntellisenseProvider.getDescription("@load"));
        assertEquals("Run the plan with 1 user and fix failures until it passes",
                CommandIntellisenseProvider.getDescription("@fix"));
        assertEquals("Parameterize selected scope with CSV variables",
                CommandIntellisenseProvider.getDescription("@param"));
    }

    @Test
    void builtInCommandsHaveExpectedCategoriesAndIcons() {
        Map<String, Map.Entry<CommandIntellisenseProvider.Category, String>> expected = Map.ofEntries(
                Map.entry("@fix", Map.entry(CommandIntellisenseProvider.Category.ACTION, "circlecheck")),
                Map.entry("@chaos", Map.entry(CommandIntellisenseProvider.Category.ACTION, "testtubediagonal")),
                Map.entry("@load", Map.entry(CommandIntellisenseProvider.Category.ACTION, "chartcolumn")),
                Map.entry("@sla", Map.entry(CommandIntellisenseProvider.Category.ACTION, "timer")),
                Map.entry("@param", Map.entry(CommandIntellisenseProvider.Category.ACTION, "sheet")),
                Map.entry("@lint", Map.entry(CommandIntellisenseProvider.Category.ACTION, "clipboardlist")),
                Map.entry("@wrap", Map.entry(CommandIntellisenseProvider.Category.ACTION, "workflow")),
                Map.entry("@optimize", Map.entry(CommandIntellisenseProvider.Category.ACTION, "workflow")),
                Map.entry("@code", Map.entry(CommandIntellisenseProvider.Category.ACTION, "code")),
                Map.entry("@this", Map.entry(CommandIntellisenseProvider.Category.CONTEXT, "atsign")),
                Map.entry("@testplan", Map.entry(CommandIntellisenseProvider.Category.CONTEXT, "globe")),
                Map.entry("@prompts", Map.entry(CommandIntellisenseProvider.Category.CONTEXT, "clipboardlist")),
                Map.entry("@skills", Map.entry(CommandIntellisenseProvider.Category.CONTEXT, "brain")),
                Map.entry("@usage", Map.entry(CommandIntellisenseProvider.Category.CONTEXT, "chartcolumn")));

        expected.forEach((command, metadata) -> {
            assertEquals(metadata.getKey(), CommandIntellisenseProvider.categoryOf(command), command);
            assertEquals(metadata.getValue(), CommandIntellisenseProvider.iconNameFor(command), command);
        });
    }

    @Test
    void atSuggestionsListActionsBeforeContextCommands() {
        List<String> suggestions = new CommandIntellisenseProvider().getSuggestions("@");
        List<String> actions = List.of("@fix", "@load", "@sla", "@chaos", "@param", "@lint", "@wrap", "@optimize", "@code");
        List<String> contexts = List.of("@this", "@testplan", "@prompts", "@skills", "@usage");
        int lastAction = actions.stream()
                .filter(suggestions::contains)
                .mapToInt(suggestions::indexOf)
                .max()
                .orElse(-1);
        int firstContext = contexts.stream()
                .filter(suggestions::contains)
                .mapToInt(suggestions::indexOf)
                .min()
                .orElse(Integer.MAX_VALUE);

        assertTrue(lastAction >= 0);
        assertTrue(firstContext > lastAction);
    }
}
