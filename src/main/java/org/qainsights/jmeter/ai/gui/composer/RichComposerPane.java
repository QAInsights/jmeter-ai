package org.qainsights.jmeter.ai.gui.composer;

import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.KeyStroke;
import javax.swing.JTextPane;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.UndoableEditListener;
import javax.swing.text.AttributeSet;
import javax.swing.text.BadLocationException;
import javax.swing.text.Document;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import javax.swing.undo.CompoundEdit;
import javax.swing.undo.UndoManager;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.intellisense.ElementMention;
import org.qainsights.jmeter.ai.utils.Constants;

/**
 * Composer editor with deterministic plaintext semantics and rich inline
 * objects. GitHub/GitLab links and JMeter element mentions are embedded as
 * single-position document objects, which makes deletion and caret movement
 * behave atomically while {@link #serializedText()} reconstructs the exact
 * context sent to the model.
 */
public class RichComposerPane extends JTextPane {

    private static final String GLUE_SPACE_ATTRIBUTE = "featherwand-glue-space";

    private final int minimumRows;
    private final int maximumRows;
    private final int columns;
    private String placeholder = "";
    private String suggestion = "";
    private String status = "";
    private char suppressTypedChar;
    private boolean transforming;
    private boolean tokenizeScheduled;
    private int lastInsertEnd = -1;
    private Runnable contentResizeListener = () -> { };
    private Function<String, Optional<ElementMention>> exactMentionResolver;
    private Consumer<ComposerToken> tokenClickHandler;
    private final UndoManager draftHistory = new UndoManager();
    private CompoundEdit compoundEdit;
    private final UndoableEditListener recordDraftEdit = event -> {
        if (compoundEdit != null) {
            compoundEdit.addEdit(event.getEdit());
        } else {
            draftHistory.addEdit(event.getEdit());
        }
    };
    private final DocumentListener draftChanges = new DocumentListener() {
        @Override
        public void insertUpdate(DocumentEvent event) {
            if (!transforming) {
                lastInsertEnd = event.getOffset() + event.getLength();
            }
            contentChanged();
        }

        @Override
        public void removeUpdate(DocumentEvent event) {
            contentChanged();
        }

        @Override
        public void changedUpdate(DocumentEvent event) {
            // Attribute-only changes do not alter the plaintext/token boundary.
        }
    };

    public RichComposerPane(int rows, int columns) {
        this(rows, rows, columns);
    }

    public RichComposerPane(int minimumRows, int maximumRows, int columns) {
        this.minimumRows = Math.max(1, minimumRows);
        this.maximumRows = Math.max(this.minimumRows, maximumRows);
        this.columns = columns;
        getInputMap().put(
                javax.swing.KeyStroke.getKeyStroke(
                        java.awt.event.KeyEvent.VK_ENTER,
                        java.awt.event.KeyEvent.SHIFT_DOWN_MASK),
                "insert-break");
        getDocument().addDocumentListener(draftChanges);
        getDocument().addUndoableEditListener(recordDraftEdit);
        addPropertyChangeListener("document", event -> {
            Document previous = (Document) event.getOldValue();
            if (previous != null) {
                previous.removeDocumentListener(draftChanges);
                previous.removeUndoableEditListener(recordDraftEdit);
            }
            discardUndoHistory();
            getDocument().addDocumentListener(draftChanges);
            getDocument().addUndoableEditListener(recordDraftEdit);
        });
        setUndoRedoFallbacks(null, null);
        addHierarchyListener(event -> {
            if ((event.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED) != 0) {
                describe();
            }
        });
    }

    private void contentChanged() {
        if (getDocument().getLength() > 0) {
            setSuggestion(null);
        }
        revalidate();
        repaint();
        contentResizeListener.run();
        scheduleTokenize();
    }

    public void setUndoRedoFallbacks(Action undo, Action redo) {
        bindHistoryAction(Constants.UNDO_KEY_STROKE, "undoDraft", true, undo);
        bindHistoryAction(Constants.REDO_KEY_STROKE, "redoDraft", false, redo);
    }

    private void bindHistoryAction(KeyStroke shortcut, String name, boolean undo, Action fallback) {
        getInputMap().put(shortcut, name);
        getActionMap().put(name, new AbstractAction() {
            private boolean hasDraftEdit() {
                return undo ? draftHistory.canUndo() : draftHistory.canRedo();
            }

            @Override
            public boolean isEnabled() {
                return RichComposerPane.this.isEnabled()
                        && (hasDraftEdit() || (fallback != null && fallback.isEnabled()));
            }

            @Override
            public void actionPerformed(ActionEvent event) {
                if (!hasDraftEdit()) {
                    if (fallback != null && fallback.isEnabled()) {
                        fallback.actionPerformed(event);
                    }
                    return;
                }
                // Restoring the draft must not immediately re-tokenize an undone pill.
                tokenizeScheduled = false;
                lastInsertEnd = -1;
                transforming = true;
                try {
                    if (undo) {
                        draftHistory.undo();
                    } else {
                        draftHistory.redo();
                    }
                } finally {
                    transforming = false;
                }
            }
        });
    }

    public void discardUndoHistory() {
        draftHistory.discardAllEdits();
        tokenizeScheduled = false;
        lastInsertEnd = -1;
    }

    private boolean beginCompoundEdit() {
        if (compoundEdit != null) {
            return false;
        }
        compoundEdit = new CompoundEdit();
        return true;
    }

    private void endCompoundEdit(boolean started) {
        if (started) {
            CompoundEdit completed = compoundEdit;
            compoundEdit = null;
            completed.end();
            if (completed.isSignificant()) {
                draftHistory.addEdit(completed);
            }
        }
    }

    public String getPlaceholder() {
        return placeholder;
    }

    public void setPlaceholder(String placeholder) {
        this.placeholder = placeholder == null ? "" : placeholder;
        repaint();
    }

    /** The message offered in the empty composer, accepted with Tab or Right arrow; blank for none. */
    public void setSuggestion(String suggestion) {
        String offered = suggestion == null ? "" : suggestion.strip();
        if (offered.equals(this.suggestion)) {
            return;
        }
        this.suggestion = offered;
        describe();
        repaint();
    }

    /**
     * What the chat is doing, blank for nothing. Swing has no live regions, so screen readers hear it from the
     * message box, which keeps the focus while a reply is written.
     */
    public void setStatus(String status) {
        String next = status == null ? "" : status.strip();
        if (!next.equals(this.status)) {
            this.status = next;
            describe();
        }
    }

    /** Waits until the box is on screen, because Java can't describe a text box that isn't. */
    private void describe() {
        if (javax.swing.SwingUtilities.getWindowAncestor(this) == null || !isShowing()) {
            return;
        }
        String offer = suggestion.isEmpty() ? "" : "Suggested message: " + suggestion + ". Press Tab to use it.";
        // Not null, which Java replaces with "text/plain".
        getAccessibleContext().setAccessibleDescription((status + " " + offer).strip());
    }

    public String getSuggestion() {
        return suggestion;
    }

    private boolean suggestionShown() {
        return !suggestion.isEmpty() && isEnabled() && isEditable() && getDocument().getLength() == 0;
    }

    @Override
    protected void processKeyEvent(KeyEvent event) {
        if (suppressTypedChar != 0) {
            char expected = suppressTypedChar;
            suppressTypedChar = 0;
            if (event.getID() == KeyEvent.KEY_TYPED && event.getKeyChar() == expected) {
                event.consume();
                return;
            }
        }
        if (event.getID() == KeyEvent.KEY_PRESSED && event.getModifiersEx() == 0 && suggestionShown()) {
            int key = event.getKeyCode();
            if (key == KeyEvent.VK_TAB || key == KeyEvent.VK_RIGHT) {
                if (key == KeyEvent.VK_TAB) {
                    suppressTypedChar = '\t';
                }
                String accepted = suggestion;
                setSuggestion(null);
                setText(accepted);
                setCaretPosition(getDocument().getLength());
                event.consume();
                return;
            }
            if (key == KeyEvent.VK_ESCAPE) {
                setSuggestion(null);
                event.consume();
                return;
            }
        }
        super.processKeyEvent(event);
        // A handled Shift+Space press can still produce a separate typed space in the editor.
        if (event.isConsumed() && event.getID() == KeyEvent.KEY_PRESSED
                && event.getKeyCode() == KeyEvent.VK_SPACE && event.isShiftDown()) {
            suppressTypedChar = ' ';
        }
    }

    public void setExactMentionResolver(Function<String, Optional<ElementMention>> resolver) {
        this.exactMentionResolver = resolver;
    }

    /** Called when document content may change the editor's preferred height. */
    public void setContentResizeListener(Runnable listener) {
        contentResizeListener = listener == null ? () -> { } : listener;
    }

    public void setTokenClickHandler(Consumer<ComposerToken> handler) {
        this.tokenClickHandler = handler;
    }

    @Override
    public void setFont(Font font) {
        super.setFont(font);
        updateTokenFonts();
    }

    @Override
    public void setText(String text) {
        boolean started = beginCompoundEdit();
        try {
            super.setText(text);
            tokenizeLinks(true);
        } finally {
            endCompoundEdit(started);
        }
    }

    @Override
    public void paste() {
        boolean started = beginCompoundEdit();
        try {
            super.paste();
        } finally {
            endCompoundEdit(started);
        }
    }

    @Override
    public void replaceSelection(String content) {
        boolean started = beginCompoundEdit();
        try {
            super.replaceSelection(content);
        } finally {
            endCompoundEdit(started);
        }
    }

    @Override
    public Dimension getPreferredSize() {
        Dimension preferred = super.getPreferredSize();
        Font font = getFont();
        if (font == null) {
            return preferred;
        }
        FontMetrics metrics = getFontMetrics(font);
        Insets insets = getInsets();
        int width = columns * Math.max(1, metrics.charWidth('m')) + insets.left + insets.right;
        return new Dimension(
                Math.max(preferred.width, width),
                Math.max(preferred.height, preferredMinimumHeight()));
    }


    /** Minimum empty-editor height, before the draft starts growing. */
    public int preferredMinimumHeight() {
        return preferredHeightForRows(minimumRows);
    }

    /** Maximum height reserved for the visible composer viewport before scrolling. */
    public int preferredViewportHeight() {
        return preferredHeightForRows(maximumRows);
    }

    private int preferredHeightForRows(int rowCount) {
        Font font = getFont();
        if (font == null) {
            return rowCount * 22;
        }
        FontMetrics metrics = getFontMetrics(font);
        Insets insets = getInsets();
        return rowCount * Math.max(metrics.getHeight(), 22) + insets.top + insets.bottom;
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        boolean suggesting = suggestionShown();
        if (!getText().isEmpty() || (placeholder.isEmpty() && !suggesting)) {
            return;
        }
        Graphics2D g2 = (Graphics2D) graphics.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                    RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(ThemeColors.secondaryText(ThemeColors.elevatedSurface()));
            g2.setFont(getFont().deriveFont(Font.PLAIN));
            Insets insets = getInsets();
            FontMetrics metrics = g2.getFontMetrics();
            int available = getWidth() - insets.left - insets.right;
            int baseline = insets.top + metrics.getAscent();
            if (!suggesting) {
                g2.drawString(fit(placeholder, metrics, available), insets.left, baseline);
                return;
            }
            Font keyFont = getFont().deriveFont(Font.PLAIN, getFont().getSize2D() * 0.85f);
            FontMetrics keyMetrics = g2.getFontMetrics(keyFont);
            int keyWidth = keyMetrics.stringWidth(ACCEPT_KEY) + 10;
            List<String> lines = wrap(suggestion, metrics, available, available - keyWidth - 8, minimumRows);
            for (String line : lines) {
                g2.drawString(line, insets.left, baseline);
                baseline += metrics.getHeight();
            }
            baseline -= metrics.getHeight();
            int keyX = insets.left + metrics.stringWidth(lines.get(lines.size() - 1)) + 8;
            int keyHeight = keyMetrics.getHeight() + 2;
            int keyY = baseline - metrics.getAscent() + (metrics.getHeight() - keyHeight) / 2;
            g2.drawRoundRect(keyX, keyY, keyWidth, keyHeight, 6, 6);
            g2.setFont(keyFont);
            g2.drawString(ACCEPT_KEY, keyX + 5, keyY + 1 + keyMetrics.getAscent());
        } finally {
            g2.dispose();
        }
    }

    private static final String ACCEPT_KEY = "Tab";

    private static String fit(String text, FontMetrics metrics, int available) {
        String shown = text;
        if (available > 0 && metrics.stringWidth(shown) > available) {
            while (shown.length() > 1 && metrics.stringWidth(shown + "\u2026") > available) {
                shown = shown.substring(0, shown.length() - 1);
            }
            shown = shown.stripTrailing() + "\u2026";
        }
        return shown;
    }

    /** Word-wraps {@code text} to at most {@code maxLines}; the last line is narrower and ends with an ellipsis if cut. */
    static List<String> wrap(String text, FontMetrics metrics, int width, int lastLineWidth, int maxLines) {
        List<String> lines = new ArrayList<>();
        String rest = text;
        while (lines.size() < maxLines - 1 && metrics.stringWidth(rest) > lastLineWidth) {
            int cut = 0;
            for (int i = 1; i <= rest.length(); i++) {
                if (metrics.stringWidth(rest.substring(0, i)) > width) {
                    break;
                }
                if (i == rest.length() || rest.charAt(i) == ' ') {
                    cut = i;
                }
            }
            if (cut == 0 || cut == rest.length()) {
                break;
            }
            lines.add(rest.substring(0, cut));
            rest = rest.substring(cut).stripLeading();
        }
        lines.add(fit(rest, metrics, lastLineWidth));
        return lines;
    }

    /**
     * Replaces the active @ token while preserving all rich objects elsewhere
     * in the document. Mirrors the plain-text insertion semantics used by the
     * command and prompt pickers.
     */
    public int replaceActiveToken(int caret, String insertion, boolean commandPick) {
        if (insertion == null) {
            return Math.max(0, Math.min(caret, getDocument().getLength()));
        }
        boolean started = beginCompoundEdit();
        try {
            Document document = getDocument();
            String text = document.getText(0, document.getLength());
            TokenSpan span = activeTokenSpan(text, caret);
            if (span == null) {
                return Math.max(0, Math.min(caret, document.getLength()));
            }
            String after = text.substring(span.end());
            String inserted = insertion;
            if (commandPick) {
                inserted = inserted.stripTrailing();
                if (after.isEmpty() || !isSeparator(after.charAt(0))) {
                    inserted += " ";
                }
            }
            transforming = true;
            document.remove(span.start(), span.end() - span.start());
            document.insertString(span.start(), inserted, null);
            int newCaret = span.start() + inserted.length();
            if (commandPick && !after.isEmpty() && isSeparator(after.charAt(0))) {
                newCaret++;
            }
            setCaretPosition(Math.min(newCaret, document.getLength()));
            return getCaretPosition();
        } catch (BadLocationException e) {
            return getCaretPosition();
        } finally {
            transforming = false;
            endCompoundEdit(started);
        }
    }

    /** Inserts an element mention as an atomic inline pill at the active @ token. */
    public void insertElementMention(ElementMention mention, int caret) {
        try {
            Document document = getDocument();
            String text = document.getText(0, document.getLength());
            TokenSpan span = activeTokenSpan(text, caret);
            if (span == null) {
                return;
            }
            boolean whitespaceAlreadyAfter = span.end() < text.length()
                    && isSeparator(text.charAt(span.end()));
            insertElementMentionRange(span.start(), span.end(), mention, whitespaceAlreadyAfter ? null : " ");
        } catch (BadLocationException e) {
            // The document changed under the caret; leaving the typed text intact is safest.
        }
    }

    /** Inserts an element mention as an atomic inline pill replacing the current selection or at the caret. */
    public void insertElementMentionAtCaret(ElementMention mention) {
        if (mention == null) {
            return;
        }
        try {
            Document document = getDocument();
            String text = document.getText(0, document.getLength());
            int start = Math.max(0, Math.min(getSelectionStart(), getSelectionEnd()));
            int end = Math.min(text.length(), Math.max(getSelectionStart(), getSelectionEnd()));
            boolean needsLeadingSpace = start > 0 && !isSeparator(text.charAt(start - 1));
            if (needsLeadingSpace) {
                document.insertString(start, " ", null);
                start++;
                end++;
                text = document.getText(0, document.getLength());
            }
            boolean whitespaceAlreadyAfter = end < text.length()
                    && isSeparator(text.charAt(end));
            insertElementMentionRange(start, end, mention, whitespaceAlreadyAfter ? null : " ");
        } catch (BadLocationException e) {
            // The document changed under the caret; leaving the typed text intact is safest.
        }
    }

    /** Converts pasted or programmatically set links, including a link at the document end. */
    public void tokenizePastedLinks() {
        tokenizeLinks(true);
    }

    /** Number of embedded rich token objects, exposed for focused tests. */
    public int tokenCount() {
        return tokens().size();
    }

    /** Embedded token models in document order, exposed for focused tests. */
    public List<ComposerToken> tokens() {
        List<ComposerToken> tokens = new java.util.ArrayList<>();
        Document document = getDocument();
        for (int i = 0; i < document.getLength(); i++) {
            TokenPill pill = tokenAt(i);
            if (pill != null) {
                tokens.add(pill.token());
            }
        }
        return tokens;
    }

    /**
     * Reconstructs the submitted prompt. Inline token objects occupy one
     * document position visually, but serialize back to their full URL or
     * structured JMeter element context here.
     */
    public String serializedText() {
        StringBuilder serialized = new StringBuilder();
        try {
            Document document = getDocument();
            String text = document.getText(0, document.getLength());
            for (int i = 0; i < text.length(); i++) {
                TokenPill pill = tokenAt(i);
                if (pill != null) {
                    serialized.append(pill.token().serialized());
                } else {
                    serialized.append(externalChar(i, text.charAt(i)));
                }
            }
        } catch (BadLocationException e) {
            return getText();
        }
        return serialized.toString();
    }



    /** User-facing plaintext for transcript display: links stay intact and mentions use @name. */
    public String displayText() {
        StringBuilder display = new StringBuilder();
        try {
            Document document = getDocument();
            String text = document.getText(0, document.getLength());
            for (int i = 0; i < text.length(); i++) {
                TokenPill pill = tokenAt(i);
                display.append(pill != null ? pill.token().copyText() : externalChar(i, text.charAt(i)));
            }
        } catch (BadLocationException e) {
            return getText();
        }
        return display.toString();
    }

    /** Copies rich selections as their deterministic plaintext, never object replacement characters. */
    @Override
    public void copy() {
        copySelection(false);
    }

    /** Cuts rich selections as deterministic plaintext while preserving atomic token deletion. */
    @Override
    public void cut() {
        copySelection(true);
    }

    private void copySelection(boolean removeSelection) {
        int start = getSelectionStart();
        int end = getSelectionEnd();
        if (start == end) {
            return;
        }
        String serialized = serializedRange(start, end);
        try {
            java.awt.Toolkit.getDefaultToolkit().getSystemClipboard().setContents(
                    new java.awt.datatransfer.StringSelection(serialized), null);
            if (removeSelection) {
                getDocument().remove(start, end - start);
            }
        } catch (IllegalStateException | BadLocationException e) {
            // Clipboard unavailable or selection changed; leave the document untouched.
        }
    }

    private String serializedRange(int start, int end) {
        StringBuilder serialized = new StringBuilder();
        try {
            Document document = getDocument();
            int boundedEnd = Math.min(end, document.getLength());
            String text = document.getText(0, document.getLength());
            for (int i = Math.max(0, start); i < boundedEnd; i++) {
                TokenPill pill = tokenAt(i);
                serialized.append(pill != null ? pill.token().copyText() : externalChar(i, text.charAt(i)));
            }
        } catch (BadLocationException e) {
            return getSelectedText() == null ? "" : getSelectedText();
        }
        return serialized.toString();
    }

    private void insertElementMentionRange(
            int start, int end, ElementMention mention, String trailingWhitespace)
            throws BadLocationException {
        StyledDocument document = getStyledDocument();
        boolean started = beginCompoundEdit();
        transforming = true;
        try {
            document.remove(start, end - start);
            TokenPill pill = new TokenPill(
                    ComposerToken.element(mention), TokenPill.pillFont(getFont()), this::handleTokenClick);
            SimpleAttributeSet attributes = new SimpleAttributeSet();
            StyleConstants.setComponent(attributes, pill);
            document.insertString(start, "\uFFFC", attributes);
            glueTokenToPreviousWord(document, start);
            int caret = start + 1;
            if (trailingWhitespace != null) {
                document.insertString(caret, trailingWhitespace, null);
            }
            caret++;
            setCaretPosition(Math.min(caret, document.getLength()));
        } finally {
            transforming = false;
            endCompoundEdit(started);
        }
    }

    private void tokenizeLinks(boolean includeEndToken) {
        if (transforming) {
            return;
        }
        boolean started = beginCompoundEdit();
        try {
            StyledDocument document = getStyledDocument();
            String text = document.getText(0, document.getLength());
            List<LinkTokenFactory.LinkMatch> matches = LinkTokenFactory.find(text, includeEndToken);
            if (matches.isEmpty()) {
                return;
            }

            int originalCaret = getCaretPosition();
            int adjustedCaret = originalCaret;
            for (LinkTokenFactory.LinkMatch match : matches) {
                int rawLength = match.rawEnd() - match.start();
                int replacementLength = 1 + match.trailing().length();
                int delta = replacementLength - rawLength;
                if (match.rawEnd() <= originalCaret) {
                    adjustedCaret += delta;
                } else if (match.start() < originalCaret) {
                    adjustedCaret = match.start() + replacementLength;
                }
            }

            transforming = true;
            for (int i = matches.size() - 1; i >= 0; i--) {
                LinkTokenFactory.LinkMatch match = matches.get(i);
                if (overlapsToken(match.start(), match.rawEnd())) {
                    continue;
                }
                document.remove(match.start(), match.rawEnd() - match.start());
                TokenPill pill = new TokenPill(
                        match.token(), TokenPill.pillFont(getFont()), this::handleTokenClick);
                SimpleAttributeSet attributes = new SimpleAttributeSet();
                StyleConstants.setComponent(attributes, pill);
                document.insertString(match.start(), "\uFFFC", attributes);
                glueTokenToPreviousWord(document, match.start());
                if (!match.trailing().isEmpty()) {
                    document.insertString(match.start() + 1, match.trailing(), null);
                }
            }
            setCaretPosition(Math.max(0, Math.min(adjustedCaret, document.getLength())));
        } catch (BadLocationException e) {
            // A concurrent edit invalidated the offsets; the next document event retries.
        } finally {
            transforming = false;
            endCompoundEdit(started);
        }
    }

    private boolean overlapsToken(int start, int end) {
        for (int i = start; i < end; i++) {
            if (tokenAt(i) != null) {
                return true;
            }
        }
        return false;
    }

    /**
     * Uses a visual non-breaking space before a pill so Swing wraps the pill
     * together with its preceding word instead of orphaning that word at the
     * end of a line. External text methods normalize it back to a plain space.
     */
    private static void glueTokenToPreviousWord(StyledDocument document, int tokenStart)
            throws BadLocationException {
        if (tokenStart > 0 && " ".equals(document.getText(tokenStart - 1, 1))) {
            AttributeSet originalAttributes = document.getCharacterElement(tokenStart - 1).getAttributes();
            document.remove(tokenStart - 1, 1);
            SimpleAttributeSet glueAttributes = new SimpleAttributeSet(originalAttributes);
            glueAttributes.addAttribute(GLUE_SPACE_ATTRIBUTE, Boolean.TRUE);
            document.insertString(tokenStart - 1, "\u00A0", glueAttributes);
        }
    }

    private char externalChar(int offset, char c) {
        if (c != '\u00A0') {
            return c;
        }
        Object glue = getStyledDocument().getCharacterElement(offset).getAttributes()
                .getAttribute(GLUE_SPACE_ATTRIBUTE);
        return glue == Boolean.TRUE ? ' ' : c;
    }

    private static boolean isSeparator(char c) {
        return Character.isWhitespace(c) || Character.isSpaceChar(c);
    }

    private TokenPill tokenAt(int offset) {
        if (offset < 0 || offset >= getDocument().getLength()) {
            return null;
        }
        AttributeSet attributes = getStyledDocument().getCharacterElement(offset).getAttributes();
        Object component = attributes.getAttribute(StyleConstants.ComponentAttribute);
        return component instanceof TokenPill pill ? pill : null;
    }

    private void scheduleTokenize() {
        if (transforming || tokenizeScheduled) {
            return;
        }
        tokenizeScheduled = true;
        javax.swing.SwingUtilities.invokeLater(() -> {
            if (!tokenizeScheduled) {
                return;
            }
            tokenizeScheduled = false;
            tokenizeLinks(false);
            autoTokenizeExactMention();
        });
    }

    private void autoTokenizeExactMention() {
        if (transforming || exactMentionResolver == null) {
            return;
        }
        try {
            Document document = getDocument();
            int caret = getCaretPosition();
            int insertionEnd = lastInsertEnd;
            lastInsertEnd = -1;
            if (insertionEnd <= 1 || insertionEnd > document.getLength()) {
                insertionEnd = caret;
            }
            if (insertionEnd <= 1 || insertionEnd > document.getLength()) {
                return;
            }
            final int editEnd = insertionEnd;
            String text = document.getText(0, document.getLength());
            if (!isSeparator(text.charAt(editEnd - 1))) {
                return;
            }
            int atIndex = text.lastIndexOf('@', editEnd - 2);
            if (atIndex < 0 || (atIndex > 0 && Character.isLetterOrDigit(text.charAt(atIndex - 1)))) {
                return;
            }
            String typed = text.substring(atIndex + 1, editEnd - 1);
            exactMentionResolver.apply(typed).ifPresent(mention -> {
                try {
                    insertElementMentionRange(atIndex, editEnd, mention, text.substring(editEnd - 1, editEnd));
                } catch (BadLocationException e) {
                    // Keep the typed mention unchanged if the document moved underneath us.
                }
            });
        } catch (BadLocationException e) {
            // Ignore concurrent document mutation.
        }
    }

    private void handleTokenClick(ComposerToken token) {
        if (tokenClickHandler != null && token != null) {
            tokenClickHandler.accept(token);
        }
    }

    private void updateTokenFonts() {
        Document document = getDocument();
        if (document == null) {
            return;
        }
        Font pillFont = TokenPill.pillFont(getFont());
        java.util.Set<TokenPill> seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (int i = 0; i < document.getLength(); i++) {
            TokenPill pill = tokenAt(i);
            if (pill != null && seen.add(pill)) {
                pill.setFont(pillFont);
            }
        }
    }

    private static TokenSpan activeTokenSpan(String text, int caret) {
        int position = Math.max(0, Math.min(caret, text.length()));
        int atIndex = text.lastIndexOf('@', position - 1);
        if (atIndex < 0) {
            return null;
        }
        int end = position;
        while (end < text.length() && !isSeparator(text.charAt(end))) {
            end++;
        }
        return new TokenSpan(atIndex, end);
    }

    private record TokenSpan(int start, int end) {
    }
}
