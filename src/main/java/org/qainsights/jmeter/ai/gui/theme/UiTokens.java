package org.qainsights.jmeter.ai.gui.theme;

import java.awt.Font;
import javax.swing.UIManager;
import org.apache.jorphan.gui.JMeterUIDefaults;

public final class UiTokens {

    public static final int SPACE_1 = 4;
    public static final int SPACE_2 = 8;
    public static final int SPACE_3 = 12;
    public static final int SPACE_4 = 16;
    public static final int SPACE_5 = 20;
    public static final int SPACE_6 = 24;
    public static final int SPACE_8 = 32;

    public static final int RADIUS_SMALL = 8;
    public static final int RADIUS_MEDIUM = 12;
    public static final int RADIUS_LARGE = 18;
    public static final int RADIUS_PILL = 999;

    public static final int CONTROL_HEIGHT = 32;
    public static final int COMPACT_CONTROL_HEIGHT = 28;
    public static final int PILL_HEIGHT = 24;
    public static final int DIALOG_HEADER_HEIGHT = 48;
    public static final int DIALOG_HEADER_ICON_SIZE = 20;
    public static final int CHECKBOX_SIZE = 16;
    public static final int TABLE_ROW_HEIGHT = 28;
    public static final int ICON_BUTTON_SIZE = 32;
    public static final int MESSAGE_ACTION_SIZE = 24;
    public static final int MESSAGE_ACTION_ICON_SIZE = 14;
    public static final int THINKING_ICON_SIZE = 12;
    public static final int BUTTON_COMPACT_HORIZONTAL_INSET = 6;
    public static final int BUTTON_STANDARD_HORIZONTAL_INSET = 11;
    public static final int BUTTON_STANDARD_VERTICAL_INSET = 5;

    public static final int HEADER_COMPACT_WIDTH = 390;
    public static final int HEADER_CONTROL_HEIGHT = 28;
    public static final int HEADER_TEXT_BUTTON_WIDTH = 64;
    public static final int HEADER_ACTION_GAP = 4;
    public static final int COMPOSER_COMPACT_WIDTH = 453;
    public static final int COMPOSER_TOOL_WIDTH = 30;
    public static final int COMPOSER_COMPACT_TOOL_WIDTH = 27;
    public static final int COMPOSER_TOOL_ICON = 18;
    public static final int COMPOSER_MENU_ICON = 15;
    public static final int COMPOSER_INSET = 10;
    public static final int WELCOME_DEFAULT_WIDTH = 420;
    public static final int WELCOME_MIN_WIDTH = 220;
    public static final int WELCOME_MIN_HEIGHT = 180;
    public static final int SUGGESTION_ROW_HEIGHT = 42;
    public static final int EFFORT_MIN_WIDTH = 80;
    public static final int EFFORT_MIN_HEIGHT = 28;
    public static final int FAVORITE_WIDTH = 26;
    public static final int FAVORITE_HEIGHT = 28;
    public static final int PROMPT_DIALOG_MIN_WIDTH = 520;
    public static final int PROMPT_DIALOG_MIN_HEIGHT = 360;
    public static final int SKILLS_DIALOG_MIN_WIDTH = 540;
    public static final int SKILLS_DIALOG_MIN_HEIGHT = 420;
    public static final int SKILLS_LIST_WIDTH = 500;
    public static final int SKILLS_LIST_HEIGHT = 300;
    public static final int SKILL_EDIT_DIALOG_MIN_HEIGHT = 450;
    public static final int SKILL_REF_LIST_WIDTH = 240;
    public static final int SKILL_REF_LIST_HEIGHT = 72;
    public static final int SKILL_REF_DIALOG_MIN_WIDTH = 420;
    public static final int SKILL_REF_DIALOG_MIN_HEIGHT = 320;
    public static final int CONFIRMATION_MESSAGE_MAX_WIDTH = 420;

    private UiTokens() {
    }

    public static float zoom() {
        int percent = UIManager.getInt("FeatherWand.zoom");
        return percent > 0 ? percent / 100f : JMeterUIDefaults.INSTANCE.getScale();
    }

    public static Font interfaceFont() {
        return UIManager.getFont("FeatherWand.interfaceFont");
    }

    public static Font editorFont() {
        return UIManager.getFont("FeatherWand.editorFont");
    }

    public static Font title(Font base) {
        return TextRendering.kerned(font(base, Font.BOLD, 3f));
    }

    public static Font heading(Font base) {
        return TextRendering.kerned(font(base, Font.BOLD, 1f));
    }

    // Headings and labels kern their letter pairs. Body text does not, because Swing text fields
    // place the caret from unkerned widths and would drift from the painted letters.
    public static Font body(Font base) {
        return font(base, Font.PLAIN, 0f);
    }

    public static Font label(Font base) {
        return TextRendering.kerned(font(base, Font.BOLD, -1f));
    }

    /** Standard button text: body size, bold, so actions never read smaller than the copy around them. */
    public static Font button(Font base) {
        return font(base, Font.BOLD, 0f);
    }

    /** Compact button text: one step below body. */
    public static Font compactButton(Font base) {
        return font(base, Font.PLAIN, -1f);
    }

    public static Font caption(Font base) {
        return font(base, Font.PLAIN, -2f);
    }

    /** Monospace font scaled relative to the active UI font for metrics, code, and keycaps. */
    public static Font mono(Font base) {
        return mono(base, -1f);
    }

    /** Monospace font scaled by {@code delta} relative to the active UI font. */
    public static Font mono(Font base, float delta) {
        Font reference = base != null ? base : UIManager.getFont("Label.font");
        float targetSize = reference != null
                ? Math.max(10f, reference.getSize2D() + delta)
                : Math.max(10f, 12f + delta);
        Font editorFont = editorFont();
        if (editorFont == null) editorFont = UIManager.getFont("TextArea.font");
        if (editorFont != null && isMonospacedFamily(editorFont.getFamily())) {
            return editorFont.deriveFont(Font.PLAIN, targetSize);
        }
        return new Font(Font.MONOSPACED, Font.PLAIN, Math.round(targetSize)).deriveFont(targetSize);
    }

    private static boolean isMonospacedFamily(String family) {
        if (family == null) {
            return false;
        }
        String lower = family.toLowerCase(java.util.Locale.ROOT);
        return lower.contains("mono") || lower.contains("consolas")
                || lower.contains("menlo") || lower.contains("courier")
                || lower.contains("fira code") || lower.contains("source code");
    }

    private static Font font(Font base, int style, float delta) {
        Font resolved = base != null ? base : UIManager.getFont("Label.font");
        if (resolved == null) {
            resolved = new Font(Font.DIALOG, Font.PLAIN, 12);
        }
        return resolved.deriveFont(style, Math.max(10f, resolved.getSize2D() + delta));
    }
}
