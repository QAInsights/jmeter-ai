package org.qainsights.jmeter.ai.gui;

import java.awt.Color;
import java.awt.Font;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JTextArea;
import javax.swing.UIManager;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/** Remembers how each text was styled, so a theme or zoom change can be applied to an open window. */
final class ChaosStyles {

    private final List<Runnable> styles = new ArrayList<>();

    <T extends JComponent> T style(T component, Function<Font, Font> font, Supplier<Color> color) {
        Runnable style = () -> {
            component.setFont(font.apply(UIManager.getFont("Label.font")));
            component.setForeground(color.get());
        };
        style.run();
        styles.add(style);
        return component;
    }

    JLabel caption(String text) {
        return style(LabelUtils.plain(text), UiTokens::caption, () -> ThemeColors.secondaryText(ThemeColors.canvas()));
    }

    /** Read-only text that wraps. */
    JTextArea text(String text, Supplier<Color> color) {
        JTextArea area = ConnectorsDialog.wrappingText(text);
        styles.add(() -> area.setBorder(BorderFactory.createEmptyBorder()));
        return style(area, UiTokens::body, color);
    }

    void refresh() {
        styles.forEach(Runnable::run);
    }
}
