package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Insets;
import java.awt.event.MouseEvent;
import java.awt.event.MouseMotionAdapter;
import java.util.ArrayList;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.ImageIcon;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.JTextPane;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.text.BadLocationException;
import javax.swing.text.Caret;
import javax.swing.text.DefaultCaret;
import javax.swing.text.Element;
import javax.swing.text.JTextComponent;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.Style;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A single chat message rendered as a card ("bubble") in the transcript:
 * a slim header (sender name + per-message Copy button) above a body that
 * shows either markdown-rendered content or raw streamed text.
 * <p>
 * User cards get a softly tinted bubble background; assistant cards stay
 * flat/full-width in the style of modern AI chat tools. The card keeps the
 * raw markdown source so Copy reproduces exactly what the AI returned.
 */
class MessageCard extends JPanel {

    private static final Logger log = LoggerFactory.getLogger(
        MessageCard.class
    );

    /** Who sent the message. */
    enum Role {
        USER("You"),
        ASSISTANT("Feather Wand");

        private final String displayName;

        Role(String displayName) {
            this.displayName = displayName;
        }

        String displayName() {
            return displayName;
        }
    }

    /** Corner radius (px) for the user bubble's rounded background. */
    static final int BUBBLE_ARC = UiTokens.RADIUS_LARGE * 2;

    private final Role role;
    private final JTextPane body;
    private JLabel senderLabel;
    private JLabel metaLabel;
    private final StringBuilder rawText = new StringBuilder();
    private final MessageProcessor messageProcessor;
    private final JPanel chipsPanel;
    private java.util.function.Function<String, org.qainsights.jmeter.ai.service.attach.Attachment> attachmentLookup;
    private java.util.function.Consumer<String> savePromptHandler;
    private java.util.function.Consumer<String> editHandler;
    private Runnable retryHandler;
    private JButton copyButton;
    private JButton savePromptButton;
    private JButton editButton;
    private JButton retryButton;
    private Timer copyResetTimer;
    private String pendingMarkdown;
    private boolean markdownRendered;
    private final StreamingMarkdownController streamMarkdown =
            new StreamingMarkdownController(this::renderStreamedMarkdown);

    MessageCard(Role role, Font font, MessageProcessor messageProcessor) {
        super(new BorderLayout());
        this.role = role;
        this.messageProcessor = messageProcessor;

        // Always non-opaque: the user bubble's rounded background is painted
        // manually in paintComponent (a JPanel background fill is rectangular).
        setOpaque(false);
        setBorder(
            BorderFactory.createCompoundBorder(
                BorderFactory.createEmptyBorder(
                        UiTokens.SPACE_1, UiTokens.SPACE_2,
                        UiTokens.SPACE_1, UiTokens.SPACE_2),
                BorderFactory.createEmptyBorder(
                        UiTokens.SPACE_2, UiTokens.SPACE_3,
                        UiTokens.SPACE_3, UiTokens.SPACE_3)
            )
        );

        JPanel top = new JPanel();
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        top.setOpaque(false);
        top.add(createHeader());
        chipsPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        chipsPanel.setOpaque(false);
        chipsPanel.setVisible(false);
        top.add(chipsPanel);
        add(top, BorderLayout.NORTH);

        body = MarkdownLinkSupport.createPane();
        body.setEditable(false);
        ((DefaultCaret) body.getCaret()).setUpdatePolicy(DefaultCaret.NEVER_UPDATE);
        body.addMouseMotionListener(new MouseMotionAdapter() {
            @Override
            public void mouseDragged(MouseEvent event) {
                if ((event.getModifiersEx() & MouseEvent.BUTTON1_DOWN_MASK) != 0
                        && body.getSelectionStart() != body.getSelectionEnd()
                        && SwingUtilities.getAncestorOfClass(TranscriptScrollContainer.class, body)
                                instanceof TranscriptScrollContainer container) {
                    container.scrollSelectionDrag(body, event.getPoint());
                }
            }
        });
        body.addCaretListener(event -> {
            if (event.getDot() == event.getMark() && pendingMarkdown != null) {
                SwingUtilities.invokeLater(this::renderPendingMarkdown);
            }
        });
        body.setOpaque(false);
        add(body, BorderLayout.CENTER);
        applyFont(font);
        applyTheme();
    }

    /** Registers the attachment lookup used to render file chips for {@code [file:<id>]} markers. */
    void setAttachmentLookup(
            java.util.function.Function<String, org.qainsights.jmeter.ai.service.attach.Attachment> lookup) {
        this.attachmentLookup = lookup;
    }

    /**
     * Registers the handler behind the user card's "Save prompt" button,
     * called with the message text (attachment markers replaced by file
     * names). The button appears once a handler is set.
     */
    void setSavePromptHandler(java.util.function.Consumer<String> handler) {
        this.savePromptHandler = handler;
        if (savePromptButton != null) {
            savePromptButton.setVisible(handler != null);
        }
    }

    void setEditHandler(java.util.function.Consumer<String> handler) {
        this.editHandler = handler;
        if (editButton != null) {
            editButton.setVisible(handler != null);
        }
    }

    void setRetryHandler(Runnable handler) {
        this.retryHandler = handler;
        if (retryButton != null) {
            retryButton.setVisible(handler != null);
        }
    }

    void setMetadata(String metadata) {
        if (metaLabel != null) {
            boolean hasMeta = metadata != null && !metadata.isBlank();
            metaLabel.setText(hasMeta ? "\u00B7 " + metadata : "");
            metaLabel.setToolTipText(hasMeta ? metadata : null);
            metaLabel.setVisible(hasMeta);
        }
    }

    /**
     * The message text with attachment markers replaced by their file names
     * (unknown ids stripped) - what the "Save prompt" action hands to the
     * prompt library, since session-scoped marker ids are meaningless later.
     */
    String textForPrompt() {
        return textWithAttachmentNames().replaceAll("[ \\t]+", " ").replaceAll(" ?\\n ?", "\n").trim();
    }

    private String textWithAttachmentNames() {
        String text = getText();
        java.util.regex.Matcher matcher =
                org.qainsights.jmeter.ai.service.attach.AttachmentMarkerParser.MARKER_PATTERN.matcher(text);
        StringBuilder out = new StringBuilder();
        while (matcher.find()) {
            org.qainsights.jmeter.ai.service.attach.Attachment attachment =
                    attachmentLookup == null ? null : attachmentLookup.apply(matcher.group(1));
            matcher.appendReplacement(out, java.util.regex.Matcher.quoteReplacement(
                    attachment != null ? "[" + attachment.getFileName() + "]" : ""));
        }
        matcher.appendTail(out);
        return out.toString();
    }

    /** Header row: bold sender name on the left, Copy button on the right. */
    private JPanel createHeader() {
        JPanel header = new JPanel(new BorderLayout(UiTokens.SPACE_2, 0));
        header.setOpaque(false);

        JPanel senderWrap = new JPanel(new BorderLayout(UiTokens.SPACE_1, 0));
        senderWrap.setOpaque(false);
        senderLabel = new JLabel(role.displayName());
        senderLabel.setFont(UiTokens.label(senderLabel.getFont()));
        if (role == Role.ASSISTANT) {
            java.net.URL mark = MessageCard.class.getResource(
                    "/org/qainsights/jmeter/ai/featherwand-16x16.png");
            if (mark != null) {
                senderLabel.setIcon(new ImageIcon(mark));
                senderLabel.setIconTextGap(UiTokens.SPACE_1);
            }
        }
        metaLabel = new JLabel("") {
            @Override
            protected void paintComponent(java.awt.Graphics graphics) {
                String full = getText();
                java.awt.Insets insets = getInsets();
                int available = getWidth() - insets.left - insets.right;
                java.awt.FontMetrics metrics = graphics.getFontMetrics(getFont());
                if (full == null || metrics.stringWidth(full) <= available) {
                    super.paintComponent(graphics);
                    return;
                }
                String ellipsis = "\u2026";
                int end = full.length();
                while (end > 0 && metrics.stringWidth(full.substring(0, end) + ellipsis) > available) {
                    end = full.offsetByCodePoints(end, -1);
                }
                if (metrics.stringWidth(ellipsis) <= available) {
                    graphics.setFont(getFont());
                    graphics.setColor(getForeground());
                    int baseline = (getHeight() - metrics.getHeight()) / 2 + metrics.getAscent();
                    graphics.drawString(full.substring(0, end) + ellipsis, insets.left, baseline);
                }
            }
        };
        metaLabel.setFont(UiTokens.caption(metaLabel.getFont()));
        metaLabel.setMinimumSize(new java.awt.Dimension(0, 0));
        metaLabel.setVisible(false);
        applySenderTheme();
        senderWrap.add(senderLabel, BorderLayout.WEST);
        senderWrap.add(metaLabel, BorderLayout.CENTER);
        header.add(senderWrap, BorderLayout.CENTER);

        JButton copy = copyButton = new QuietButton("Copy");
        copy.setIcon(ActionIcons.copy(12));
        copy.setIconTextGap(UiTokens.SPACE_1);
        copy.setToolTipText("Copy this message");
        copy.setFont(UiTokens.caption(copy.getFont()));
        copy.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        sizeCopyButton();
        copyResetTimer = new Timer(2000, ev -> copy.setText("Copy"));
        copyResetTimer.setRepeats(false);
        copy.addActionListener(e -> {
            String clipboardText = role == Role.USER ? textWithAttachmentNames() : getText();
            java.awt.Toolkit.getDefaultToolkit()
                .getSystemClipboard()
                .setContents(
                    new java.awt.datatransfer.StringSelection(clipboardText),
                    null
                );
            copy.setText("Copied \u2713");
            copyResetTimer.restart();
        });

        JPanel copyWrap = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        copyWrap.setOpaque(false);
        if (role == Role.USER) {
            editButton = new QuietButton("Edit");
            editButton.setToolTipText("Load this prompt back into the message box");
            editButton.setFont(UiTokens.caption(editButton.getFont()));
            editButton.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            editButton.setVisible(editHandler != null);
            editButton.addActionListener(e -> {
                if (editHandler != null) {
                    editHandler.accept(textWithAttachmentNames());
                }
            });
            copyWrap.add(editButton);

            savePromptButton = new QuietButton("Save prompt");
            savePromptButton.setToolTipText("Save this message as a reusable prompt");
            savePromptButton.setFont(UiTokens.caption(savePromptButton.getFont()));
            savePromptButton.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            savePromptButton.setVisible(savePromptHandler != null);
            savePromptButton.addActionListener(e -> {
                if (savePromptHandler != null) {
                    savePromptHandler.accept(textForPrompt());
                }
            });
            copyWrap.add(savePromptButton);
        } else {
            retryButton = new QuietButton("Retry");
            retryButton.setToolTipText("Regenerate the last response");
            retryButton.setFont(UiTokens.caption(retryButton.getFont()));
            retryButton.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            retryButton.setVisible(retryHandler != null);
            retryButton.addActionListener(e -> {
                if (retryHandler != null) {
                    retryHandler.run();
                }
            });
            copyWrap.add(retryButton);
        }
        copyWrap.add(copy);
        header.add(copyWrap, BorderLayout.EAST);
        return header;
    }

    private void sizeCopyButton() {
        String label = copyButton.getText();
        copyButton.setPreferredSize(null);
        copyButton.setText("Copy");
        Dimension normal = copyButton.getPreferredSize();
        copyButton.setText("Copied \u2713");
        Dimension copied = copyButton.getPreferredSize();
        copyButton.setText(label);
        copyButton.setPreferredSize(new Dimension(
                Math.max(normal.width, copied.width), Math.max(normal.height, copied.height)));
    }

    /** The raw (markdown-source) text of this message. */
    String getText() {
        return rawText.toString();
    }

    Role getRole() {
        return role;
    }

    @Override
    public void removeNotify() {
        streamMarkdown.stop();
        super.removeNotify();
    }

    /**
     * Renders markdown content into the card body, replacing anything shown
     * so far (including previously streamed raw text).
     */
    void setMarkdownContent(String markdown) {
        streamMarkdown.stop();
        pendingMarkdown = null;
        rawText.setLength(0);
        rawText.append(markdown);
        markdownRendered = true;
        renderMarkdown(markdown);
    }

    private void renderMarkdown(String markdown) {
        try {
            body.setText("");
            StyledDocument doc = body.getStyledDocument();
            Style defaultStyle = doc.getStyle("default");
            if (defaultStyle != null) {
                StyleConstants.setForeground(defaultStyle, ThemeColors.foreground());
            }
            messageProcessor.appendMessage(doc, markdown, null, true);
        } catch (BadLocationException e) {
            log.error("Error rendering message markdown", e);
        }
        revalidate();
        repaint();
    }

    void finishStreamingText(String markdown) {
        streamMarkdown.stop();
        if (!hasActiveSelection()) {
            setMarkdownContent(markdown);
        } else {
            rawText.setLength(0);
            rawText.append(markdown);
            pendingMarkdown = markdown;
        }
    }

    private void renderPendingMarkdown() {
        if (pendingMarkdown != null && !hasActiveSelection()) {
            setMarkdownContent(pendingMarkdown);
            fitRenderedHeight();
        }
    }

    private void fitRenderedHeight() {
        setMaximumSize(new Dimension(Integer.MAX_VALUE, getPreferredSize().height));
    }

    private record Selection(int dot, int mark, boolean visible) {
        Selection(Caret caret) {
            this(caret.getDot(), caret.getMark(), caret.isSelectionVisible());
        }

        void restore(Caret caret) {
            caret.setDot(mark);
            caret.moveDot(dot);
            caret.setSelectionVisible(visible);
        }
    }

    private static List<JTextArea> embeddedTextAreas(StyledDocument doc) {
        List<JTextArea> areas = new ArrayList<>();
        for (int offset = 0; offset < doc.getLength();) {
            Element run = doc.getCharacterElement(offset);
            collectTextAreas(StyleConstants.getComponent(run.getAttributes()), areas);
            offset = run.getEndOffset();
        }
        return areas;
    }

    private static void collectTextAreas(Component component, List<JTextArea> areas) {
        if (component instanceof JTextArea area) {
            areas.add(area);
        } else if (component instanceof Container container) {
            for (Component child : container.getComponents()) {
                collectTextAreas(child, areas);
            }
        }
    }

    /** Appends a streamed token, rendering Markdown live on a throttled cadence. */
    void appendRawText(String token) {
        rawText.append(token);
        if (!hasActiveSelection()) {
            streamMarkdown.onToken(rawText.length());
            return;
        }
        try {
            StyledDocument doc = body.getStyledDocument();
            doc.insertString(doc.getLength(), token, new SimpleAttributeSet());
        } catch (BadLocationException e) {
            log.error("Error appending stream token to card", e);
        }
    }

    private void renderStreamedMarkdown() {
        if (!hasActiveSelection()) {
            markdownRendered = true;
            renderMarkdown(rawText.toString());
            fitRenderedHeight();
        }
    }

    private boolean hasActiveSelection() {
        if (body.getSelectionStart() != body.getSelectionEnd()) {
            return true;
        }
        return hasActiveSelection(body);
    }

    private static boolean hasActiveSelection(Container container) {
        for (Component child : container.getComponents()) {
            if (child instanceof JTextComponent text
                    && text.getSelectionStart() != text.getSelectionEnd()) {
                return true;
            }
            if (child instanceof Container nested && hasActiveSelection(nested)) {
                return true;
            }
        }
        return false;
    }

    /** Shows plain text without markdown parsing (e.g. user messages). */
    void setPlainContent(String text) {
        markdownRendered = false;
        rawText.setLength(0);
        rawText.append(text);
        java.util.List<String> markerIds =
                org.qainsights.jmeter.ai.service.attach.AttachmentMarkerParser.findMarkerIds(text);
        String displayText = markerIds.isEmpty()
                ? text
                : org.qainsights.jmeter.ai.service.attach.AttachmentMarkerParser.stripMarkers(text);
        renderChips(markerIds);
        try {
            body.setText("");
            StyledDocument doc = body.getStyledDocument();
            doc.insertString(0, displayText, new SimpleAttributeSet());
        } catch (BadLocationException e) {
            log.error("Error rendering plain message", e);
        }
        revalidate();
        repaint();
    }

    /** Renders one chip per attachment marker (rich label from the registry, id fallback). */
    private void renderChips(java.util.List<String> markerIds) {
        chipsPanel.removeAll();
        chipsPanel.setVisible(false);
        if (markerIds.isEmpty()) {
            return;
        }
        for (String id : markerIds) {
            String label = "[file:" + id + "]";
            if (attachmentLookup != null) {
                org.qainsights.jmeter.ai.service.attach.Attachment attachment = attachmentLookup.apply(id);
                if (attachment != null) {
                    label = attachment.chipLabel();
                }
            }
            // File names come from disk - never render them as HTML.
            JLabel chip = LabelUtils.plain(label, AttachIcons.document(11), JLabel.LEFT);
            chip.setFont(chip.getFont().deriveFont(Font.PLAIN, 10f));
            chip.setForeground(ThemeColors.secondaryText());
            chipsPanel.add(chip);
        }
        chipsPanel.setVisible(true);
    }

    /** Number of rendered chips (for tests). */
    int getChipCount() {
        return chipsPanel.getComponentCount();
    }

    /** Applies a new body font (used by the zoom/font-scale feature). */
    void applyFont(Font font) {
        if (font != null) {
            body.setFont(font);
            if (senderLabel != null) {
                senderLabel.setFont(UiTokens.label(font));
            }
            Font actionFont = UiTokens.caption(font);
            copyButton.setFont(actionFont);
            sizeCopyButton();
            for (JButton action : new JButton[] {savePromptButton, editButton, retryButton}) {
                if (action != null) {
                    action.setFont(actionFont);
                }
            }
        }
    }

    /** Re-applies theme-derived colors (called on look-and-feel changes). */
    final void applyTheme() {
        if (role == Role.USER) {
            setBackground(ThemeColors.userBubbleBackground());
        }
        applySenderTheme();
        if (chipsPanel != null) {
            for (Component chip : chipsPanel.getComponents()) {
                chip.setForeground(ThemeColors.secondaryText());
            }
        }
        if (body != null) {
            Color fg = ThemeColors.foreground();
            body.setForeground(fg);
            StyledDocument doc = body.getStyledDocument();
            Style defaultStyle = doc.getStyle("default");
            if (defaultStyle != null) {
                StyleConstants.setForeground(defaultStyle, fg);
            }
            if (markdownRendered && pendingMarkdown == null) {
                int dot = body.getCaret().getDot();
                int mark = body.getCaret().getMark();
                List<Selection> codeSelections = embeddedTextAreas(doc).stream()
                        .map(area -> new Selection(area.getCaret())).toList();
                renderMarkdown(rawText.toString());
                body.getCaret().setDot(Math.min(mark, doc.getLength()));
                body.getCaret().moveDot(Math.min(dot, doc.getLength()));
                if (!codeSelections.isEmpty()) {
                    List<JTextArea> codeAreas = embeddedTextAreas(doc);
                    for (int i = 0; i < Math.min(codeSelections.size(), codeAreas.size()); i++) {
                        codeSelections.get(i).restore(codeAreas.get(i).getCaret());
                    }
                }
                fitRenderedHeight();
            }
        }
        repaint();
    }

    private void applySenderTheme() {
        if (senderLabel != null) {
            senderLabel.setForeground(
                    role == Role.USER ? ThemeColors.secondaryText() : ThemeColors.accent());
        }
        if (metaLabel != null) {
            metaLabel.setForeground(ThemeColors.secondaryText());
        }
    }

    /**
     * Paints the user bubble as a rounded card (fill + subtle 1px border)
     * inside the outer spacing margin. Assistant cards paint nothing here
     * and stay flat.
     */
    @Override
    protected void paintComponent(java.awt.Graphics g) {
        if (role == Role.USER) {
            java.awt.Graphics2D g2 = (java.awt.Graphics2D) g.create();
            try {
                g2.setRenderingHint(
                    java.awt.RenderingHints.KEY_ANTIALIASING,
                    java.awt.RenderingHints.VALUE_ANTIALIAS_ON
                );
                Insets outer = new Insets(
                        UiTokens.SPACE_1, UiTokens.SPACE_2,
                        UiTokens.SPACE_1, UiTokens.SPACE_2);
                int x = outer.left;
                int y = outer.top;
                int w = getWidth() - outer.left - outer.right - 1;
                int h = getHeight() - outer.top - outer.bottom - 1;
                g2.setColor(getBackground());
                g2.fillRoundRect(x, y, w, h, BUBBLE_ARC, BUBBLE_ARC);
                g2.setColor(ThemeColors.blend(
                        ThemeColors.accent(), ThemeColors.separator(), 0.22f));
                g2.drawRoundRect(x, y, w, h, BUBBLE_ARC, BUBBLE_ARC);
            } finally {
                g2.dispose();
            }
        }
        super.paintComponent(g);
    }
}
