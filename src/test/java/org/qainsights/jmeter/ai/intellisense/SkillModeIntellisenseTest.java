package org.qainsights.jmeter.ai.intellisense;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.List;

import javax.swing.JTextArea;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.qainsights.jmeter.ai.service.skills.SkillLibrary;

class SkillModeIntellisenseTest {

    @TempDir
    Path tempDir;

    private InputBoxIntellisense intellisense;
    private SkillLibrary library;

    @BeforeEach
    void setUp() {
        library = SkillLibrary.load(tempDir);
        intellisense = new InputBoxIntellisense(new JTextArea());
    }

    @Test
    void skillQueryRequiresLibraryAndSpaceBoundary() {
        assertNull(intellisense.skillQuery("@skills oa", 10));

        intellisense.setSkillLibrary(library);
        assertNull(intellisense.skillQuery("@skills", 7));
        assertEquals("", intellisense.skillQuery("@skills ", 8));
        assertEquals("oauth", intellisense.skillQuery("@skills oauth", 13));
        assertEquals("prof", intellisense.skillQuery("use @skills prof", 16));
        assertNull(intellisense.skillQuery("email@skills oa", 15));
        assertNull(intellisense.skillQuery("@skills\noa", 10));
        assertNull(intellisense.skillQuery("@skills oa", 0));
        assertNull(intellisense.skillQuery("@skills oa", 99));
    }

    @Test
    void skillsCommandStaysIncompleteAndRefreshesPicker() {
        assertFalse(InputBoxIntellisense.isCompleteCommand("@skills", 7, "@skills"));
        assertTrue(InputBoxIntellisense.shouldRefreshAfterPick("@skills"));

        CommandIntellisenseProvider provider = new CommandIntellisenseProvider();
        assertTrue(provider.getSuggestions("@sk").contains("@skills"));
        assertEquals("@skills ", intellisense.insertionFor("@skills"));
    }

    @Test
    void skillSuggestionsFilterEnabledSkillsAndInsertSkillToken() {
        intellisense.setSkillLibrary(library);
        assertTrue(library.setEnabled("groovy-jsr223-best-practices", false));

        List<String> all = intellisense.skillSuggestions("");
        assertTrue(all.contains("oauth2-token-refresh"));
        assertTrue(all.contains("load-profile-design"));
        assertFalse(all.contains("groovy-jsr223-best-practices"));

        List<String> filtered = intellisense.skillSuggestions("oauth");
        assertEquals(List.of("oauth2-token-refresh"), filtered);
        assertEquals("@skill:oauth2-token-refresh", intellisense.insertionFor("oauth2-token-refresh"));

        assertEquals(
                new InputBoxIntellisense.Insertion("@skill:oauth2-token-refresh please", 28),
                InputBoxIntellisense.insert("@skills oa please", 10, "@skill:oauth2-token-refresh", true));
        assertEquals(
                new InputBoxIntellisense.Insertion("@skill:oauth2-token-refresh ", 28),
                InputBoxIntellisense.insert("@skills oa", 10, "@skill:oauth2-token-refresh", true));
    }

    @Test
    void skillsPickerAndCommandAreGatedWhenAgentModeUnavailable() {
        intellisense.setSkillLibrary(library);
        intellisense.setSkillsAvailableSupplier(() -> false);

        assertNull(intellisense.skillQuery("@skills ", 8));
        assertNull(intellisense.skillQuery("@skills oauth", 13));
        assertFalse(intellisense.mixedSuggestions("@s").contains("@skills"));
    }
}
