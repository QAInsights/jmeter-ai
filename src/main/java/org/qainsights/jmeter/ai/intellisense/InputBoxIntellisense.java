package org.qainsights.jmeter.ai.intellisense;

import java.awt.Component;
import java.awt.Container;
import java.awt.Font;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.event.InputMethodEvent;
import java.awt.event.InputMethodListener;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.text.AttributedCharacterIterator;
import java.util.ArrayList;
import java.util.List;
import javax.swing.text.JTextComponent;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import org.qainsights.jmeter.ai.gui.composer.RichComposerPane;
import org.qainsights.jmeter.ai.gui.ds.DsConfirm;
import org.qainsights.jmeter.ai.gui.ds.DsToast;
import org.qainsights.jmeter.ai.telemetry.Telemetry;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;

/**
 * Manages intellisense functionality for the input text area in the AI Chat Panel.
 * This class handles detecting when to show command suggestions and inserting
 * selected commands into the text area.
 */
public class InputBoxIntellisense {

    /** Command that switches the popup into prompt-picker mode once followed by a space. */
    static final String PROMPTS_COMMAND = "@prompts";
    /** Command that switches the popup into skill-picker mode once followed by a space. */
    static final String SKILLS_COMMAND = "@skills";

    record Insertion(String text, int caret) {
    }

    private final JTextComponent textArea;
    private final CommandIntellisenseProvider intellisenseProvider;
    private final IntellisensePopup intellisensePopup;

    /** Enables the {@code @prompts <query>} picker mode when set. */
    private org.qainsights.jmeter.ai.service.prompts.PromptLibrary promptLibrary;

    /** Enables the {@code @skills <query>} picker mode when set. */
    private org.qainsights.jmeter.ai.service.skills.SkillLibrary skillLibrary;

    /** Gates {@code @skills} suggestions and picker mode on Agent Mode availability. */
    private java.util.function.BooleanSupplier skillsAvailable = () -> true;

    /**
     * Prompts matching the last prompt-mode query; non-empty means the popup
     * is currently showing prompts (and selection inserts a body, not a name).
     */
    private List<org.qainsights.jmeter.ai.service.prompts.PromptLibrary.Prompt> promptMatches =
            List.of();

    /**
     * Enabled skills matching the last skill-mode query; non-empty means the
     * popup is currently showing skills (and selection inserts {@code @skill:<name> }).
     */
    private List<org.qainsights.jmeter.ai.service.skills.Skill> skillMatches = List.of();

    private enum SuggestionKind {
        COMMAND,
        ELEMENT
    }

    private record SuggestionEntry(String display, SuggestionKind kind, ElementMention element) {
    }

    /** Display rows for the current mixed command/element popup, parallel to the popup list. */
    private List<SuggestionEntry> suggestionEntries = List.of();
    private JMeterElementIntellisenseProvider elementProvider;

    /**
     * True while the system IME is composing a character (e.g. Pinyin on Windows).
     * When composing, key events related to candidate selection must NOT be
     * intercepted by the intellisense popup.
     */
    private volatile boolean imeComposing = false;
    private boolean updateScheduled;
    private boolean quiet;
    private Runnable submitAction;

    /**
     * Creates a new InputBoxIntellisense for the specified text area.
     *
     * @param textArea The text area to add intellisense to
     */
    public InputBoxIntellisense(JTextComponent textArea) {
        this(textArea, KeyboardFocusManager.getCurrentKeyboardFocusManager());
    }

    InputBoxIntellisense(JTextComponent textArea, KeyboardFocusManager focusManager) {
        this.textArea = textArea;
        this.intellisenseProvider = new CommandIntellisenseProvider();
        this.intellisensePopup = new IntellisensePopup();

        setupKeyListeners(focusManager);
        setupMouseListeners();
        setupDocumentListener();
    }

    /** Start the same picker used by typing @, keeping rich tokens around the selection intact. */
    public void insertMention() {
        if (!textArea.isEnabled() || !textArea.isEditable() || imeComposing) {
            return;
        }
        textArea.requestFocusInWindow();
        int start = textArea.getSelectionStart();
        int end = textArea.getSelectionEnd();
        String text = textArea.getText();
        if (start == end && start > 0 && text.charAt(start - 1) == '@'
                && (start == 1 || Character.isWhitespace(text.charAt(start - 2)))) {
            scheduleIntellisenseUpdate();
            return;
        }
        String prefix = start > 0 && !Character.isWhitespace(text.charAt(start - 1)) ? " @" : "@";
        boolean needsSpace = end < text.length() && !Character.isWhitespace(text.charAt(end));
        textArea.replaceSelection(needsSpace ? prefix + " " : prefix);
        textArea.setCaretPosition(start + prefix.length());
    }

    public boolean isPopupVisible() {
        return intellisensePopup.isVisible();
    }

    /** Sets the prompt library backing the {@code @prompts} picker mode. */
    public void setPromptLibrary(
            org.qainsights.jmeter.ai.service.prompts.PromptLibrary promptLibrary) {
        this.promptLibrary = promptLibrary;
        if (promptLibrary != null) {
            // Keeps an open picker in sync with saves/deletes from elsewhere
            // (e.g. a MessageCard "Save prompt" while the picker is up).
            promptLibrary.addChangeListener(
                () -> javax.swing.SwingUtilities.invokeLater(this::refreshPromptPicker)
            );
        }
    }

    /** Sets the skill library backing the {@code @skills} picker mode. */
    public void setSkillLibrary(
            org.qainsights.jmeter.ai.service.skills.SkillLibrary skillLibrary) {
        this.skillLibrary = skillLibrary;
        if (skillLibrary != null) {
            skillLibrary.addChangeListener(
                () -> javax.swing.SwingUtilities.invokeLater(this::refreshSkillPicker)
            );
        }
    }

    /** Gates {@code @skills} suggestions and picker mode on Agent Mode availability. */
    public void setSkillsAvailableSupplier(java.util.function.BooleanSupplier supplier) {
        this.skillsAvailable = supplier != null ? supplier : () -> true;
    }

    public void setSubmitAction(Runnable submitAction) {
        this.submitAction = submitAction;
    }

    /** Enables live JMeter element suggestions in the @ picker. */
    public void setElementProvider(JMeterElementIntellisenseProvider elementProvider) {
        this.elementProvider = elementProvider;
    }

    /** Programmatic paste/token transformation must refresh the picker just like typing. */
    private void setupDocumentListener() {
        textArea.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                scheduleUpdate();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                scheduleUpdate();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                // Attribute-only changes do not alter the active token.
            }

            private void scheduleUpdate() {
                scheduleIntellisenseUpdate();
            }
        });
    }


    /** Runs an edit of the text, such as recalling a sent message, without opening the picker for it. */
    public void withoutSuggestions(Runnable edit) {
        quiet = true;
        try {
            edit.run();
        } finally {
            quiet = false;
        }
        intellisensePopup.hide();
    }

    private void scheduleIntellisenseUpdate() {
        if (quiet || imeComposing || updateScheduled) {
            return;
        }
        updateScheduled = true;
        SwingUtilities.invokeLater(() -> {
            updateScheduled = false;
            java.awt.Window window = SwingUtilities.getWindowAncestor(textArea);
            if (window != null) {
                window.validate();
            }
            updateIntellisense();
        });
    }

    /**
     * Sets up key listeners for the text area to handle intellisense activation and navigation.
     */
    private void setupKeyListeners(KeyboardFocusManager focusManager) {
        // -----------------------------------------------------------------------
        // Track IME composition state so that candidate-selection ENTER / TAB
        // presses are NOT stolen by the intellisense popup when the user is
        // composing Chinese (or other CJK) characters through Windows IME.
        // -----------------------------------------------------------------------
        textArea.addInputMethodListener(
            new InputMethodListener() {
                @Override
                public void inputMethodTextChanged(InputMethodEvent event) {
                    AttributedCharacterIterator text = event.getText();
                    if (text != null) {
                        int composingChars =
                            (text.getEndIndex() - text.getBeginIndex()) -
                            event.getCommittedCharacterCount();
                        imeComposing = composingChars > 0;
                    } else {
                        imeComposing = false;
                    }
                }

                @Override
                public void caretPositionChanged(InputMethodEvent event) {
                    // no-op
                }
            }
        );

        // -----------------------------------------------------------------------
        // Picker keys go through a global KeyEventDispatcher, not the text
        // area's key listener: the suggestion popup opens in its own
        // heavy-weight window above the input, so when it appears focus can
        // transiently (or in the JMeter main window, persistently) leave the
        // text area. While the picker is visible its keys - arrows, Enter,
        // Tab, Esc, and the prompt-manage keys - must work regardless of
        // which component holds focus. Returning true consumes the event, so
        // the text area never double-handles them.
        // -----------------------------------------------------------------------
        focusManager.addKeyEventDispatcher(e -> {
            if (imeComposing
                    || e.getID() != KeyEvent.KEY_PRESSED
                    || !intellisensePopup.isVisible()) {
                return false;
            }
            switch (e.getKeyCode()) {
                case KeyEvent.VK_ENTER -> {
                    if (e.isShiftDown() && (e.isControlDown() || e.isMetaDown())) {
                        return false;
                    }
                    if (isCompleteCommand(textArea.getText(), textArea.getCaretPosition(),
                            intellisensePopup.getSelectedValue())) {
                        intellisensePopup.hide();
                        if (e.getComponent() == textArea) {
                            return false;
                        }
                        if (e.isShiftDown()) {
                            return false;
                        }
                        if (submitAction != null) {
                            submitAction.run();
                        }
                        return true;
                    }
                    if (insertSelectedCommand()) {
                        scheduleIntellisenseUpdate();
                    } else {
                        intellisensePopup.hide();
                    }
                    return true;
                }
                case KeyEvent.VK_TAB -> {
                    if (insertSelectedCommand()) {
                        scheduleIntellisenseUpdate();
                    } else {
                        intellisensePopup.hide();
                    }
                    return true;
                }
                case KeyEvent.VK_DOWN -> {
                    moveSelection(1);
                    return true;
                }
                case KeyEvent.VK_UP -> {
                    moveSelection(-1);
                    return true;
                }
                case KeyEvent.VK_ESCAPE -> {
                    intellisensePopup.hide();
                    return true;
                }
                case KeyEvent.VK_DELETE -> {
                    if (!promptMatches.isEmpty()) {
                        deleteSelectedPrompt();
                        return true;
                    }
                    return false;
                }
                case KeyEvent.VK_F2 -> {
                    if (!promptMatches.isEmpty()) {
                        editSelectedPrompt();
                        return true;
                    }
                    return false;
                }
                default -> {
                    return false;
                }
            }
        });

        textArea.addKeyListener(
            new KeyAdapter() {
                @Override
                public void keyReleased(KeyEvent e) {
                    // Skip intellisense updates while IME is composing to avoid
                    // triggering @ command suggestions mid-composition.
                    if (imeComposing) {
                        return;
                    }
                    if (
                        e.isActionKey() ||
                        e.isControlDown() ||
                        e.isMetaDown() ||
                        e.isAltDown()
                    ) {
                        return;
                    }

                    scheduleIntellisenseUpdate();
                }
            }
        );
    }

    static Insertion insert(String text, int caret, String insertion) {
        return insert(text, caret, insertion, true);
    }

    static Insertion insert(String text, int caret, String insertion, boolean commandPick) {
        if (text == null) {
            text = "";
        }
        int position = Math.max(0, Math.min(caret, text.length()));
        int atIdx = text.lastIndexOf("@", position - 1);
        if (atIdx < 0 || insertion == null) {
            return new Insertion(text, position);
        }

        String before = text.substring(0, atIdx);
        int replacementEnd = position;
        while (replacementEnd < text.length()
                && !isTokenWhitespace(text.charAt(replacementEnd))) {
            replacementEnd++;
        }
        String after = text.substring(replacementEnd);
        String inserted = insertion;
        if (commandPick) {
            inserted = inserted.stripTrailing();
            if (after.isEmpty() || !isTokenWhitespace(after.charAt(0))) {
                inserted += " ";
            }
        }
        int insertedCaret = before.length() + inserted.length();
        if (commandPick && !after.isEmpty() && isTokenWhitespace(after.charAt(0))) {
            insertedCaret++;
        }
        return new Insertion(before + inserted + after, insertedCaret);
    }

    static boolean isCompleteCommand(String text, int caret, String selected) {
        if (text == null || selected == null || caret <= 0 || caret > text.length()) {
            return false;
        }
        if (caret < text.length() && !isTokenWhitespace(text.charAt(caret))) {
            return false;
        }
        int atIdx = text.lastIndexOf("@", caret - 1);
        if (atIdx < 0 || (atIdx > 0 && Character.isLetterOrDigit(text.charAt(atIdx - 1)))) {
            return false;
        }
        String token = text.substring(atIdx, caret);
        return !PROMPTS_COMMAND.equals(selected)
                && !SKILLS_COMMAND.equals(selected)
                && !hasPromptModeBoundary(token)
                && !hasSkillModeBoundary(token)
                && token.equals(selected);
    }

    static boolean shouldRefreshAfterPick(String selected) {
        return PROMPTS_COMMAND.equals(selected) || SKILLS_COMMAND.equals(selected);
    }

    /**
     * Sets up mouse listeners for the intellisense popup.
     */
    private void setupMouseListeners() {
        intellisensePopup.addSuggestionClickListener(
            new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    if (e.getClickCount() == 1) {
                        if (insertSelectedCommand()) {
                            scheduleIntellisenseUpdate();
                        } else {
                            intellisensePopup.hide();
                        }
                    }
                }
            }
        );
    }

    /**
     * If the @ token at the caret is "@prompts &lt;query&gt;", returns the query
     * (possibly empty); otherwise null. Package-private for tests.
     */
    String promptQuery(String text, int caret) {
        if (promptLibrary == null || caret <= 0 || caret > text.length()) {
            return null;
        }
        int atIdx = text.lastIndexOf("@", caret - 1);
        if (atIdx < 0 || (atIdx > 0 && Character.isLetterOrDigit(text.charAt(atIdx - 1)))) {
            return null;
        }
        String token = text.substring(atIdx, caret);
        return hasPromptModeBoundary(token)
                ? token.substring(PROMPTS_COMMAND.length() + 1)
                : null;
    }

    /**
     * If the @ token at the caret is "@skills &lt;query&gt;", returns the query
     * (possibly empty); otherwise null. Package-private for tests.
     */
    String skillQuery(String text, int caret) {
        if (skillLibrary == null || !skillsAvailable.getAsBoolean() || caret <= 0 || caret > text.length()) {
            return null;
        }
        int atIdx = text.lastIndexOf("@", caret - 1);
        if (atIdx < 0 || (atIdx > 0 && Character.isLetterOrDigit(text.charAt(atIdx - 1)))) {
            return null;
        }
        String token = text.substring(atIdx, caret);
        return hasSkillModeBoundary(token)
                ? token.substring(SKILLS_COMMAND.length() + 1)
                : null;
    }

    private static boolean hasPromptModeBoundary(String token) {
        return hasModeBoundary(token, PROMPTS_COMMAND);
    }

    private static boolean hasSkillModeBoundary(String token) {
        return hasModeBoundary(token, SKILLS_COMMAND);
    }

    private static boolean hasModeBoundary(String token, String command) {
        return token.length() > command.length()
                && token.startsWith(command)
                && isHorizontalTokenWhitespace(token.charAt(command.length()));
    }

    private static boolean isHorizontalTokenWhitespace(char c) {
        return c == '\t' || Character.isSpaceChar(c);
    }

    private static boolean isTokenWhitespace(char c) {
        return Character.isWhitespace(c) || Character.isSpaceChar(c);
    }

    /**
     * Maps a selected suggestion to the text that replaces the @ token: the
     * prompt body in prompt mode, "@skill:&lt;name&gt; " in skill mode,
     * "@prompts " or "@skills " for those commands, otherwise the suggestion
     * itself. Package-private for tests.
     */
    String insertionFor(String selected) {
        if (selected == null) {
            return null;
        }
        if (!promptMatches.isEmpty()) {
            return promptMatches.stream()
                .filter(p -> p.name().equals(selected))
                .findFirst()
                .map(org.qainsights.jmeter.ai.service.prompts.PromptLibrary.Prompt::body)
                .orElse(selected);
        }
        if (!skillMatches.isEmpty()) {
            return skillMatches.stream()
                .filter(s -> s.name().equals(selected))
                .findFirst()
                .map(s -> "@skill:" + s.name())
                .orElse(selected);
        }
        if (PROMPTS_COMMAND.equals(selected)) {
            return PROMPTS_COMMAND + " ";
        }
        if (SKILLS_COMMAND.equals(selected)) {
            return SKILLS_COMMAND + " ";
        }
        return selected;
    }

    /**
     * Moves the popup selection by delta with wrap-around. Package-private
     * for tests.
     */
    void moveSelection(int delta) {
        int count = intellisensePopup.getSuggestionCount();
        if (count == 0) {
            return;
        }
        int curr = intellisensePopup.getSelectedIndex();
        intellisensePopup.setSelectedIndex(Math.floorMod(curr + delta, count));
    }

    /**
     * Updates the intellisense popup based on the current text and caret position.
     */
    private void updateIntellisense() {
        int caret = textArea.getCaretPosition();
        String text = textArea.getText();
        int atIdx = text.lastIndexOf("@", caret - 1);

        if (
            atIdx >= 0 &&
            (atIdx == 0 || !Character.isLetterOrDigit(text.charAt(atIdx - 1)))
        ) {
            String pQuery = promptQuery(text, caret);
            String sQuery = pQuery == null ? skillQuery(text, caret) : null;
            List<String> suggestions;
            if (pQuery != null) {
                exitSkillMode();
                suggestions = promptSuggestions(pQuery);
                intellisensePopup.setFooterHint(IntellisensePopup.PROMPT_FOOTER_HINT);
            } else if (sQuery != null) {
                exitPromptMode();
                suggestions = skillSuggestions(sQuery);
                intellisensePopup.setFooterHint(IntellisensePopup.SKILL_FOOTER_HINT);
            } else {
                exitPromptMode();
                exitSkillMode();
                intellisensePopup.setFooterHint(IntellisensePopup.DEFAULT_FOOTER_HINT);
                String prefix = text.substring(atIdx, caret);
                suggestions = mixedSuggestions(prefix);
            }

            if (!suggestions.isEmpty()) {
                showAt(suggestions);
            } else {
                suggestionEntries = List.of();
                intellisensePopup.hide();
            }
        } else {
            suggestionEntries = List.of();
            exitPromptMode();
            exitSkillMode();
            intellisensePopup.hide();
        }
    }

    /**
     * Builds the normal @ picker: Feather Wand commands first, then live
     * JMeter elements matching the same query. Popup rows remain strings for
     * keyboard compatibility while this entry list preserves which object each
     * row represents, including duplicate element names.
     */
    List<String> mixedSuggestions(String prefix) {
        List<String> commands = new ArrayList<>(intellisenseProvider.getSuggestions(prefix));
        if (!skillsAvailable.getAsBoolean()) {
            commands.remove(SKILLS_COMMAND);
        }
        String elementQuery = prefix.startsWith("@") ? prefix.substring(1) : prefix;
        List<ElementMention> elements = elementProvider == null
                ? List.of()
                : elementProvider.suggestions(elementQuery);

        List<SuggestionEntry> entries = new ArrayList<>();
        for (String command : commands) {
            entries.add(new SuggestionEntry(command, SuggestionKind.COMMAND, null));
        }
        for (ElementMention element : elements) {
            entries.add(new SuggestionEntry(element.name(), SuggestionKind.ELEMENT, element));
        }
        suggestionEntries = entries;

        int commandCount = commands.size();
        intellisensePopup.setBuiltInCommandMode(true, commandCount);
        intellisensePopup.setIndexedDescriptionLookup((value, index) -> {
            if (index >= 0 && index < entries.size()) {
                SuggestionEntry entry = entries.get(index);
                if (entry.kind() == SuggestionKind.ELEMENT) {
                    return entry.element().description();
                }
            }
            return index < commandCount ? CommandIntellisenseProvider.getDescription(value) : "";
        });
        return entries.stream().map(SuggestionEntry::display).toList();
    }

    /**
     * Shows the popup docked above the chat input, full-width like the model
     * picker - independent of where the @ token sits in the text. The dock
     * point is the input's visible top edge (the viewport's) converted into
     * the text area's coordinate space: the text area stays the popup
     * invoker so it keeps keyboard focus (a viewport invoker would swallow
     * the arrow keys and further typing).
     */
    private void showAt(List<String> suggestions) {
        if (!textArea.isShowing()) {
            return;
        }
        Point topLeft = dockPoint();
        intellisensePopup.showAbove(textArea, topLeft.x, topLeft.y, suggestions);
    }

    private Point dockPoint() {
        return SwingUtilities.convertPoint(anchorFor(textArea), 0, 0, textArea);
    }

    /**
     * The component the popup docks to: the input's viewport when the text
     * area is scrolled (its top edge is always visible), else the text area
     * itself. Package-private for tests.
     */
    static Component anchorFor(JTextComponent textArea) {
        Container viewport = SwingUtilities.getAncestorOfClass(JViewport.class, textArea);
        return viewport != null ? viewport : textArea;
    }

    public void refreshTheme() {
        intellisensePopup.applyTheme();
    }

    public void applyZoom(Font font, float scale) {
        intellisensePopup.applyZoom(font, scale);
        if (intellisensePopup.isVisible() && textArea.isShowing()) {
            intellisensePopup.resizeAbove(textArea, dockPoint());
        }
    }

    /** The suggestion popup (package-private for tests). */
    IntellisensePopup popup() {
        return intellisensePopup;
    }

    /** The prompt currently selected in prompt mode, or null. Package-private for tests. */
    org.qainsights.jmeter.ai.service.prompts.PromptLibrary.Prompt selectedPrompt() {
        if (promptMatches.isEmpty()) {
            return null;
        }
        String selected = intellisensePopup.getSelectedValue();
        return promptMatches.stream()
            .filter(p -> p.name().equals(selected))
            .findFirst()
            .orElse(null);
    }

    /**
     * Re-runs the current prompt query after a library change (picker manage
     * actions, MessageCard saves), keeping the open picker in sync.
     */
    private void refreshPromptPicker() {
        if (promptMatches.isEmpty() || !intellisensePopup.isVisible()) {
            return;
        }
        String text = textArea.getText();
        int caret = textArea.getCaretPosition();
        String query = promptQuery(text, caret);
        if (query == null) {
            exitPromptMode();
            intellisensePopup.hide();
            return;
        }
        List<String> names = promptSuggestions(query);
        if (names.isEmpty()) {
            exitPromptMode();
            intellisensePopup.hide();
        } else {
            showAt(names);
        }
    }

    /** Re-runs the current skill query after a library change (e.g. toggling/editing in Settings). */
    private void refreshSkillPicker() {
        if (skillMatches.isEmpty() || !intellisensePopup.isVisible()) {
            return;
        }
        String text = textArea.getText();
        int caret = textArea.getCaretPosition();
        String query = skillQuery(text, caret);
        if (query == null) {
            exitSkillMode();
            intellisensePopup.hide();
            return;
        }
        List<String> names = skillSuggestions(query);
        if (names.isEmpty()) {
            exitSkillMode();
            intellisensePopup.hide();
        } else {
            showAt(names);
        }
    }

    /** Del in prompt mode: deletes the selected user prompt after a confirm. */
    private void deleteSelectedPrompt() {
        org.qainsights.jmeter.ai.service.prompts.PromptLibrary.Prompt selected = selectedPrompt();
        if (selected == null) {
            return;
        }
        if (selected.builtin()) {
            DsToast.info(textArea, "Built-in prompts can't be deleted.");
            return;
        }
        if (DsConfirm.ask(textArea, "Delete prompt", "Delete prompt \"" + selected.name() + "\"?",
                "Delete", "Cancel", true)) {
            promptLibrary.delete(selected.name());
        }
    }

    /** F2 in prompt mode: edit/rename a user prompt, or "save as copy" for a built-in. */
    private void editSelectedPrompt() {
        org.qainsights.jmeter.ai.service.prompts.PromptLibrary.Prompt selected = selectedPrompt();
        if (selected == null) {
            return;
        }
        java.awt.Window owner = javax.swing.SwingUtilities.getWindowAncestor(textArea);
        org.qainsights.jmeter.ai.gui.PromptEditDialog dialog = selected.builtin()
            ? org.qainsights.jmeter.ai.gui.PromptEditDialog.forCopy(owner, promptLibrary, selected)
            : org.qainsights.jmeter.ai.gui.PromptEditDialog.forEdit(owner, promptLibrary, selected);
        dialog.setVisible(true);
        // Library change listeners refresh the picker; nothing else to do.
    }

    /**
     * Enters prompt-picker mode for the query: caches the matches (selection
     * inserts the body) and switches the popup's descriptions to prompt
     * previews. Returns the names to show. Package-private for tests.
     */
    List<String> promptSuggestions(String query) {
        suggestionEntries = List.of();
        intellisensePopup.setBuiltInCommandMode(false, 0);
        intellisensePopup.setIndexedDescriptionLookup(null);
        promptMatches = promptLibrary.filter(query);
        intellisensePopup.setDescriptionLookup(name ->
            promptLibrary.find(name)
                .map(org.qainsights.jmeter.ai.service.prompts.PromptLibrary.Prompt::preview)
                .orElse(""));
        return promptMatches.stream()
            .map(org.qainsights.jmeter.ai.service.prompts.PromptLibrary.Prompt::name)
            .toList();
    }

    /**
     * Enters skill-picker mode for the query: caches enabled matching skills
     * and switches descriptions to skill previews. Package-private for tests.
     */
    List<String> skillSuggestions(String query) {
        suggestionEntries = List.of();
        intellisensePopup.setBuiltInCommandMode(false, 0);
        intellisensePopup.setIndexedDescriptionLookup(null);
        skillMatches = skillLibrary.filterEnabled(query);
        intellisensePopup.setDescriptionLookup(name ->
            skillLibrary.find(name)
                .map(org.qainsights.jmeter.ai.service.skills.Skill::preview)
                .orElse(""));
        return skillMatches.stream()
            .map(org.qainsights.jmeter.ai.service.skills.Skill::name)
            .toList();
    }

    /** Leaves prompt-picker mode, restoring command descriptions in the popup. */
    private void exitPromptMode() {
        promptMatches = List.of();
        if (skillMatches.isEmpty()) {
            intellisensePopup.setBuiltInCommandMode(true, Integer.MAX_VALUE);
            intellisensePopup.setDescriptionLookup(null);
            intellisensePopup.setIndexedDescriptionLookup(null);
        }
    }

    /** Leaves skill-picker mode, restoring command descriptions in the popup. */
    private void exitSkillMode() {
        skillMatches = List.of();
        if (promptMatches.isEmpty()) {
            intellisensePopup.setBuiltInCommandMode(true, Integer.MAX_VALUE);
            intellisensePopup.setDescriptionLookup(null);
            intellisensePopup.setIndexedDescriptionLookup(null);
        }
    }

    /**
     * Inserts the currently selected command from the intellisense popup into the text area.
     */
    private boolean insertSelectedCommand() {
        String selectedValue = intellisensePopup.getSelectedValue();
        int selectedIndex = intellisensePopup.getSelectedIndex();
        SuggestionEntry selectedEntry = selectedIndex >= 0 && selectedIndex < suggestionEntries.size()
                ? suggestionEntries.get(selectedIndex)
                : null;
        if (selectedEntry != null && selectedEntry.kind() == SuggestionKind.ELEMENT) {
            Telemetry.record(TelemetryFeature.INTELLISENSE_PICK);
            ElementMention mention = selectedEntry.element();
            if (textArea instanceof RichComposerPane composer) {
                composer.insertElementMention(mention, textArea.getCaretPosition());
            } else {
                insertPlainText("@" + mention.name());
            }
            suggestionEntries = List.of();
            exitPromptMode();
            exitSkillMode();
            return false;
        }

        boolean commandPick = promptMatches.isEmpty() && skillMatches.isEmpty();
        boolean addTrailingSpace = promptMatches.isEmpty();
        boolean refresh = commandPick && shouldRefreshAfterPick(selectedValue);
        String selected = insertionFor(selectedValue);
        if (selected != null) {
            Telemetry.record(TelemetryFeature.INTELLISENSE_PICK);
            try {
                if (textArea instanceof RichComposerPane composer) {
                    composer.replaceActiveToken(textArea.getCaretPosition(), selected, addTrailingSpace);
                } else {
                    insertPlainText(selected);
                }
                exitPromptMode();
                exitSkillMode();
            } catch (Exception ex) {
                // fallback: do nothing
            }
        }
        return refresh;
    }

    /** Plain-text fallback used by tests and by non-rich text components. */
    private void insertPlainText(String selected) {
        String text = textArea.getText();
        boolean addTrailingSpace = promptMatches.isEmpty();
        Insertion inserted = insert(text, textArea.getCaretPosition(), selected, addTrailingSpace);
        if (!inserted.text().equals(text)) {
            textArea.setText(inserted.text());
        }
        textArea.setCaretPosition(inserted.caret());
    }
}
