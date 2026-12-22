package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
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
import javax.swing.ImageIcon;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.JTextPane;
import javax.swing.SwingUtilities;
import javax.swing.text.BadLocationException;
import javax.swing.text.Caret;
import javax.swing.text.DefaultCaret;
import javax.swing.text.Element;
import javax.swing.text.JTextComponent;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.Style;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import org.qainsights.jmeter.ai.gui.ds.DsButton;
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
    private final JPanel assistantActions = new JPanel(
            new FlowLayout(FlowLayout.LEFT, UiTokens.SPACE_1, 0));
    private java.util.function.Function<String, org.qainsights.jmeter.ai.service.attach.Attachment> attachmentLookup;
    private final MessageActionsBar actionsBar;
    private final java.awt.event.MouseAdapter hoverListener = new java.awt.event.MouseAdapter() {
        @Override
        public void mouseEntered(MouseEvent e) {
            actionsBar.setHovered(true);
        }

        @Override
        public void mouseExited(MouseEvent e) {
            java.awt.Point pt = SwingUtilities.convertPoint(
                    e.getComponent(), e.getPoint(), MessageCard.this);
            actionsBar.setHovered(contains(pt));
        }
    };
    private String pendingMarkdown;
    private boolean markdownRendered;
    private boolean streamTokensDeferred;
    private final javax.swing.event.CaretListener selectionCollapseListener = event -> {
        if (event.getDot() == event.getMark()) {
            flushDeferredMarkdownIfUnselected();
        }
    };
    private final StreamingMarkdownController streamMarkdown =
            new StreamingMarkdownController(this::renderStreamedMarkdown);

    MessageCard(Role role, Font font, MessageProcessor messageProcessor) {
        super(new BorderLayout());
        this.role = role;
        this.messageProcessor = messageProcessor;

        // Always non-opaque: the user bubble's rounded background is painted
        // manually on the inner bubble panel (a JPanel fill is rectangular).
        setOpaque(false);
        if (role == Role.USER) {
            setBorder(BorderFactory.createEmptyBorder(
                    UiTokens.SPACE_1, UiTokens.SPACE_2,
                    UiTokens.SPACE_1, UiTokens.SPACE_2));
        } else {
            setBorder(BorderFactory.createEmptyBorder(
                    UiTokens.SPACE_2, UiTokens.SPACE_3,
                    UiTokens.SPACE_1, UiTokens.SPACE_3));
        }

        JPanel top = new JPanel();
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        top.setOpaque(false);
        top.add(createHeader());
        chipsPanel = new JPanel(new WrapLayout(FlowLayout.LEFT, 4, 2));
        chipsPanel.setOpaque(false);
        chipsPanel.setVisible(false);
        top.add(chipsPanel);

        body = MarkdownLinkSupport.createPane();
        body.setEditable(false);
        body.setCaretColor(new Color(0, 0, 0, 0));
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
        body.addCaretListener(selectionCollapseListener);
        body.setOpaque(false);
        body.setMargin(role == Role.USER
                ? new Insets(UiTokens.SPACE_1, 0, 0, 0)
                : new Insets(6, 0, 4, 0));
        assistantActions.setOpaque(false);
        assistantActions.setBorder(BorderFactory.createEmptyBorder(UiTokens.SPACE_2, 0, 0, 0));
        assistantActions.setVisible(false);
        if (role == Role.USER) {
            JPanel bubblePanel = createUserBubblePanel(top, body);
            add(new UserBubbleRow(bubblePanel, top, body), BorderLayout.CENTER);
        } else {
            add(top, BorderLayout.NORTH);
            add(body, BorderLayout.CENTER);
        }
        actionsBar = new MessageActionsBar(
                role,
                () -> role == Role.USER ? textWithAttachmentNames() : getText(),
                this::textWithAttachmentNames,
                this::textForPrompt);
        if (role == Role.ASSISTANT) {
            JPanel south = new JPanel(new BorderLayout());
            south.setOpaque(false);
            south.add(assistantActions, BorderLayout.NORTH);
            south.add(actionsBar, BorderLayout.SOUTH);
            add(south, BorderLayout.SOUTH);
        } else {
            add(actionsBar, BorderLayout.SOUTH);
        }
        installHoverTracking(this);
        applyFont(font);
        applyTheme();
    }

    private void installHoverTracking(Component target) {
        target.removeMouseListener(hoverListener);
        target.addMouseListener(hoverListener);
        if (target instanceof Container container) {
            for (Component child : container.getComponents()) {
                installHoverTracking(child);
            }
        }
    }

    MessageActionsBar actionsBar() {
        return actionsBar;
    }

    void setQuickReplies(QuickReplyStrip strip) {
        if (!actionsBar.hasQuickReplies()) {
            actionsBar.addComponentListener(new java.awt.event.ComponentAdapter() {
                @Override
                public void componentResized(java.awt.event.ComponentEvent event) {
                    // BoxLayout pins the card height. Re-measure if the action row wrapped.
                    if (actionsBar.getHeight() != actionsBar.getPreferredSize().height) {
                        fitRenderedHeight();
                    }
                }
            });
        }
        actionsBar.setQuickReplies(strip);
        installHoverTracking(strip);
        fitRenderedHeight();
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
        actionsBar.setSavePromptHandler(handler);
    }

    void setEditHandler(java.util.function.Consumer<String> handler) {
        actionsBar.setEditHandler(handler);
    }

    void setRetryHandler(Runnable handler) {
        if (actionsBar.setRetryHandler(handler) && actionsBar.hasQuickReplies()) {
            fitRenderedHeight();
        }
    }

    DsButton addPrimaryAction(String label, Runnable action) {
        DsButton button = new DsButton(label, DsButton.Kind.PRIMARY).compact();
        button.setFont(UiTokens.compactButton(body.getFont()));
        button.addActionListener(event -> {
            if (!button.isEnabled()) {
                return;
            }
            button.setEnabled(false);
            action.run();
        });
        assistantActions.add(button);
        assistantActions.setVisible(true);
        assistantActions.revalidate();
        assistantActions.repaint();
        return button;
    }

    private java.time.Instant createdAt;
    private String metadataPrefix;

    void setMetadata(String metadata) {
        this.createdAt = null;
        this.metadataPrefix = null;
        if (metaLabel != null) {
            boolean hasMeta = metadata != null && !metadata.isBlank();
            metaLabel.setText(hasMeta ? "\u00B7 " + metadata : "");
            metaLabel.setToolTipText(hasMeta ? metadata : null);
            metaLabel.setVisible(hasMeta);
        }
    }

    /**
     * Displays a relative timestamp ({@code just now}, {@code 1m ago}, {@code 2h ago}, ...)
     * alongside optional prefix metadata (e.g. model and mode), while setting the
     * hover tooltip to the full date and timestamp.
     */
    void setTimestamp(java.time.Instant createdAt, String prefixMetadata) {
        this.createdAt = createdAt;
        this.metadataPrefix = prefixMetadata;
        refreshRelativeTimestamp(java.time.Instant.now(), java.time.ZoneId.systemDefault());
    }

    void refreshRelativeTimestamp() {
        if (createdAt != null) {
            refreshRelativeTimestamp(java.time.Instant.now(), java.time.ZoneId.systemDefault());
        }
    }

    void refreshRelativeTimestamp(java.time.Instant now, java.time.ZoneId zone) {
        if (createdAt == null || metaLabel == null) {
            return;
        }
        String relative = formatRelativeTime(createdAt, now, zone);
        String full = formatFullTimestamp(createdAt, zone);
        boolean hasPrefix = metadataPrefix != null && !metadataPrefix.isBlank();
        String display = hasPrefix ? metadataPrefix + " \u00B7 " + relative : relative;
        String tooltip = hasPrefix ? metadataPrefix + " \u00B7 " + full : full;
        metaLabel.setText("\u00B7 " + display);
        metaLabel.setToolTipText(tooltip);
        metaLabel.setVisible(true);
        if (senderLabel != null) {
            senderLabel.setToolTipText(full);
        }
    }

    static String formatRelativeTime(java.time.Instant createdAt, java.time.Instant now, java.time.ZoneId zone) {
        long seconds = Math.max(0L, java.time.Duration.between(createdAt, now).getSeconds());
        if (seconds < 60) {
            return "just now";
        }
        long minutes = seconds / 60;
        if (minutes < 60) {
            return minutes + "m ago";
        }
        long hours = minutes / 60;
        if (hours < 24) {
            return hours + "h ago";
        }
        long days = hours / 24;
        if (days < 7) {
            return days + "d ago";
        }
        return java.time.format.DateTimeFormatter.ofPattern("MMM d, yyyy", java.util.Locale.US)
                .withZone(zone)
                .format(createdAt);
    }

    static String formatFullTimestamp(java.time.Instant createdAt, java.time.ZoneId zone) {
        return java.time.format.DateTimeFormatter.ofPattern("MMM d, yyyy, h:mm:ss a", java.util.Locale.US)
                .withZone(zone)
                .format(createdAt);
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
        if (actionsBar != null) {
            actionsBar.applyTheme();
        }
        senderWrap.add(senderLabel, BorderLayout.WEST);
        senderWrap.add(metaLabel, BorderLayout.CENTER);
        header.add(senderWrap, BorderLayout.CENTER);
        return header;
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
        actionsBar.stopTimers();
        super.removeNotify();
    }

    /**
     * Renders markdown content into the card body, replacing anything shown
     * so far (including previously streamed raw text).
     */
    void setMarkdownContent(String markdown) {
        streamMarkdown.stop();
        pendingMarkdown = null;
        streamTokensDeferred = false;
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
            while (doc.getLength() > 0 && "\n".equals(doc.getText(doc.getLength() - 1, 1))) {
                doc.remove(doc.getLength() - 1, 1);
            }
        } catch (BadLocationException e) {
            log.error("Error rendering message markdown", e);
        }
        installHoverTracking(body);
        attachEmbeddedSelectionListeners(body.getStyledDocument());
        revalidate();
        repaint();
    }

    private void attachEmbeddedSelectionListeners(StyledDocument doc) {
        for (JTextArea area : embeddedTextAreas(doc)) {
            area.removeCaretListener(selectionCollapseListener);
            area.addCaretListener(selectionCollapseListener);
        }
    }

    private void flushDeferredMarkdownIfUnselected() {
        if (hasActiveSelection()) {
            return;
        }
        if (pendingMarkdown != null) {
            SwingUtilities.invokeLater(this::renderPendingMarkdown);
        } else if (streamTokensDeferred) {
            SwingUtilities.invokeLater(this::renderStreamedMarkdown);
        }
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
        revalidate();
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
        streamTokensDeferred = true;
        try {
            StyledDocument doc = body.getStyledDocument();
            doc.insertString(doc.getLength(), token, new SimpleAttributeSet());
        } catch (BadLocationException e) {
            log.error("Error appending stream token to card", e);
        }
    }

    private void renderStreamedMarkdown() {
        if (!hasActiveSelection()) {
            streamTokensDeferred = false;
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
        streamTokensDeferred = false;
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
        fitRenderedHeight();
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
            Font base = body != null && body.getFont() != null ? body.getFont() : chip.getFont();
            chip.setFont(UiTokens.caption(base));
            chip.setForeground(ThemeColors.secondaryText());
            chipsPanel.add(chip);
        }
        chipsPanel.setVisible(true);
        installHoverTracking(chipsPanel);
    }

    /** Number of rendered chips (for tests). */
    int getChipCount() {
        return chipsPanel.getComponentCount();
    }

    /** Applies a new body font (used by the zoom/font-scale feature). */
    void applyFont(Font font) {
        if (font != null) {
            body.setFont(font);
            body.getStyledDocument().putProperty("featherwand.baseFont", font);
            if (senderLabel != null) {
                senderLabel.setFont(UiTokens.label(font));
            }
            if (metaLabel != null) {
                metaLabel.setFont(UiTokens.caption(font));
            }
            if (chipsPanel != null) {
                Font chipFont = UiTokens.caption(font);
                for (Component chip : chipsPanel.getComponents()) {
                    chip.setFont(chipFont);
                }
            }
            actionsBar.applyFont(font);
            for (Component component : assistantActions.getComponents()) {
                component.setFont(UiTokens.compactButton(font));
            }
            if (markdownRendered && pendingMarkdown == null && !streamTokensDeferred) {
                rebuildMarkdownPreservingSelection();
            }
            fitRenderedHeight();
        }
    }

    /** Re-applies theme-derived colors (called on look-and-feel changes). */
    final void applyTheme() {
        if (role == Role.USER) {
            setBackground(ThemeColors.userBubbleBackground());
        }
        applySenderTheme();
        if (actionsBar != null) {
            actionsBar.applyTheme();
        }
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
                rebuildMarkdownPreservingSelection();
                fitRenderedHeight();
            }
        }
        repaint();
    }

    private void rebuildMarkdownPreservingSelection() {
        StyledDocument doc = body.getStyledDocument();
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
    }

    private void applySenderTheme() {
        if (senderLabel != null) {
            senderLabel.setForeground(
                    role == Role.USER ? userMetaColor() : ThemeColors.accent());
        }
        if (metaLabel != null) {
            metaLabel.setForeground(role == Role.USER ? userMetaColor() : ThemeColors.secondaryText());
        }
    }

    /** Secondary text measured against the bubble it sits on, not the canvas behind it. */
    private static Color userMetaColor() {
        return ThemeColors.secondaryText(ThemeColors.userBubbleBackground());
    }

    private static final double USER_BUBBLE_MAX_WIDTH_RATIO = 0.85;
    private static final int USER_BUBBLE_MIN_WIDTH = 120;

    /**
     * Wraps a user message's header and body in a rounded card (fill + subtle
     * 1px border) so the bubble hugs the text while {@link MessageActionsBar}
     * sits cleanly underneath outside the bubble.
     */
    private JPanel createUserBubblePanel(JPanel top, JTextPane body) {
        JPanel bubble = new JPanel(new BorderLayout()) {
            @Override
            protected void paintComponent(java.awt.Graphics g) {
                java.awt.Graphics2D g2 = (java.awt.Graphics2D) g.create();
                try {
                    g2.setRenderingHint(
                            java.awt.RenderingHints.KEY_ANTIALIASING,
                            java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
                    int w = getWidth() - 1;
                    int h = getHeight() - 1;
                    if (w > 0 && h > 0) {
                        g2.setColor(MessageCard.this.getBackground());
                        g2.fillRoundRect(0, 0, w, h, BUBBLE_ARC, BUBBLE_ARC);
                        g2.setColor(ThemeColors.blend(
                                ThemeColors.accent(), ThemeColors.separator(), 0.22f));
                        g2.drawRoundRect(0, 0, w, h, BUBBLE_ARC, BUBBLE_ARC);
                    }
                } finally {
                    g2.dispose();
                }
                super.paintComponent(g);
            }
        };
        bubble.setOpaque(false);
        bubble.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_2, UiTokens.SPACE_3,
                UiTokens.SPACE_2, UiTokens.SPACE_3));
        bubble.add(top, BorderLayout.NORTH);
        bubble.add(body, BorderLayout.CENTER);
        return bubble;
    }

    /**
     * Right-aligns the user bubble within the transcript row, sizing it snugly
     * to its content up to {@link #USER_BUBBLE_MAX_WIDTH_RATIO} of the row width.
     */
    private final class UserBubbleRow extends JPanel {
        private final JPanel bubblePanel;
        private final JPanel top;
        private final JTextPane body;
        private int lastLayoutWidth = -1;

        UserBubbleRow(JPanel bubblePanel, JPanel top, JTextPane body) {
            super(null);
            this.bubblePanel = bubblePanel;
            this.top = top;
            this.body = body;
            setOpaque(false);
            add(bubblePanel);
        }

        private int availableRowWidth() {
            if (getWidth() > 0) {
                return getWidth();
            }
            Insets cardInsets = MessageCard.this.getInsets();
            int cardInsetsH = cardInsets.left + cardInsets.right;
            if (MessageCard.this.getWidth() > 0) {
                return Math.max(0, MessageCard.this.getWidth() - cardInsetsH);
            }
            Container parent = MessageCard.this.getParent();
            if (parent != null && parent.getWidth() > 0) {
                return Math.max(0, parent.getWidth() - cardInsetsH);
            }
            return 0;
        }

        private int unwrappedBodyWidth() {
            Insets bodyInsets = body.getInsets();
            Font font = body.getFont();
            if (font == null) {
                return body.getPreferredSize().width;
            }
            java.awt.FontMetrics fm = body.getFontMetrics(font);
            String text = body.getText();
            int maxLine = 0;
            if (text != null && !text.isEmpty()) {
                for (String line : text.split("\n", -1)) {
                    maxLine = Math.max(maxLine, fm.stringWidth(line));
                }
            }
            return maxLine + bodyInsets.left + bodyInsets.right + 4;
        }

        private int unwrappedTopWidth() {
            int headerW = top.getComponentCount() > 0 ? top.getComponent(0).getPreferredSize().width : 0;
            if (!chipsPanel.isVisible()) {
                return headerW;
            }
            int chipsW = chipsPanel.getLayout() instanceof WrapLayout wrap
                    ? wrap.preferredLayoutSizeForWidth(chipsPanel, Integer.MAX_VALUE).width
                    : chipsPanel.getPreferredSize().width;
            return Math.max(headerW, chipsW);
        }

        private int bubbleWidthForRow(int rowW) {
            Insets bi = bubblePanel.getInsets();
            int naturalW = Math.max(unwrappedTopWidth(), unwrappedBodyWidth())
                    + bi.left + bi.right;
            if (rowW <= 0) {
                return naturalW;
            }
            int minW = Math.min(rowW, USER_BUBBLE_MIN_WIDTH);
            int maxW = Math.max(minW, (int) Math.round(rowW * USER_BUBBLE_MAX_WIDTH_RATIO));
            return Math.min(maxW, Math.max(minW, naturalW));
        }

        private int bubbleHeightForWidth(int bubbleW) {
            Insets bi = bubblePanel.getInsets();
            int contentW = Math.max(1, bubbleW - bi.left - bi.right);
            int topH = topHeightForWidth(contentW);
            Insets bodyInsets = body.getInsets();
            int textW = Math.max(1, contentW - bodyInsets.left - bodyInsets.right);
            javax.swing.text.View rootView = body.getUI().getRootView(body);
            rootView.setSize(textW, Short.MAX_VALUE);
            int bodyH = (int) Math.ceil(rootView.getPreferredSpan(javax.swing.text.View.Y_AXIS))
                    + bodyInsets.top + bodyInsets.bottom + 2;
            return bi.top + topH + bodyH + bi.bottom;
        }

        private int topHeightForWidth(int contentW) {
            int headerH = top.getComponentCount() > 0 ? top.getComponent(0).getPreferredSize().height : 0;
            if (!chipsPanel.isVisible()) {
                return headerH;
            }
            int chipsH = chipsPanel.getLayout() instanceof WrapLayout wrap
                    ? wrap.preferredLayoutSizeForWidth(chipsPanel, contentW).height
                    : chipsPanel.getPreferredSize().height;
            return headerH + chipsH;
        }

        @Override
        public Dimension getPreferredSize() {
            int rowW = availableRowWidth();
            int bubbleW = bubbleWidthForRow(rowW);
            int bubbleH = bubbleHeightForWidth(bubbleW);
            return new Dimension(rowW > 0 ? rowW : bubbleW, bubbleH);
        }

        @Override
        public void doLayout() {
            int rowW = getWidth();
            if (rowW <= 0) {
                return;
            }
            int bubbleW = bubbleWidthForRow(rowW);
            int bubbleH = bubbleHeightForWidth(bubbleW);
            int h = getHeight() > 0 ? Math.min(getHeight(), bubbleH) : bubbleH;
            int x = Math.max(0, rowW - bubbleW);
            Insets bi = bubblePanel.getInsets();
            int contentW = Math.max(1, bubbleW - bi.left - bi.right);
            if (chipsPanel.isVisible() && chipsPanel.getLayout() instanceof WrapLayout wrap) {
                int chipsH = wrap.preferredLayoutSizeForWidth(chipsPanel, contentW).height;
                chipsPanel.setSize(contentW, Math.max(1, chipsH));
            }
            bubblePanel.setBounds(x, 0, bubbleW, h);
            bubblePanel.doLayout();
            if (rowW != lastLayoutWidth) {
                lastLayoutWidth = rowW;
                if (getHeight() > 0 && bubbleH != getHeight()) {
                    SwingUtilities.invokeLater(MessageCard.this::fitRenderedHeight);
                }
            }
        }
    }
}
