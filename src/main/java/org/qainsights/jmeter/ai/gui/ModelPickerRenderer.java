package org.qainsights.jmeter.ai.gui;

import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Insets;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.Icon;
import javax.swing.JList;

import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.service.prefs.ModelSelectorPreferences;
import org.qainsights.jmeter.ai.service.reasoning.ModelCapabilityCatalog;

/**
 * Two-line row for the model picker popup: the friendly display name and
 * provider on top, a de-emphasized metadata line below with context window,
 * $/Mtok pricing, and capability tags from the vendored models.dev catalog.
 * Every row paints a vector star (filled when pinned) so the clickable
 * pin zone is a visible affordance. Models without catalog metadata show a
 * provider-specific fallback line.
 */
class ModelPickerRenderer extends DefaultListCellRenderer {

    private static final int STAR_SIZE = 12;
    private static final String RECOMMENDATION = "Recommended for Agent";
    private final ModelSelectorPreferences prefs;
    private final ModelCapabilityCatalog catalog;
    private final List<String> featuredModels;
    private final String currentModel;
    private Icon currentCheck;

    ModelPickerRenderer(ModelSelectorPreferences prefs, ModelCapabilityCatalog catalog) {
        this(prefs, catalog, List.of(), null);
    }

    ModelPickerRenderer(ModelSelectorPreferences prefs, ModelCapabilityCatalog catalog,
                        List<String> featuredModels, String currentModel) {
        this.prefs = prefs;
        this.catalog = catalog;
        this.featuredModels = featuredModels == null ? List.of() : List.copyOf(featuredModels);
        this.currentModel = currentModel;
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        if (currentCheck != null) {
            currentCheck.paintIcon(this, graphics,
                    getWidth() - UiTokens.SPACE_3 - currentCheck.getIconWidth(),
                    (getHeight() - currentCheck.getIconHeight()) / 2);
        }
    }

    int rowHeight(JList<?> list) {
        Component prototype = getListCellRendererComponent(
                list, "claude-sonnet-4-6", 0, false, false);
        return prototype.getPreferredSize().height;
    }

    /**
     * Builds the metadata line for a model, e.g.
     * {@code "400k ctx · $1.25/$10 per Mtok · vision · thinking"}.
     * Empty when nothing is known about the model.
     */
    static String metadataFor(String modelId, ModelCapabilityCatalog catalog) {
        if (modelId == null || modelId.isEmpty()) {
            return "";
        }
        if (modelId.startsWith("ollama:")) {
            return "local model";
        }
        Optional<ModelCapabilityCatalog.CapabilityInfo> caps = catalog.capabilities(modelId);
        if (caps.isEmpty()) {
            return "";
        }
        ModelCapabilityCatalog.CapabilityInfo info = caps.get();
        List<String> parts = new ArrayList<>();
        if (info.getContextWindow() > 0) {
            parts.add(formatContext(info.getContextWindow()) + " ctx");
        }
        if (info.hasCost()) {
            parts.add("$" + formatCost(info.getCostIn()) + "/$"
                    + formatCost(info.getCostOut()) + " per Mtok");
        }
        if (info.isVision()) {
            parts.add("vision");
        }
        if (info.isReasoning()) {
            parts.add("thinking");
        }
        return String.join(" · ", parts);
    }

    static String secondLineFor(String modelId, ModelCapabilityCatalog catalog) {
        String metadata = metadataFor(modelId, catalog);
        if (!metadata.isEmpty()) {
            return metadata;
        }
        if (modelId != null) {
            if (modelId.startsWith("codex:")) {
                return "Uses your ChatGPT plan";
            }
            if (modelId.startsWith("claude-code:")) {
                return "Uses your Claude plan";
            }
            if (modelId.startsWith("opencode:")) {
                return "OpenCode";
            }
            if (modelId.startsWith("openrouter:")) {
                return "OpenRouter";
            }
        }
        String provider = ModelDisplay.parse(modelId)[1];
        return provider.isEmpty() ? "Model" : provider + " model";
    }

    /** Compact token count: 1048576 → "1M", 1500000 → "1.5M", 131072 → "131k". */
    static String formatContext(long tokens) {
        if (tokens >= 1_000_000) {
            long whole = tokens / 1_000_000;
            long tenth = (tokens % 1_000_000) / 100_000;
            return tenth == 0 ? whole + "M" : whole + "." + tenth + "M";
        }
        if (tokens >= 1_000) {
            return Math.round(tokens / 1000.0) + "k";
        }
        return Long.toString(tokens);
    }

    /** Trailing-zero-free price: 10.0 → "10", 1.25 → "1.25", 0.075 → "0.075". */
    static String formatCost(double perMtok) {
        return new BigDecimal(Double.toString(perMtok)).stripTrailingZeros().toPlainString();
    }

    /** Escapes the HTML specials that could appear in a model id. */
    static String escapeHtml(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    static String ellipsize(String text, FontMetrics fm, int maxWidth) {
        if (text == null) {
            return "";
        }
        if (text.isEmpty() || fm.stringWidth(text) <= maxWidth) {
            return text;
        }
        String ellipsis = "…";
        if (fm.stringWidth(ellipsis) > maxWidth) {
            return "";
        }
        int prefixEnd = 0;
        for (int offset = 0; offset < text.length();) {
            int next = offset + Character.charCount(text.codePointAt(offset));
            if (fm.stringWidth(text.substring(0, next) + ellipsis) > maxWidth) {
                break;
            }
            prefixEnd = next;
            offset = next;
        }
        return text.substring(0, prefixEnd) + ellipsis;
    }

    @Override
    public Component getListCellRendererComponent(
            JList<?> list, Object value, int index,
            boolean isSelected, boolean cellHasFocus) {
        String modelId = value == null ? "" : value.toString();
        String[] parts = ModelDisplay.parse(modelId);
        String friendly = ModelDisplay.friendlyName(modelId);
        String rawSecondLine = secondLineFor(modelId, catalog);
        String fullSecondLine = (!parts[0].equalsIgnoreCase(friendly) && !parts[0].isEmpty())
                ? (rawSecondLine.isEmpty() ? parts[0] : parts[0] + " · " + rawSecondLine)
                : rawSecondLine;
        boolean pinned = prefs.isPinned(modelId);
        boolean recommendedForAgent = featuredModels.contains(modelId)
                && CommandDispatcher.isAgentCapableModel(modelId);

        Component c = super.getListCellRendererComponent(
                list, modelId, index, isSelected, cellHasFocus);
        javax.swing.JLabel label = (javax.swing.JLabel) c;
        Font caption = UiTokens.caption(label.getFont());
        int checkSize = label.getFont().getSize();
        // Hover and arrow keys move the list selection independently of the active model.
        boolean current = modelId.equals(currentModel);
        currentCheck = current ? ActionIcons.check(checkSize) : null;
        label.getAccessibleContext().setAccessibleName(friendly + ", " + parts[1]
                + (current ? ", current model" : "")
                + (recommendedForAgent ? ", " + RECOMMENDATION : "") + ", " + fullSecondLine);
        label.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_2, UiTokens.SPACE_3,
                UiTokens.SPACE_2, UiTokens.SPACE_3 + checkSize + UiTokens.SPACE_1));
        Color outlineStarColor = isSelected ? ThemeColors.foreground() : ThemeColors.secondaryText();
        label.setIcon(pinned ? StarIcons.filled(STAR_SIZE) : StarIcons.outline(STAR_SIZE, outlineStarColor));
        label.setIconTextGap(UiTokens.SPACE_1);
        label.setToolTipText(null);
        String title = friendly;
        String secondLine = fullSecondLine;
        boolean recommendationInTitle = recommendedForAgent;
        if (list.getWidth() > 0) {
            Insets insets = label.getInsets();
            Font labelFont = label.getFont();
            FontMetrics regularMetrics = label.getFontMetrics(labelFont);
            FontMetrics boldMetrics = label.getFontMetrics(labelFont.deriveFont(Font.BOLD));
            FontMetrics smallMetrics = label.getFontMetrics(caption);
            int textWidth = list.getWidth() - insets.left - insets.right
                    - STAR_SIZE - label.getIconTextGap() - UiTokens.SPACE_2;
            int providerWidth = parts[1].isEmpty()
                    ? 0 : regularMetrics.stringWidth(" · " + parts[1]);
            if (recommendedForAgent && boldMetrics.stringWidth(title) + providerWidth
                    + smallMetrics.stringWidth(" · " + RECOMMENDATION) > textWidth) {
                recommendationInTitle = false;
                fullSecondLine = RECOMMENDATION + " · " + fullSecondLine;
            }
            title = ellipsize(title, boldMetrics, textWidth - providerWidth);
            secondLine = ellipsize(fullSecondLine, smallMetrics, textWidth);
            if (!title.equals(friendly) || !secondLine.equals(fullSecondLine)) {
                label.setToolTipText(friendly + " (" + modelId + ")");
            }
        }

        Color primary = ThemeColors.foreground();
        Color secondary = isSelected ? primary : ThemeColors.secondaryText();
        Color background = isSelected ? ThemeColors.selectedBackground() : ThemeColors.elevatedSurface();
        Color accent = ThemeColors.accentText(background);
        StringBuilder html = new StringBuilder("<html>");
        html.append("<nobr><span style='color:rgb(").append(primary.getRed()).append(',')
                .append(primary.getGreen()).append(',').append(primary.getBlue())
                .append(");'><b>").append(escapeHtml(title)).append("</b>");
        if (!parts[1].isEmpty()) {
            html.append(" · ").append(escapeHtml(parts[1]));
        }
        if (recommendationInTitle) {
            html.append(" <span style='color:rgb(").append(accent.getRed()).append(',')
                    .append(accent.getGreen()).append(',').append(accent.getBlue())
                    .append(");font-size:").append(caption.getSize()).append("pt;'>· ")
                    .append(RECOMMENDATION).append("</span>");
        }
        html.append("</span></nobr>");
        html.append("<br><nobr><span style='color:rgb(")
                .append(secondary.getRed()).append(',')
                .append(secondary.getGreen()).append(',').append(secondary.getBlue())
                .append(");font-size:").append(caption.getSize()).append("pt;'>").append(escapeHtml(secondLine))
                .append("</span></nobr>");
        html.append("</html>");
        label.setText(html.toString());
        label.setOpaque(true);
        label.setBackground(background);
        return label;
    }
}
