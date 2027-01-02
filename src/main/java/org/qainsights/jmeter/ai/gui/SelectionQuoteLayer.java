package org.qainsights.jmeter.ai.gui;

import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.event.AWTEventListener;
import java.awt.event.HierarchyEvent;
import java.awt.event.HierarchyListener;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.geom.Rectangle2D;
import java.net.URL;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import javax.swing.ImageIcon;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.event.CaretListener;
import javax.swing.event.ChangeListener;
import javax.swing.text.BadLocationException;
import javax.swing.text.Element;
import javax.swing.text.JTextComponent;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Transparent layer over the transcript that floats an "Ask about this" button next to selected
 * chat text. Clicking it hands the selection to the quote handler.
 * <p>
 * It watches AWT events rather than adding listeners to each message, because markdown re-renders
 * replace the text components (code blocks, notes) at any time.
 */
final class SelectionQuoteLayer extends JPanel {

    static final String LABEL = "Ask about this";

    private static final Logger log = LoggerFactory.getLogger(SelectionQuoteLayer.class);

    private final JScrollPane scrollPane;
    private final QuietButton button = new QuietButton(LABEL, QuietButton.Kind.OUTLINED).compact();
    private final AWTEventListener events = this::handleEvent;
    private final ChangeListener scrolled = event -> reposition();
    private final CaretListener collapsed = event -> {
        if (event.getDot() == event.getMark()) {
            dismiss();
        }
    };
    private final HierarchyListener removed = this::sourceHierarchyChanged;
    private Consumer<String> handler;
    private BooleanSupplier available = () -> false;
    private JTextComponent source;
    /** Where the mouse selection ended, in source coordinates; null for keyboard selections. */
    private Point releasePoint;

    SelectionQuoteLayer(JScrollPane scrollPane) {
        this.scrollPane = scrollPane;
        setLayout(null);
        setOpaque(false);
        URL mark = SelectionQuoteLayer.class.getResource("/org/qainsights/jmeter/ai/featherwand-16x16.png");
        if (mark != null) {
            button.setIcon(new ImageIcon(mark));
            button.setIconTextGap(UiTokens.SPACE_1);
        }
        button.setToolTipText("Quote the selected text in your message");
        // A focusable button would take focus from the selected text before the click lands.
        button.setFocusable(false);
        button.setVisible(false);
        button.addActionListener(event -> quoteSelection());
        add(button);
    }

    /**
     * @param handler   receives the selected text when the button is clicked
     * @param available false while the chat input cannot take text, which hides the button
     */
    void setHandler(Consumer<String> handler, BooleanSupplier available) {
        this.handler = handler;
        this.available = available;
    }

    QuietButton button() {
        return button;
    }

    @Override
    public void addNotify() {
        super.addNotify();
        Toolkit.getDefaultToolkit().addAWTEventListener(events,
                AWTEvent.MOUSE_EVENT_MASK | AWTEvent.KEY_EVENT_MASK);
        scrollPane.getViewport().addChangeListener(scrolled);
    }

    @Override
    public void removeNotify() {
        Toolkit.getDefaultToolkit().removeAWTEventListener(events);
        scrollPane.getViewport().removeChangeListener(scrolled);
        dismiss();
        super.removeNotify();
    }

    /** Lets every event outside the button fall through to the transcript. */
    @Override
    public boolean contains(int x, int y) {
        return button.isVisible() && button.getBounds().contains(x, y);
    }

    @Override
    public void doLayout() {
        reposition();
    }

    private void handleEvent(AWTEvent event) {
        if (event instanceof MouseEvent mouse) {
            if (mouse.getID() == MouseEvent.MOUSE_PRESSED && mouse.getSource() != button) {
                dismiss();
            } else if (mouse.getID() == MouseEvent.MOUSE_RELEASED && SwingUtilities.isLeftMouseButton(mouse)) {
                offerLater(mouse.getSource(), mouse.getPoint());
            }
        } else if (event instanceof KeyEvent key && key.getID() == KeyEvent.KEY_RELEASED) {
            if (key.getKeyCode() == KeyEvent.VK_ESCAPE) {
                dismiss();
            } else if (key.isShiftDown() && key.isActionKey()
                    || key.getKeyCode() == KeyEvent.VK_A && (key.isControlDown() || key.isMetaDown())) {
                offerLater(key.getSource(), null);
            }
        }
    }

    private void offerLater(Object origin, Point point) {
        if (handler != null && origin instanceof JTextComponent text && !text.isEditable()
                && SwingUtilities.isDescendingFrom(text, scrollPane)) {
            // The listener runs before the component has applied the event to its selection.
            SwingUtilities.invokeLater(() -> offer(text, point));
        }
    }

    private void offer(JTextComponent text, Point point) {
        dismiss();
        if (!available.getAsBoolean() || selectedText(text).isBlank()) {
            return;
        }
        source = text;
        releasePoint = point;
        source.addCaretListener(collapsed);
        source.addHierarchyListener(removed);
        reposition();
    }

    private void sourceHierarchyChanged(HierarchyEvent event) {
        if ((event.getChangeFlags() & HierarchyEvent.PARENT_CHANGED) != 0
                && source != null && !SwingUtilities.isDescendingFrom(source, scrollPane)) {
            dismiss();
        }
    }

    private void dismiss() {
        if (source != null) {
            source.removeCaretListener(collapsed);
            source.removeHierarchyListener(removed);
            source = null;
        }
        if (button.isVisible()) {
            button.setVisible(false);
            repaint();
        }
    }

    /** Places the button above the selection, or below it when there is no room. */
    private void reposition() {
        if (source == null) {
            return;
        }
        if (!SwingUtilities.isDescendingFrom(source, scrollPane)) {
            dismiss();
            return;
        }
        Rectangle start = viewOf(source.getSelectionStart());
        Rectangle end = viewOf(source.getSelectionEnd());
        Component viewport = scrollPane.getViewport();
        Rectangle visible = SwingUtilities.convertRectangle(viewport.getParent(), viewport.getBounds(), this);
        if (start == null || end == null
                || end.y + end.height < visible.y || start.y > visible.y + visible.height) {
            button.setVisible(false);
            return;
        }
        Dimension size = button.getPreferredSize();
        int anchorX = releasePoint == null
                ? start.x
                : SwingUtilities.convertPoint(source, releasePoint, this).x;
        int x = Math.max(visible.x, Math.min(anchorX - size.width / 2, visible.x + visible.width - size.width));
        int y = start.y - size.height - UiTokens.SPACE_1;
        if (y < visible.y) {
            y = end.y + end.height + UiTokens.SPACE_1;
            if (y + size.height > visible.y + visible.height) {
                y = visible.y + UiTokens.SPACE_1;
            }
        }
        button.setBounds(x, y, size.width, size.height);
        button.setVisible(true);
        repaint();
    }

    private Rectangle viewOf(int offset) {
        try {
            Rectangle2D view = source.modelToView2D(offset);
            return view == null ? null : SwingUtilities.convertRectangle(source, view.getBounds(), this);
        } catch (BadLocationException e) {
            log.debug("Selection moved before the quote button was placed", e);
            return null;
        }
    }

    private void quoteSelection() {
        if (source == null || !available.getAsBoolean()) {
            dismiss();
            return;
        }
        JTextComponent from = source;
        String text = selectedText(from);
        dismiss();
        // Collapsing the selection also lets a card render markdown it held back while selected.
        from.select(from.getSelectionEnd(), from.getSelectionEnd());
        handler.accept(text);
    }

    /**
     * The selected text, with embedded code blocks and tables written out. The text component
     * itself only reports a space for each of them.
     */
    static String selectedText(JTextComponent component) {
        int start = component.getSelectionStart();
        int end = component.getSelectionEnd();
        if (start == end) {
            return "";
        }
        if (!(component.getDocument() instanceof StyledDocument doc)) {
            return component.getSelectedText();
        }
        StringBuilder text = new StringBuilder();
        try {
            for (int offset = start; offset < end;) {
                Element run = doc.getCharacterElement(offset);
                int next = Math.min(end, run.getEndOffset());
                Component embedded = StyleConstants.getComponent(run.getAttributes());
                if (embedded == null) {
                    text.append(doc.getText(offset, next - offset));
                } else {
                    appendEmbedded(embedded, text);
                }
                offset = next;
            }
        } catch (BadLocationException e) {
            log.error("Error reading the selected chat text", e);
            return "";
        }
        return text.toString();
    }

    private static void appendEmbedded(Component component, StringBuilder text) {
        if (component instanceof JTextArea area) {
            text.append(area.getText());
        } else if (component instanceof JPanel grid && grid.getLayout() instanceof GridLayout layout) {
            Component[] cells = grid.getComponents();
            for (int i = 0; i < cells.length; i++) {
                if (i > 0) {
                    text.append(i % layout.getColumns() == 0 ? "\n" : " | ");
                }
                if (cells[i] instanceof JLabel cell) {
                    text.append(cell.getText());
                }
            }
        } else if (component instanceof Container container) {
            for (Component child : container.getComponents()) {
                appendEmbedded(child, text);
            }
        }
    }

    /**
     * What to append to the draft so the selection reads as a quote, with the caret ready on a
     * fresh line after it.
     */
    static String quoteAppendix(String draft, String selection) {
        String body = selection.replace("\r", "")
                .replaceFirst("^(?:[ \\t]*\\n)+", "")
                .stripTrailing();
        StringBuilder quote = new StringBuilder();
        if (!draft.isBlank() && !draft.endsWith("\n\n")) {
            quote.append(draft.endsWith("\n") ? "\n" : "\n\n");
        }
        for (String line : body.split("\n", -1)) {
            quote.append(line.isEmpty() ? ">" : "> " + line).append('\n');
        }
        return quote.append('\n').toString();
    }
}
