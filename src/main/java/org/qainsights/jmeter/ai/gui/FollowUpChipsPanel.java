package org.qainsights.jmeter.ai.gui;

import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import javax.swing.BorderFactory;
import javax.swing.JPanel;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/**
 * Compact row of 2–3 context-aware follow-up chips shown after the latest
 * assistant reply to keep momentum going and surface built-in capabilities.
 */
final class FollowUpChipsPanel extends JPanel {

    record Suggestion(String label, String prompt) {
    }

    private static final int MAX_CHIPS = 3;
    private static final int MAX_LABEL = 40;
    private static final Pattern HTTP_ERROR_CODE = Pattern.compile("(?<!\\d)(?:401|403|404|500)(?!\\d)");

    private final List<QuietButton> buttons = new ArrayList<>();

    FollowUpChipsPanel(List<Suggestion> suggestions, Font font, Consumer<Suggestion> onPick) {
        super(new WrapLayout(FlowLayout.LEFT, UiTokens.SPACE_2, UiTokens.SPACE_1));
        setOpaque(false);
        setAlignmentX(Component.LEFT_ALIGNMENT);
        setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_2, UiTokens.SPACE_3, UiTokens.SPACE_3, UiTokens.SPACE_3));
        for (Suggestion suggestion : suggestions) {
            QuietButton chip = new QuietButton(suggestion.label(), QuietButton.Kind.OUTLINED).compact();
            if (font != null) {
                chip.setFont(UiTokens.caption(font));
            }
            chip.putClientProperty("html.disable", Boolean.TRUE);
            chip.setToolTipText(suggestion.prompt());
            chip.getAccessibleContext().setAccessibleName("Follow-up: " + suggestion.label());
            chip.addActionListener(event -> {
                if (onPick != null) {
                    onPick.accept(suggestion);
                }
            });
            buttons.add(chip);
            add(chip);
        }
    }

    static List<Suggestion> suggestFor(String replyMarkdown) {
        return suggestFor(replyMarkdown, List.of());
    }

    /** {@code modelSuggestions} are messages the model proposed for this reply; they come before the built-in ones. */
    static List<Suggestion> suggestFor(String replyMarkdown, List<String> modelSuggestions) {
        String text = replyMarkdown == null ? "" : replyMarkdown.toLowerCase(Locale.ROOT);
        Map<String, Suggestion> picked = new LinkedHashMap<>();
        for (String prompt : modelSuggestions) {
            add(picked, prompt.length() <= MAX_LABEL ? prompt
                    : prompt.substring(0, MAX_LABEL - 1).stripTrailing() + "\u2026", prompt);
        }

        if (containsAny(text, "login", "auth", "token", "session", "cookie", "csrf", "correlat")) {
            add(picked, "Parameterize login",
                    "Help me parameterize credentials and correlate dynamic tokens in this plan");
        }
        if (containsAny(text, "error", "fail", "exception", "timeout")
                || HTTP_ERROR_CODE.matcher(text).find()) {
            add(picked, "Make it pass", "@fix");
            add(picked, "Diagnose errors",
                    "@testplan Diagnose the root cause of these failures and suggest fixes");
        }
        if (containsAny(text, "http", "sampler", "thread group", "request", "endpoint", "added", "created")) {
            add(picked, "Add think time",
                    "Add realistic think time timers between requests in the test plan");
            add(picked, "Add SLA assertions", "@sla under 1000 ms and no 5xx");
            add(picked, "Make it pass", "@fix");
        }
        if (containsAny(text, "load", "rps", "throughput", "users", "ramp", "workload", "sla")) {
            add(picked, "Design workload", "@load 100 rps for 10 minutes with 2 min ramp-up");
            add(picked, "Add SLA assertions", "@sla under 800 ms and no 5xx");
        }

        // Fill remaining slots up to MAX_CHIPS with high-value defaults
        add(picked, "Add think time",
                "Add realistic think time timers between requests in the test plan");
        add(picked, "Parameterize login",
                "Help me parameterize credentials and correlate dynamic tokens in this plan");
        add(picked, "Make it pass", "@fix");

        List<Suggestion> result = new ArrayList<>();
        for (Suggestion s : picked.values()) {
            if (result.size() >= MAX_CHIPS) {
                break;
            }
            result.add(s);
        }
        return List.copyOf(result);
    }

    private static void add(Map<String, Suggestion> map, String label, String prompt) {
        map.putIfAbsent(label, new Suggestion(label, prompt));
    }

    private static boolean containsAny(String haystack, String... needles) {
        for (String needle : needles) {
            if (haystack.contains(needle)) {
                return true;
            }
        }
        return false;
    }

    List<QuietButton> chipButtons() {
        return List.copyOf(buttons);
    }

    void applyFont(Font font) {
        if (font != null) {
            Font caption = UiTokens.caption(font);
            for (QuietButton button : buttons) {
                button.setFont(caption);
            }
            revalidate();
        }
    }

    void applyTheme() {
        java.awt.Color fg = org.qainsights.jmeter.ai.gui.theme.ThemeColors.foreground();
        for (QuietButton button : buttons) {
            button.setForeground(fg);
        }
        repaint();
    }

    @Override
    public Dimension getPreferredSize() {
        int availableWidth = availableWidth();
        if (availableWidth > 0 && getLayout() instanceof WrapLayout layout) {
            return layout.preferredLayoutSizeForWidth(this, availableWidth);
        }
        return super.getPreferredSize();
    }

    @Override
    public Dimension getMaximumSize() {
        int availableWidth = availableWidth();
        int height = availableWidth > 0 && getLayout() instanceof WrapLayout layout
                ? layout.preferredLayoutSizeForWidth(this, availableWidth).height
                : getPreferredSize().height;
        return new Dimension(Integer.MAX_VALUE, height);
    }

    private int availableWidth() {
        if (getParent() != null && getParent().getWidth() > 0) {
            java.awt.Insets parentInsets = getParent().getInsets();
            return Math.max(1, getParent().getWidth() - parentInsets.left - parentInsets.right);
        }
        return getWidth();
    }
}
