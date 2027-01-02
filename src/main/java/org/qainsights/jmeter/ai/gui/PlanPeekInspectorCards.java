package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.LayoutManager;
import java.awt.event.ActionEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.JTextPane;
import javax.swing.KeyStroke;
import javax.swing.SwingConstants;
import javax.swing.plaf.TextUI;
import javax.swing.text.BadLocationException;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import javax.swing.text.View;

import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.Kind;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.NodeChange;
import org.qainsights.jmeter.ai.gui.ds.DsCard;
import org.qainsights.jmeter.ai.gui.ds.DsPill;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiElevation;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/**
 * Compact H3 {@link DsCard}-styled inspector cards for {@link PlanPeekPanel}.
 * <p>
 * Every card shares identical horizontal padding ({@link UiTokens#SPACE_2}) so
 * card titles align vertically down the inspector column, and exposes
 * {@link #preferredHeightAtWidth(int)} so {@code DetailsLayout} sizes the
 * bottom scroll pane accurately without wasting tree space.
 */
final class PlanPeekInspectorCards {

    private static final int CARD_PAD_V = UiTokens.SPACE_1 + 1;
    private static final int CARD_PAD_H = UiTokens.SPACE_2;
    private static final int CARD_GAP_V = 2;

    private PlanPeekInspectorCards() {
    }

    /** Common height-for-width and copy contract for inspector cards. */
    interface MeasurableCard {
        int preferredHeightAtWidth(int width);

        void refreshTheme();

        void applyFont(Font baseFont);

        default String copyableTitle() {
            return "";
        }

        default String copyableText() {
            return "";
        }
    }

    private static CopyButton blockCopyButton(String blockTitle, Supplier<String> textSupplier) {
        String label = blockTitle == null || blockTitle.isBlank() ? "properties" : blockTitle;
        return CopyButton.compactIcon(18, 12, "Copy " + label, "Copy " + label, textSupplier);
    }

    private static int cardHeaderHeight(DsCard card) {
        Component header = ((BorderLayout) card.getLayout()).getLayoutComponent(BorderLayout.NORTH);
        if (header == null || !header.isVisible()) {
            return 0;
        }
        return header.getPreferredSize().height + CARD_GAP_V;
    }

    private static int wrappedTextHeight(JTextArea area, int width) {
        Insets insets = area.getInsets();
        int textWidth = Math.max(1, width - insets.left - insets.right);
        TextUI ui = area.getUI();
        View root = ui.getRootView(area);
        root.setSize(textWidth, Integer.MAX_VALUE);
        return (int) Math.ceil(root.getPreferredSpan(View.Y_AXIS)) + insets.top + insets.bottom;
    }

    private static int wrappedTextHeight(JTextPane pane, int width) {
        Insets insets = pane.getInsets();
        int textWidth = Math.max(1, width - insets.left - insets.right);
        TextUI ui = pane.getUI();
        View root = ui.getRootView(pane);
        root.setSize(textWidth, Integer.MAX_VALUE);
        return (int) Math.ceil(root.getPreferredSpan(View.Y_AXIS)) + insets.top + insets.bottom;
    }

    private static String plain(String value) {
        return PlanPeekPanel.plainText(value == null ? "" : value);
    }

    private static JTextArea readOnlyArea(Font font) {
        JTextArea area = new JTextArea(1, 1) {
            @Override
            public void updateUI() {
                super.updateUI();
                setBorder(BorderFactory.createEmptyBorder());
            }
        };
        area.setEditable(false);
        area.setFocusable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setOpaque(false);
        area.setBorder(BorderFactory.createEmptyBorder());
        area.setFont(font);
        area.setMinimumSize(new Dimension(0, 0));
        return area;
    }

    /** Identity header card: breadcrumb + Back chip + Copy all, element icon + bold name + non-default state pills. */
    static final class InspectorHeaderCard extends JPanel implements MeasurableCard {
        private final JPanel topRow = new JPanel(new BorderLayout(UiTokens.SPACE_1, 0));
        private final QuietButton backButton = new QuietButton("Back");
        private final PlanPeekPanel.EllipsizedLabel breadcrumb = new PlanPeekPanel.EllipsizedLabel();
        private final CopyButton copyAllButton;
        private final JPanel identityRow = new JPanel(new BorderLayout(UiTokens.SPACE_1, 0));
        private final JLabel iconLabel = new JLabel();
        private final PlanPeekPanel.EllipsizedLabel nameLabel = new PlanPeekPanel.EllipsizedLabel();
        private final JPanel pillsPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, UiTokens.SPACE_1, 0));
        private final DsPill statePill = new DsPill("", DsPill.Tone.NEUTRAL);
        private final DsPill reviewPill = new DsPill("", DsPill.Tone.WARNING);
        private final boolean hasCopyAll;
        private Font baseFont;

        InspectorHeaderCard(Runnable onBack, Supplier<String> copyAllSupplier) {
            super(new BorderLayout(0, 2));
            setOpaque(false);
            setAlignmentX(Component.LEFT_ALIGNMENT);
            setBorder(BorderFactory.createEmptyBorder(2, UiTokens.SPACE_1, UiTokens.SPACE_1, UiTokens.SPACE_1));

            topRow.setOpaque(false);
            backButton.setIcon(ActionIcons.chevronLeft(12));
            backButton.setToolTipText("Back to previously inspected element");
            backButton.getAccessibleContext().setAccessibleName("Back to previous element");
            backButton.setBorder(BorderFactory.createEmptyBorder(0, 2, 0, 4));
            backButton.setMargin(new Insets(0, 2, 0, 4));
            backButton.addActionListener(event -> onBack.run());
            breadcrumb.putClientProperty("html.disable", Boolean.TRUE);
            hasCopyAll = copyAllSupplier != null;
            copyAllButton = CopyButton.compactLabeled("Copy all", "Copy all properties", copyAllSupplier);
            copyAllButton.setBorder(BorderFactory.createEmptyBorder(0, 4, 0, 2));
            copyAllButton.setMargin(new Insets(0, 4, 0, 2));
            copyAllButton.setVisible(false);
            topRow.add(backButton, BorderLayout.WEST);
            topRow.add(breadcrumb, BorderLayout.CENTER);
            topRow.add(copyAllButton, BorderLayout.EAST);

            identityRow.setOpaque(false);
            nameLabel.putClientProperty("html.disable", Boolean.TRUE);
            JPanel leading = new JPanel(new BorderLayout(UiTokens.SPACE_1, 0));
            leading.setOpaque(false);
            leading.add(iconLabel, BorderLayout.WEST);
            leading.add(nameLabel, BorderLayout.CENTER);
            pillsPanel.setOpaque(false);
            pillsPanel.add(statePill);
            pillsPanel.add(reviewPill);
            identityRow.add(leading, BorderLayout.CENTER);
            identityRow.add(pillsPanel, BorderLayout.EAST);

            add(topRow, BorderLayout.NORTH);
            add(identityRow, BorderLayout.CENTER);
            applyFont(null);
            setVisible(false);
        }

        void setElement(
                Icon icon,
                String name,
                String breadcrumbText,
                boolean canGoBack,
                boolean disabled,
                Kind reviewMarker) {
            copyAllButton.clearFeedback();
            boolean hasName = name != null && !name.isBlank();
            setVisible(hasName);
            if (!hasName) {
                copyAllButton.setVisible(false);
                return;
            }
            iconLabel.setIcon(icon);
            iconLabel.setVisible(icon != null);
            nameLabel.setFullText(name);
            boolean showCrumb = breadcrumbText != null && !breadcrumbText.isBlank();
            breadcrumb.setFullText(showCrumb ? breadcrumbText : "");
            breadcrumb.setVisible(showCrumb);
            backButton.setVisible(canGoBack);
            copyAllButton.setVisible(hasCopyAll);
            topRow.setVisible(canGoBack || showCrumb || copyAllButton.isVisible());

            statePill.setText("Disabled");
            statePill.setTone(DsPill.Tone.NEUTRAL);
            statePill.setVisible(disabled);

            if (reviewMarker != null) {
                reviewPill.setText(switch (reviewMarker) {
                    case ADDED -> "Added";
                    case CHANGED -> "Changed";
                    case REMOVED -> "Removed";
                    case MOVED -> "Moved";
                });
                reviewPill.setTone(switch (reviewMarker) {
                    case ADDED -> DsPill.Tone.SUCCESS;
                    case CHANGED -> DsPill.Tone.WARNING;
                    case REMOVED -> DsPill.Tone.ERROR;
                    case MOVED -> DsPill.Tone.ACCENT;
                });
                reviewPill.setVisible(true);
            } else {
                reviewPill.setVisible(false);
            }
            pillsPanel.setVisible(disabled || reviewMarker != null);
            refreshTheme();
        }

        @Override
        public Dimension getPreferredSize() {
            Dimension preferred = super.getPreferredSize();
            return new Dimension(preferred.width, Math.max(preferred.height, preferredHeightAtWidth(preferred.width)));
        }

        @Override
        public Dimension getMaximumSize() {
            Dimension preferred = getPreferredSize();
            return new Dimension(Integer.MAX_VALUE, preferred.height);
        }

        @Override
        public int preferredHeightAtWidth(int width) {
            if (!isVisible()) {
                return 0;
            }
            Insets insets = getInsets();
            int height = insets.top + insets.bottom;
            if (topRow.isVisible()) {
                int topHeight = Math.max(
                        backButton.isVisible() ? backButton.getPreferredSize().height : 0,
                        breadcrumb.isVisible() ? breadcrumb.getPreferredSize().height : 0);
                if (copyAllButton.isVisible()) {
                    topHeight = Math.max(topHeight, copyAllButton.getPreferredSize().height);
                }
                height += topHeight + 2;
            }
            int rowHeight = nameLabel.getFontMetrics(nameLabel.getFont()).getHeight() + 3;
            if (iconLabel.isVisible()) {
                rowHeight = Math.max(rowHeight, iconLabel.getPreferredSize().height);
            }
            if (pillsPanel.isVisible()) {
                rowHeight = Math.max(rowHeight, pillsPanel.getPreferredSize().height);
            }
            return height + rowHeight;
        }

        @Override
        public void refreshTheme() {
            breadcrumb.setForeground(ThemeColors.secondaryText());
            nameLabel.setForeground(ThemeColors.foreground());
            backButton.setForeground(ThemeColors.accentText());
            repaint();
        }

        @Override
        public void applyFont(Font base) {
            baseFont = base;
            Font caption = UiTokens.caption(base);
            breadcrumb.setFont(caption);
            backButton.setFont(caption);
            copyAllButton.applyFont(base);
            nameLabel.setFont(UiTokens.heading(base));
            statePill.setFont(caption);
            reviewPill.setFont(caption);
            refreshTheme();
        }
    }

    /** Compact single-text card used for Type, Moved to, Assertions, and Review notices. */
    static final class DetailRow extends DsCard implements MeasurableCard {
        private final String sectionTitle;
        private final JTextArea value;
        private final CopyButton copyButton;
        private Font baseFont;
        private String rawValue = "";

        DetailRow(String title) {
            super(Variant.SUBTLE, title, null);
            this.sectionTitle = title == null ? "" : title;
            setRadius(UiTokens.RADIUS_SMALL);
            setBorder(BorderFactory.createEmptyBorder(CARD_PAD_V, CARD_PAD_H, CARD_PAD_V, CARD_PAD_H));
            if (getLayout() instanceof BorderLayout layout) {
                layout.setVgap(CARD_GAP_V);
            }
            titleLabel().setVerticalAlignment(SwingConstants.CENTER);
            copyButton = blockCopyButton(this.sectionTitle, this::copyableText);
            setHeaderTrailing(copyButton);
            value = readOnlyArea(UiTokens.body(null));
            body().add(value, BorderLayout.CENTER);
            setValue("");
            applyFont(null);
        }

        void setValue(String text) {
            copyButton.clearFeedback();
            rawValue = text == null ? "" : text;
            value.setText(plain(rawValue));
            boolean visible = !rawValue.isBlank();
            copyButton.setVisible(visible);
            setVisible(visible);
        }

        void setNoticeVariant(Variant variant) {
            setVariant(variant);
            refreshTheme();
        }

        @Override
        public String copyableTitle() {
            return sectionTitle;
        }

        @Override
        public String copyableText() {
            return rawValue;
        }

        @Override
        public int preferredHeightAtWidth(int width) {
            if (!isVisible()) {
                return 0;
            }
            Insets insets = getInsets();
            int innerWidth = Math.max(1, width - insets.left - insets.right);
            return insets.top + insets.bottom + cardHeaderHeight(this) + wrappedTextHeight(value, innerWidth);
        }

        @Override
        public void refreshTheme() {
            super.refreshTheme();
            if (value == null) {
                return;
            }
            titleLabel().setFont(UiTokens.caption(baseFont));
            if (variant() == Variant.SUBTLE) {
                titleLabel().setForeground(ThemeColors.secondaryText());
            }
            value.setForeground(ThemeColors.foreground());
        }

        @Override
        public void applyFont(Font base) {
            baseFont = base;
            titleLabel().setFont(UiTokens.caption(base));
            value.setFont(UiTokens.body(base));
            copyButton.applyFont(base);
            refreshTheme();
        }
    }

    /** HTTP Request card with semantic method pill, monospace URL, optional defaults caption, and Copy action. */
    static final class RequestDetailRow extends DsCard implements MeasurableCard {
        private final DsPill methodPill = new DsPill("", DsPill.Tone.NEUTRAL).monoFont();
        private final JPanel pillHolder = new JPanel(new BorderLayout());
        private final JTextArea url;
        private final JLabel defaultsCaption = new JLabel();
        private final CopyButton copyButton;
        private final JPanel request = new JPanel(new BorderLayout(UiTokens.SPACE_2, 0));
        private Font baseFont;
        private String rawMethod = "";
        private String rawUrl = "";
        private String rawDefaults = "";

        RequestDetailRow() {
            super(Variant.SUBTLE, "Request", null);
            setRadius(UiTokens.RADIUS_SMALL);
            setBorder(BorderFactory.createEmptyBorder(CARD_PAD_V, CARD_PAD_H, CARD_PAD_V, CARD_PAD_H));
            if (getLayout() instanceof BorderLayout layout) {
                layout.setVgap(CARD_GAP_V);
            }
            titleLabel().setVerticalAlignment(SwingConstants.CENTER);
            copyButton = blockCopyButton("URL", () -> rawUrl);
            setHeaderTrailing(copyButton);

            url = readOnlyArea(UiTokens.mono(null, -1f));
            pillHolder.setOpaque(false);
            pillHolder.add(methodPill, BorderLayout.NORTH);
            request.setOpaque(false);
            request.add(pillHolder, BorderLayout.WEST);
            request.add(url, BorderLayout.CENTER);
            defaultsCaption.putClientProperty("html.disable", Boolean.TRUE);
            defaultsCaption.setBorder(BorderFactory.createEmptyBorder(UiTokens.SPACE_1, 0, 0, 0));
            defaultsCaption.setVisible(false);
            body().add(request, BorderLayout.CENTER);
            body().add(defaultsCaption, BorderLayout.SOUTH);
            setRequest("", "", null);
            applyFont(null);
        }

        void setRequest(String methodValue, String urlValue) {
            setRequest(methodValue, urlValue, null);
        }

        void setRequest(String methodValue, String urlValue, String inheritedDefaults) {
            copyButton.clearFeedback();
            rawMethod = methodValue == null ? "" : methodValue.trim();
            rawUrl = urlValue == null ? "" : urlValue;
            rawDefaults = inheritedDefaults == null ? "" : inheritedDefaults.trim();
            methodPill.setText(plain(rawMethod));
            methodPill.setTone(methodTone(rawMethod));
            boolean hasMethod = !rawMethod.isEmpty();
            methodPill.setVisible(hasMethod);
            pillHolder.setVisible(hasMethod);
            url.setText(plain(rawUrl));
            boolean hasDefaults = !rawDefaults.isEmpty();
            defaultsCaption.setText(hasDefaults ? plain("Defaults: " + rawDefaults) : "");
            defaultsCaption.setVisible(hasDefaults);
            copyButton.setVisible(!rawUrl.isBlank());
            setVisible(hasMethod || !rawUrl.isBlank());
            alignRequestBaseline();
            refreshTheme();
        }

        @Override
        public String copyableTitle() {
            return "Request";
        }

        @Override
        public String copyableText() {
            if (rawMethod.isEmpty() && rawUrl.isEmpty()) {
                return "";
            }
            StringBuilder out = new StringBuilder();
            if (!rawMethod.isEmpty()) {
                out.append(rawMethod);
                if (!rawUrl.isEmpty()) {
                    out.append(' ');
                }
            }
            out.append(rawUrl);
            if (!rawDefaults.isEmpty()) {
                out.append("\nDefaults: ").append(rawDefaults);
            }
            return out.toString();
        }

        private void alignRequestBaseline() {
            if (!methodPill.isVisible()) {
                url.setBorder(BorderFactory.createEmptyBorder());
                return;
            }
            int pillHeight = methodPill.getPreferredSize().height;
            FontMetrics pillFm = methodPill.getFontMetrics(methodPill.getFont());
            int pillBaseline = (pillHeight - pillFm.getHeight()) / 2 + pillFm.getAscent();
            FontMetrics urlFm = url.getFontMetrics(url.getFont());
            int topPad = Math.max(0, pillBaseline - urlFm.getAscent());
            url.setBorder(BorderFactory.createEmptyBorder(topPad, 0, 0, 0));
        }

        private static DsPill.Tone methodTone(String method) {
            return switch (method.toUpperCase(Locale.ROOT)) {
                case "GET" -> DsPill.Tone.SUCCESS;
                case "POST" -> DsPill.Tone.ACCENT;
                case "PUT", "PATCH" -> DsPill.Tone.WARNING;
                case "DELETE" -> DsPill.Tone.ERROR;
                default -> DsPill.Tone.NEUTRAL;
            };
        }

        @Override
        public int preferredHeightAtWidth(int width) {
            if (!isVisible()) {
                return 0;
            }
            Insets insets = getInsets();
            int innerWidth = Math.max(1, width - insets.left - insets.right);
            int requestWidth = innerWidth;
            if (pillHolder.isVisible()) {
                requestWidth -= pillHolder.getPreferredSize().width + ((BorderLayout) request.getLayout()).getHgap();
            }
            int requestHeight = wrappedTextHeight(url, requestWidth);
            if (pillHolder.isVisible()) {
                requestHeight = Math.max(requestHeight, pillHolder.getPreferredSize().height);
            }
            int captionHeight = defaultsCaption.isVisible() ? defaultsCaption.getPreferredSize().height : 0;
            return insets.top + insets.bottom + cardHeaderHeight(this) + requestHeight + captionHeight;
        }

        @Override
        public void refreshTheme() {
            super.refreshTheme();
            if (url == null) {
                return;
            }
            titleLabel().setFont(UiTokens.caption(baseFont));
            titleLabel().setForeground(ThemeColors.secondaryText());
            url.setForeground(ThemeColors.foreground());
            defaultsCaption.setForeground(ThemeColors.secondaryText());
        }

        @Override
        public void applyFont(Font base) {
            baseFont = base;
            titleLabel().setFont(UiTokens.caption(base));
            methodPill.setFont(UiTokens.mono(base, -1f));
            url.setFont(UiTokens.mono(base, -1f));
            defaultsCaption.setFont(UiTokens.caption(base));
            copyButton.applyFont(base);
            alignRequestBaseline();
            refreshTheme();
        }
    }

    /** Two-column aligned key-value card with secret masking and optional clickable target links. */
    static final class KeyValueCard extends DsCard implements MeasurableCard {
        private final String sectionTitle;
        private final JPanel grid = new JPanel();
        private final CopyButton copyButton;
        private final String copyText;
        private Font baseFont;

        KeyValueCard(
                String title,
                List<PlanPeekDetails.Entry> entries,
                Function<PlanPeekDetails.Entry, JMeterTreeNode> linkResolver,
                Consumer<JMeterTreeNode> onJump) {
            super(Variant.SUBTLE, title, null);
            this.sectionTitle = title == null ? "" : title;
            setRadius(UiTokens.RADIUS_SMALL);
            setBorder(BorderFactory.createEmptyBorder(CARD_PAD_V, CARD_PAD_H, CARD_PAD_V, CARD_PAD_H));
            if (getLayout() instanceof BorderLayout layout) {
                layout.setVgap(CARD_GAP_V);
            }
            titleLabel().setVerticalAlignment(SwingConstants.CENTER);
            copyButton = blockCopyButton(this.sectionTitle, this::copyableText);
            setHeaderTrailing(copyButton);

            grid.setLayout(new BoxLayout(grid, BoxLayout.Y_AXIS));
            grid.setOpaque(false);
            StringBuilder formatted = new StringBuilder();
            for (int i = 0; i < entries.size(); i++) {
                if (i > 0) {
                    grid.add(Box.createVerticalStrut(2));
                    formatted.append('\n');
                }
                PlanPeekDetails.Entry entry = entries.get(i);
                String displayValue = entry.value() == null ? "" : entry.value();
                if (entry.masked()) {
                    displayValue = PlanPeekDetails.maskSecret(entry.label(), displayValue);
                }
                formatted.append(plain(entry.label())).append(": ").append(plain(displayValue));
                JMeterTreeNode target = linkResolver == null ? null : linkResolver.apply(entry);
                grid.add(new KeyValueLine(entry, displayValue, target, onJump));
            }
            this.copyText = formatted.toString();
            body().add(grid, BorderLayout.CENTER);
            copyButton.setVisible(!entries.isEmpty());
            setVisible(!entries.isEmpty());
            applyFont(null);
        }

        @Override
        public String copyableTitle() {
            return sectionTitle;
        }

        @Override
        public String copyableText() {
            return copyText;
        }

        int maxNaturalKeyWidth() {
            int maxWidth = 0;
            for (Component child : grid.getComponents()) {
                if (child instanceof KeyValueLine line) {
                    maxWidth = Math.max(maxWidth, line.naturalKeyWidth());
                }
            }
            return maxWidth;
        }

        void setSharedKeyWidth(int width) {
            int clamped = Math.max(54, Math.min(132, width));
            for (Component child : grid.getComponents()) {
                if (child instanceof KeyValueLine line) {
                    line.setSharedKeyWidth(clamped);
                }
            }
        }

        private void alignKeyColumn() {
            setSharedKeyWidth(Math.max(54, maxNaturalKeyWidth()));
        }

        @Override
        public int preferredHeightAtWidth(int width) {
            if (!isVisible()) {
                return 0;
            }
            Insets insets = getInsets();
            int innerWidth = Math.max(1, width - insets.left - insets.right);
            int height = insets.top + insets.bottom + cardHeaderHeight(this);
            for (Component child : grid.getComponents()) {
                if (!child.isVisible()) {
                    continue;
                }
                height += child instanceof KeyValueLine line
                        ? line.preferredHeightAtWidth(innerWidth) : child.getPreferredSize().height;
            }
            return height;
        }

        @Override
        public void refreshTheme() {
            super.refreshTheme();
            if (grid == null) {
                return;
            }
            titleLabel().setFont(UiTokens.caption(baseFont));
            titleLabel().setForeground(ThemeColors.secondaryText());
            for (Component child : grid.getComponents()) {
                if (child instanceof KeyValueLine line) {
                    line.refreshTheme();
                }
            }
        }

        @Override
        public void applyFont(Font base) {
            baseFont = base;
            titleLabel().setFont(UiTokens.caption(base));
            copyButton.applyFont(base);
            for (Component child : grid.getComponents()) {
                if (child instanceof KeyValueLine line) {
                    line.applyFont(base);
                }
            }
            alignKeyColumn();
            refreshTheme();
        }
    }

    private static final class KeyValueLine extends JPanel {
        private final JLabel keyLabel = new JLabel();
        private final JTextArea valueArea;
        private final boolean clickable;
        private boolean hovered;
        private boolean focused;

        KeyValueLine(
                PlanPeekDetails.Entry entry,
                String displayValue,
                JMeterTreeNode target,
                Consumer<JMeterTreeNode> onJump) {
            super(new BorderLayout(UiTokens.SPACE_2, 0));
            setOpaque(false);
            setAlignmentX(Component.LEFT_ALIGNMENT);
            clickable = target != null && onJump != null;

            keyLabel.putClientProperty("html.disable", Boolean.TRUE);
            keyLabel.setVerticalAlignment(SwingConstants.TOP);
            keyLabel.setText(plain(entry.label()));
            valueArea = readOnlyArea(UiTokens.mono(null, -1f));
            valueArea.setText(plain(displayValue));
            if (clickable) {
                String accessibleLabel = "Jump to " + plain(target.getName());
                valueArea.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                valueArea.setToolTipText(accessibleLabel);
                valueArea.setFocusable(true);
                valueArea.getAccessibleContext().setAccessibleName(accessibleLabel);
                bindKeyboardActivation(valueArea, () -> onJump.accept(target));
                valueArea.addFocusListener(new FocusAdapter() {
                    @Override
                    public void focusGained(FocusEvent event) {
                        focused = true;
                        refreshTheme();
                    }

                    @Override
                    public void focusLost(FocusEvent event) {
                        focused = false;
                        refreshTheme();
                    }
                });
                MouseAdapter jumper = new MouseAdapter() {
                    @Override
                    public void mouseClicked(MouseEvent event) {
                        onJump.accept(target);
                    }

                    @Override
                    public void mouseEntered(MouseEvent event) {
                        hovered = true;
                        refreshTheme();
                    }

                    @Override
                    public void mouseExited(MouseEvent event) {
                        hovered = false;
                        refreshTheme();
                    }
                };
                valueArea.addMouseListener(jumper);
            }
            add(keyLabel, BorderLayout.WEST);
            add(valueArea, BorderLayout.CENTER);
            applyFont(null);
        }

        int naturalKeyWidth() {
            return keyLabel.getFontMetrics(keyLabel.getFont()).stringWidth(keyLabel.getText());
        }

        void setSharedKeyWidth(int width) {
            Insets insets = keyLabel.getInsets();
            int height = keyLabel.getFontMetrics(keyLabel.getFont()).getHeight() + insets.top + insets.bottom;
            keyLabel.setPreferredSize(new Dimension(width, height));
        }

        private void alignBaselines() {
            FontMetrics keyFm = keyLabel.getFontMetrics(keyLabel.getFont());
            FontMetrics valFm = valueArea.getFontMetrics(valueArea.getFont());
            int keyTop = Math.max(0, valFm.getAscent() - keyFm.getAscent());
            int valTop = Math.max(0, keyFm.getAscent() - valFm.getAscent());
            keyLabel.setBorder(BorderFactory.createEmptyBorder(keyTop, 0, 0, 0));
            valueArea.setBorder(BorderFactory.createEmptyBorder(valTop, 0, 0, 0));
        }

        int preferredHeightAtWidth(int width) {
            int gap = ((BorderLayout) getLayout()).getHgap();
            int keyWidth = keyLabel.getPreferredSize().width;
            int valueWidth = Math.max(24, width - keyWidth - gap);
            return Math.max(keyLabel.getPreferredSize().height, wrappedTextHeight(valueArea, valueWidth));
        }

        void applyFont(Font base) {
            keyLabel.setFont(UiTokens.caption(base));
            valueArea.setFont(UiTokens.mono(base, -1f));
            alignBaselines();
            setSharedKeyWidth(Math.min(132, Math.max(54, naturalKeyWidth())));
            refreshTheme();
        }

        void refreshTheme() {
            keyLabel.setForeground(ThemeColors.secondaryText());
            if (clickable) {
                valueArea.setForeground((hovered || focused) ? ThemeColors.foreground() : ThemeColors.accentText());
            } else {
                valueArea.setForeground(ThemeColors.foreground());
            }
        }
    }

    /** Monospace code/expression/body card with optional language pill, Copy action, and inner rounded code box. */
    static final class CodeBlockCard extends DsCard implements MeasurableCard {
        private final String sectionTitle;
        private final DsPill languagePill;
        private final CopyButton copyButton;
        private final CodeSurface codeSurface;
        private final JTextArea codeArea;
        private final String rawCode;
        private Font baseFont;

        CodeBlockCard(String title, String language, String code) {
            super(Variant.SUBTLE, title, null);
            this.sectionTitle = title == null ? "" : title;
            this.rawCode = code == null ? "" : code;
            setRadius(UiTokens.RADIUS_SMALL);
            setBorder(BorderFactory.createEmptyBorder(CARD_PAD_V, CARD_PAD_H, CARD_PAD_V, CARD_PAD_H));
            if (getLayout() instanceof BorderLayout layout) {
                layout.setVgap(CARD_GAP_V);
            }
            titleLabel().setVerticalAlignment(SwingConstants.CENTER);
            copyButton = blockCopyButton(this.sectionTitle, () -> rawCode);
            JPanel trailing = new JPanel(new FlowLayout(FlowLayout.RIGHT, UiTokens.SPACE_1, 0));
            trailing.setOpaque(false);
            if (language != null && !language.isBlank()) {
                languagePill = new DsPill(plain(language), DsPill.Tone.NEUTRAL).monoFont();
                trailing.add(languagePill);
            } else {
                languagePill = null;
            }
            trailing.add(copyButton);
            setHeaderTrailing(trailing);

            codeArea = readOnlyArea(UiTokens.mono(null, -1f));
            codeArea.setText(plain(rawCode));
            codeSurface = new CodeSurface();
            codeSurface.add(codeArea, BorderLayout.CENTER);
            body().add(codeSurface, BorderLayout.CENTER);
            boolean visible = !rawCode.isBlank();
            copyButton.setVisible(visible);
            setVisible(visible);
            applyFont(null);
        }

        @Override
        public String copyableTitle() {
            return sectionTitle;
        }

        @Override
        public String copyableText() {
            return rawCode;
        }

        @Override
        public int preferredHeightAtWidth(int width) {
            if (!isVisible()) {
                return 0;
            }
            Insets insets = getInsets();
            Insets codeInsets = codeSurface.getInsets();
            int innerWidth = Math.max(1, width - insets.left - insets.right - codeInsets.left - codeInsets.right);
            return insets.top + insets.bottom + cardHeaderHeight(this)
                    + codeInsets.top + codeInsets.bottom + wrappedTextHeight(codeArea, innerWidth);
        }

        @Override
        public void refreshTheme() {
            super.refreshTheme();
            if (codeArea == null) {
                return;
            }
            titleLabel().setFont(UiTokens.caption(baseFont));
            titleLabel().setForeground(ThemeColors.secondaryText());
            codeArea.setForeground(ThemeColors.foreground());
            codeSurface.repaint();
        }

        @Override
        public void applyFont(Font base) {
            baseFont = base;
            titleLabel().setFont(UiTokens.caption(base));
            if (languagePill != null) {
                languagePill.setFont(UiTokens.mono(base, -2f));
            }
            copyButton.applyFont(base);
            codeArea.setFont(UiTokens.mono(base, -1f));
            refreshTheme();
        }
    }

    private static final class CodeSurface extends JPanel {
        CodeSurface() {
            super(new BorderLayout());
            setOpaque(false);
            setBorder(BorderFactory.createEmptyBorder(
                    UiTokens.SPACE_1 + 1, UiTokens.SPACE_2, UiTokens.SPACE_1 + 1, UiTokens.SPACE_2));
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            UiElevation.paintSurface(
                    (Graphics2D) graphics, getWidth(), getHeight(),
                    UiTokens.RADIUS_SMALL - 2, ThemeColors.codeBackground(), ThemeColors.separator());
        }
    }

    /** Extractors card listing `${var} ← expression` entries. */
    static final class ExtractorsCard extends DsCard implements MeasurableCard {
        private final JPanel lines = new JPanel();
        private final CopyButton copyButton;
        private Font baseFont;
        private String copyText = "";

        ExtractorsCard() {
            super(Variant.SUBTLE, "Extractors", null);
            setRadius(UiTokens.RADIUS_SMALL);
            setBorder(BorderFactory.createEmptyBorder(CARD_PAD_V, CARD_PAD_H, CARD_PAD_V, CARD_PAD_H));
            if (getLayout() instanceof BorderLayout layout) {
                layout.setVgap(CARD_GAP_V);
            }
            titleLabel().setVerticalAlignment(SwingConstants.CENTER);
            copyButton = blockCopyButton("Extractors", this::copyableText);
            setHeaderTrailing(copyButton);
            lines.setLayout(new BoxLayout(lines, BoxLayout.Y_AXIS));
            lines.setOpaque(false);
            body().add(lines, BorderLayout.CENTER);
            setExtractors(List.of());
            applyFont(null);
        }

        void setExtractors(List<PlanPeekDetails.ExtractorUse> extractors) {
            copyButton.clearFeedback();
            lines.removeAll();
            StringBuilder formatted = new StringBuilder();
            for (int i = 0; i < extractors.size(); i++) {
                PlanPeekDetails.ExtractorUse extractor = extractors.get(i);
                String text = plain("${" + extractor.variable() + "} ← "
                        + (extractor.expression() == null ? "" : extractor.expression()));
                if (i > 0) {
                    lines.add(Box.createVerticalStrut(2));
                    formatted.append('\n');
                }
                formatted.append(text);
                JTextArea line = readOnlyArea(UiTokens.mono(baseFont, -1f));
                line.setText(text);
                lines.add(line);
            }
            copyText = formatted.toString();
            boolean visible = !extractors.isEmpty();
            copyButton.setVisible(visible);
            setVisible(visible);
            refreshTheme();
        }

        @Override
        public String copyableTitle() {
            return "Extractors";
        }

        @Override
        public String copyableText() {
            return copyText;
        }

        @Override
        public int preferredHeightAtWidth(int width) {
            if (!isVisible()) {
                return 0;
            }
            Insets insets = getInsets();
            int innerWidth = Math.max(1, width - insets.left - insets.right);
            int height = insets.top + insets.bottom + cardHeaderHeight(this);
            for (Component child : lines.getComponents()) {
                if (child instanceof JTextArea area) {
                    height += wrappedTextHeight(area, innerWidth);
                } else if (child.isVisible()) {
                    height += child.getPreferredSize().height;
                }
            }
            return height;
        }

        @Override
        public void refreshTheme() {
            super.refreshTheme();
            if (lines == null) {
                return;
            }
            titleLabel().setFont(UiTokens.caption(baseFont));
            titleLabel().setForeground(ThemeColors.secondaryText());
            for (Component child : lines.getComponents()) {
                if (child instanceof JTextArea) {
                    child.setForeground(ThemeColors.foreground());
                }
            }
        }

        @Override
        public void applyFont(Font base) {
            baseFont = base;
            titleLabel().setFont(UiTokens.caption(base));
            copyButton.applyFont(base);
            for (Component child : lines.getComponents()) {
                if (child instanceof JTextArea) {
                    child.setFont(UiTokens.mono(base, -1f));
                }
            }
            refreshTheme();
        }
    }

    /** Defines-variables card showing wrapped accent monospace pills. */
    static final class DefinesCard extends DsCard implements MeasurableCard {
        private final JPanel pills = new JPanel(new WrapPillLayout(UiTokens.SPACE_1, UiTokens.SPACE_1));
        private final CopyButton copyButton;
        private Font baseFont;
        private String copyText = "";

        DefinesCard() {
            super(Variant.SUBTLE, "Defines variables", null);
            setRadius(UiTokens.RADIUS_SMALL);
            setBorder(BorderFactory.createEmptyBorder(CARD_PAD_V, CARD_PAD_H, CARD_PAD_V, CARD_PAD_H));
            if (getLayout() instanceof BorderLayout layout) {
                layout.setVgap(CARD_GAP_V);
            }
            titleLabel().setVerticalAlignment(SwingConstants.CENTER);
            copyButton = blockCopyButton("Defines variables", this::copyableText);
            setHeaderTrailing(copyButton);
            pills.setOpaque(false);
            body().add(pills, BorderLayout.CENTER);
            setVariables(List.of());
            applyFont(null);
        }

        void setVariables(List<String> names) {
            copyButton.clearFeedback();
            pills.removeAll();
            List<String> formatted = new ArrayList<>(names.size());
            for (String name : names) {
                String token = plain("${" + name + "}");
                formatted.add(token);
                DsPill pill = new DsPill(token, DsPill.Tone.ACCENT).monoFont();
                pill.setFont(UiTokens.mono(baseFont, -1f));
                pills.add(pill);
            }
            copyText = String.join(", ", formatted);
            boolean visible = !names.isEmpty();
            copyButton.setVisible(visible);
            setVisible(visible);
            refreshTheme();
        }

        @Override
        public String copyableTitle() {
            return "Defines variables";
        }

        @Override
        public String copyableText() {
            return copyText;
        }

        @Override
        public int preferredHeightAtWidth(int width) {
            if (!isVisible()) {
                return 0;
            }
            Insets insets = getInsets();
            int innerWidth = Math.max(1, width - insets.left - insets.right);
            WrapPillLayout layout = (WrapPillLayout) pills.getLayout();
            return insets.top + insets.bottom + cardHeaderHeight(this)
                    + layout.heightForWidth(pills, innerWidth);
        }

        @Override
        public void refreshTheme() {
            super.refreshTheme();
            if (pills == null) {
                return;
            }
            titleLabel().setFont(UiTokens.caption(baseFont));
            titleLabel().setForeground(ThemeColors.secondaryText());
        }

        @Override
        public void applyFont(Font base) {
            baseFont = base;
            titleLabel().setFont(UiTokens.caption(base));
            copyButton.applyFont(base);
            for (Component child : pills.getComponents()) {
                child.setFont(UiTokens.mono(base, -1f));
            }
            refreshTheme();
        }
    }

    /** Minimal wrapping layout for pills that computes accurate height for a given width. */
    private static final class WrapPillLayout implements LayoutManager {
        private final int hgap;
        private final int vgap;

        WrapPillLayout(int hgap, int vgap) {
            this.hgap = hgap;
            this.vgap = vgap;
        }

        @Override
        public void addLayoutComponent(String name, Component comp) {
        }

        @Override
        public void removeLayoutComponent(Component comp) {
        }

        @Override
        public Dimension preferredLayoutSize(Container parent) {
            int width = parent.getWidth() > 0 ? parent.getWidth() : 220;
            return new Dimension(width, heightForWidth(parent, width));
        }

        @Override
        public Dimension minimumLayoutSize(Container parent) {
            return new Dimension(0, 0);
        }

        int heightForWidth(Container parent, int maxWidth) {
            int x = 0;
            int y = 0;
            int rowHeight = 0;
            for (Component c : parent.getComponents()) {
                if (!c.isVisible()) {
                    continue;
                }
                Dimension d = c.getPreferredSize();
                if (x > 0 && x + hgap + d.width > maxWidth) {
                    y += rowHeight + vgap;
                    x = 0;
                    rowHeight = 0;
                }
                x += (x == 0 ? 0 : hgap) + d.width;
                rowHeight = Math.max(rowHeight, d.height);
            }
            return y + rowHeight;
        }

        @Override
        public void layoutContainer(Container parent) {
            Insets insets = parent.getInsets();
            int maxWidth = Math.max(1, parent.getWidth() - insets.left - insets.right);
            int x = 0;
            int y = 0;
            int rowHeight = 0;
            for (Component c : parent.getComponents()) {
                if (!c.isVisible()) {
                    continue;
                }
                Dimension d = c.getPreferredSize();
                if (x > 0 && x + hgap + d.width > maxWidth) {
                    y += rowHeight + vgap;
                    x = 0;
                    rowHeight = 0;
                }
                int drawX = insets.left + x;
                int drawY = insets.top + y;
                c.setBounds(drawX, drawY, Math.min(d.width, maxWidth), d.height);
                x += (x == 0 ? 0 : hgap) + d.width;
                rowHeight = Math.max(rowHeight, d.height);
            }
        }
    }

    /** Review diff card showing red-strikethrough → green property diffs and deferred Java notices. */
    static final class ChangesDetailRow extends DsCard implements MeasurableCard {
        private final JPanel entries = new JPanel();
        private final CopyButton copyButton;
        private Font baseFont;
        private String copyText = "";

        ChangesDetailRow() {
            super(Variant.SUBTLE, "Changes", null);
            setRadius(UiTokens.RADIUS_SMALL);
            setBorder(BorderFactory.createEmptyBorder(CARD_PAD_V, CARD_PAD_H, CARD_PAD_V, CARD_PAD_H));
            if (getLayout() instanceof BorderLayout layout) {
                layout.setVgap(CARD_GAP_V);
            }
            titleLabel().setVerticalAlignment(SwingConstants.CENTER);
            copyButton = blockCopyButton("Changes", this::copyableText);
            setHeaderTrailing(copyButton);
            entries.setLayout(new BoxLayout(entries, BoxLayout.Y_AXIS));
            entries.setOpaque(false);
            body().add(entries, BorderLayout.CENTER);
            setChanges(null, false);
            applyFont(null);
        }

        void setChanges(NodeChange change, boolean added) {
            copyButton.clearFeedback();
            entries.removeAll();
            StringBuilder formatted = new StringBuilder();
            if (change != null) {
                change.properties().forEach(property -> {
                    entries.add(new ChangeDetailEntry(property, added, baseFont));
                    entries.add(Box.createVerticalStrut(UiTokens.SPACE_1));
                    if (formatted.length() > 0) {
                        formatted.append('\n');
                    }
                    String label = plain(PlanReviewCard.propertyLabel(property.name()));
                    String after = property.displayAfter() == null ? "(none)" : plain(property.displayAfter());
                    if (added) {
                        formatted.append(label).append(": ").append(after);
                    } else {
                        String before = property.displayBefore() == null ? "(none)" : plain(property.displayBefore());
                        formatted.append(label).append(": ").append(before).append(" → ").append(after);
                    }
                });
                if (!change.deferredJavaClients().isEmpty()) {
                    entries.add(new ChangeDetailEntry(
                            PlanReviewCard.JAVA_REQUEST_PARAMETERS_LABEL,
                            PlanReviewCard.JAVA_REQUEST_PARAMETERS_NOTICE,
                            baseFont));
                    entries.add(Box.createVerticalStrut(UiTokens.SPACE_1));
                    if (formatted.length() > 0) {
                        formatted.append('\n');
                    }
                    formatted.append(plain(PlanReviewCard.JAVA_REQUEST_PARAMETERS_LABEL))
                            .append(": ")
                            .append(plain(PlanReviewCard.JAVA_REQUEST_PARAMETERS_NOTICE));
                }
            }
            copyText = formatted.toString();
            boolean visible = change != null
                    && (!change.properties().isEmpty() || !change.deferredJavaClients().isEmpty());
            copyButton.setVisible(visible);
            setVisible(visible);
            revalidate();
            repaint();
        }

        @Override
        public String copyableTitle() {
            return "Changes";
        }

        @Override
        public String copyableText() {
            return copyText;
        }

        @Override
        public int preferredHeightAtWidth(int width) {
            if (!isVisible()) {
                return 0;
            }
            Insets insets = getInsets();
            int childWidth = Math.max(0, width - insets.left - insets.right);
            int height = insets.top + insets.bottom + cardHeaderHeight(this);
            for (Component child : entries.getComponents()) {
                if (child.isVisible()) {
                    height += child instanceof ChangeDetailEntry entry
                            ? entry.preferredHeightAtWidth(childWidth) : child.getPreferredSize().height;
                }
            }
            return height;
        }

        @Override
        public void refreshTheme() {
            super.refreshTheme();
            if (entries == null) {
                return;
            }
            titleLabel().setFont(UiTokens.caption(baseFont));
            titleLabel().setForeground(ThemeColors.secondaryText());
            for (Component child : entries.getComponents()) {
                if (child instanceof ChangeDetailEntry entry) {
                    entry.refreshTheme();
                }
            }
        }

        @Override
        public void applyFont(Font base) {
            baseFont = base;
            titleLabel().setFont(UiTokens.caption(base));
            copyButton.applyFont(base);
            for (Component child : entries.getComponents()) {
                if (child instanceof ChangeDetailEntry entry) {
                    entry.applyFont(base);
                }
            }
            refreshTheme();
        }
    }

    private static final class ChangeDetailEntry extends JPanel {
        private final JLabel label = new JLabel();
        private final JTextPane value = new JTextPane();
        private final boolean plainSecondary;
        private int separatorStart = -1;
        private int separatorEnd = -1;

        ChangeDetailEntry(PlanChangeSet.PropertyChange change, boolean added, Font baseFont) {
            this(PlanReviewCard.propertyLabel(change.name()), false, baseFont);
            renderValues(change, added);
            refreshTheme();
        }

        ChangeDetailEntry(String labelText, String secondaryText, Font baseFont) {
            this(labelText, true, baseFont);
            value.setText(plain(secondaryText));
            refreshTheme();
        }

        private ChangeDetailEntry(String labelText, boolean plainSecondary, Font baseFont) {
            super(new BorderLayout(0, 2));
            setOpaque(false);
            this.plainSecondary = plainSecondary;
            label.setText(plain(labelText));
            label.setFont(UiTokens.body(baseFont));
            value.putClientProperty("html.disable", Boolean.TRUE);
            value.setEditable(false);
            value.setFocusable(false);
            value.setOpaque(false);
            value.setBorder(BorderFactory.createEmptyBorder());
            value.setFont(UiTokens.body(baseFont));
            value.setMinimumSize(new Dimension(0, 0));
            add(label, BorderLayout.NORTH);
            add(value, BorderLayout.CENTER);
        }

        private void renderValues(PlanChangeSet.PropertyChange change, boolean added) {
            StyledDocument document = value.getStyledDocument();
            try {
                if (!added) {
                    append(document, displayChangeValue(change.displayBefore()), ThemeColors.error(), true);
                    separatorStart = document.getLength();
                    append(document, " → ", ThemeColors.secondaryText(), false);
                    separatorEnd = document.getLength();
                }
                append(document, displayChangeValue(change.displayAfter()), ThemeColors.success(), false);
            } catch (BadLocationException impossible) {
                throw new IllegalStateException(impossible);
            }
        }

        int preferredHeightAtWidth(int width) {
            Insets insets = getInsets();
            BorderLayout layout = (BorderLayout) getLayout();
            int valueWidth = Math.max(0, width - insets.left - insets.right);
            return insets.top + insets.bottom + label.getPreferredSize().height + layout.getVgap()
                    + wrappedTextHeight(value, valueWidth);
        }

        void applyFont(Font base) {
            label.setFont(UiTokens.body(base));
            value.setFont(UiTokens.body(base));
        }

        void refreshTheme() {
            label.setForeground(ThemeColors.secondaryText());
            if (plainSecondary) {
                value.setForeground(ThemeColors.secondaryText());
            } else {
                renderValuesForeground();
            }
        }

        private void renderValuesForeground() {
            StyledDocument document = value.getStyledDocument();
            int length = document.getLength();
            for (int i = 0; i < length; i++) {
                var attributes = document.getCharacterElement(i).getAttributes();
                boolean before = StyleConstants.isStrikeThrough(attributes);
                SimpleAttributeSet update = new SimpleAttributeSet();
                Color foreground = before ? ThemeColors.error()
                        : i >= separatorStart && i < separatorEnd
                                ? ThemeColors.secondaryText() : ThemeColors.success();
                StyleConstants.setForeground(update, foreground);
                document.setCharacterAttributes(i, 1, update, false);
            }
        }

        private static void append(StyledDocument document, String text, Color color, boolean strike)
                throws BadLocationException {
            SimpleAttributeSet style = new SimpleAttributeSet();
            StyleConstants.setForeground(style, color);
            StyleConstants.setStrikeThrough(style, strike);
            document.insertString(document.getLength(), plain(text), style);
        }

        private static String displayChangeValue(String text) {
            if (text == null) {
                return "(none)";
            }
            return text.length() > 240 ? text.substring(0, 240) + "…" : text;
        }
    }

    /** Variables card with clickable source lineage navigation preserving warning foreground colors. */
    static final class VariablesDetailRow extends DsCard implements MeasurableCard {
        private final JPanel entries = new JPanel();
        private final CopyButton copyButton;
        private Font baseFont;
        private String copyText = "";

        VariablesDetailRow() {
            super(Variant.SUBTLE, "Variables", null);
            setRadius(UiTokens.RADIUS_SMALL);
            setBorder(BorderFactory.createEmptyBorder(CARD_PAD_V, CARD_PAD_H, CARD_PAD_V, CARD_PAD_H));
            if (getLayout() instanceof BorderLayout layout) {
                layout.setVgap(CARD_GAP_V);
            }
            titleLabel().setVerticalAlignment(SwingConstants.CENTER);
            copyButton = blockCopyButton("Variables", this::copyableText);
            setHeaderTrailing(copyButton);
            entries.setLayout(new BoxLayout(entries, BoxLayout.Y_AXIS));
            entries.setOpaque(false);
            body().add(entries, BorderLayout.CENTER);
            setVariables(List.of(), null, null, null);
            applyFont(null);
        }

        void setVariables(
                List<PlanPeekDetails.VariableUse> variables,
                JMeterTreeNode node,
                JMeterTreeNode root,
                Consumer<JMeterTreeNode> onJump) {
            copyButton.clearFeedback();
            entries.removeAll();
            StringBuilder formatted = new StringBuilder();
            for (int i = 0; i < variables.size(); i++) {
                PlanPeekDetails.VariableUse variable = variables.get(i);
                if (i > 0) {
                    entries.add(Box.createVerticalStrut(2));
                    formatted.append('\n');
                }
                String sourceText = variable.confidence() == PlanPeekDetails.Confidence.UNDEFINED
                        ? "not defined in this plan"
                        : variable.confidence() == PlanPeekDetails.Confidence.POSSIBLE
                                ? "possibly from " + variable.source() + " header"
                                : variable.source();
                formatted.append("${").append(plain(variable.name())).append("} ← ").append(plain(sourceText));
                JMeterTreeNode sourceNode = variable.confidence() == PlanPeekDetails.Confidence.UNDEFINED
                        ? null : PlanPeekDetails.resolveVariableSource(variable.name(), node, root);
                entries.add(new VariableLine(variable, sourceNode, onJump, baseFont));
            }
            copyText = formatted.toString();
            boolean visible = !variables.isEmpty();
            copyButton.setVisible(visible);
            setVisible(visible);
            revalidate();
            repaint();
        }

        @Override
        public String copyableTitle() {
            return "Variables";
        }

        @Override
        public String copyableText() {
            return copyText;
        }

        @Override
        public int preferredHeightAtWidth(int width) {
            if (!isVisible()) {
                return 0;
            }
            Insets insets = getInsets();
            int height = insets.top + insets.bottom + cardHeaderHeight(this);
            for (Component component : entries.getComponents()) {
                if (component.isVisible()) {
                    height += component.getPreferredSize().height;
                }
            }
            return height;
        }

        @Override
        public void refreshTheme() {
            super.refreshTheme();
            if (entries == null) {
                return;
            }
            titleLabel().setFont(UiTokens.caption(baseFont));
            titleLabel().setForeground(ThemeColors.secondaryText());
            for (Component component : entries.getComponents()) {
                if (component instanceof VariableLine line) {
                    line.refreshTheme();
                }
            }
        }

        @Override
        public void applyFont(Font base) {
            baseFont = base;
            titleLabel().setFont(UiTokens.caption(base));
            copyButton.applyFont(base);
            for (Component component : entries.getComponents()) {
                if (component instanceof VariableLine line) {
                    line.applyFont(base);
                }
            }
            refreshTheme();
        }
    }

    private static void bindKeyboardActivation(JComponent component, Runnable action) {
        String actionKey = "peekLinkActivate";
        component.getInputMap(JComponent.WHEN_FOCUSED)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), actionKey);
        component.getInputMap(JComponent.WHEN_FOCUSED)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, 0), actionKey);
        component.getActionMap().put(actionKey, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent event) {
                action.run();
            }
        });
    }

    private static final class VariableLine extends JPanel {
        private final JLabel name;
        private final JLabel arrow = new JLabel(" ← ");
        private final PlanPeekPanel.EllipsizedLabel source = new PlanPeekPanel.EllipsizedLabel();
        private final boolean undefined;
        private final boolean possible;
        private final boolean clickable;
        private boolean hovered;
        private boolean focused;

        VariableLine(
                PlanPeekDetails.VariableUse variable,
                JMeterTreeNode sourceNode,
                Consumer<JMeterTreeNode> onJump,
                Font baseFont) {
            super(new BorderLayout());
            setOpaque(false);
            undefined = variable.confidence() == PlanPeekDetails.Confidence.UNDEFINED;
            possible = variable.confidence() == PlanPeekDetails.Confidence.POSSIBLE;
            clickable = sourceNode != null && onJump != null;

            name = new JLabel();
            name.putClientProperty("html.disable", Boolean.TRUE);
            source.putClientProperty("html.disable", Boolean.TRUE);
            name.setText(plain(variable.name()));
            String sourceText = undefined ? "not defined in this plan"
                    : possible ? "possibly from " + variable.source() + " header" : variable.source();
            source.setFullText(sourceText);
            if (clickable) {
                String accessibleLabel = "Jump to " + plain(sourceNode.getName());
                source.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                source.setFocusable(true);
                source.getAccessibleContext().setAccessibleName(accessibleLabel);
                bindKeyboardActivation(source, () -> onJump.accept(sourceNode));
                source.addFocusListener(new FocusAdapter() {
                    @Override
                    public void focusGained(FocusEvent event) {
                        focused = true;
                        source.setUnderline(true);
                        refreshTheme();
                    }

                    @Override
                    public void focusLost(FocusEvent event) {
                        focused = false;
                        source.setUnderline(hovered);
                        refreshTheme();
                    }
                });
                source.addMouseListener(new MouseAdapter() {
                    @Override
                    public void mouseClicked(MouseEvent event) {
                        onJump.accept(sourceNode);
                    }

                    @Override
                    public void mouseEntered(MouseEvent event) {
                        hovered = true;
                        source.setUnderline(true);
                        refreshTheme();
                    }

                    @Override
                    public void mouseExited(MouseEvent event) {
                        hovered = false;
                        source.setUnderline(focused);
                        refreshTheme();
                    }
                });
            }
            JPanel prefix = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
            prefix.setOpaque(false);
            prefix.add(name);
            prefix.add(arrow);
            add(prefix, BorderLayout.WEST);
            add(source, BorderLayout.CENTER);
            applyFont(baseFont);
        }

        void applyFont(Font base) {
            name.setFont(UiTokens.mono(base, -1f));
            arrow.setFont(UiTokens.body(base));
            source.setFont(UiTokens.body(base));
            refreshTheme();
        }

        void refreshTheme() {
            name.setForeground(ThemeColors.foreground());
            arrow.setForeground(ThemeColors.secondaryText());
            if (undefined || possible) {
                source.setForeground(ThemeColors.warning());
            } else if (clickable && (hovered || focused)) {
                source.setForeground(ThemeColors.accentText());
            } else {
                source.setForeground(ThemeColors.secondaryText());
            }
        }
    }
}
