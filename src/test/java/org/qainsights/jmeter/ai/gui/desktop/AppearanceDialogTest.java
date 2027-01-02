package org.qainsights.jmeter.ai.gui.desktop;

import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.fife.ui.rsyntaxtextarea.SyntaxConstants;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

class AppearanceDialogTest {
    @Test
    void studioThemesReplaceTheAccentAndEachModeKeepsItsChoice() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            var dialog = new AppearanceDialog(null, Appearance.defaults(true), next -> { });
            try {
                JComboBox<?> mode = combo(dialog, "Mode");
                JComboBox<?> theme = combo(dialog, "Theme");
                var accent = (JButton) labelled(dialog, "Accent");
                assertEquals(WorkspaceTheme.choices(true).size(), theme.getItemCount());
                assertTrue(accent.isEnabled());
                String chosen = accent.getText();

                theme.setSelectedItem(WorkspaceTheme.NORD);
                assertFalse(accent.isEnabled());
                assertEquals("Set by theme", accent.getText());

                mode.setSelectedItem("Light");
                assertEquals(WorkspaceTheme.FEATHER_WAND_LIGHT, theme.getSelectedItem());
                assertTrue(accent.isEnabled());
                assertEquals(chosen, accent.getText());

                mode.setSelectedItem("Dark");
                assertEquals(WorkspaceTheme.NORD, theme.getSelectedItem());
            } finally {
                dialog.dispose();
            }
        });
    }

    @Test
    void sampleFollowsTheEditorFontAndSizeWithoutChangingTheDialogWidth() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            var start = Appearance.defaults(false);
            var dialog = new AppearanceDialog(null, start, next -> { });
            try {
                var sample = only(dialog, CodeSample.class);
                var code = only(sample, RSyntaxTextArea.class);
                assertEquals(CodeSample.GROOVY, code.getText());
                assertEquals(SyntaxConstants.SYNTAX_STYLE_GROOVY, code.getSyntaxEditingStyle());
                assertEquals(start.codeFont(), code.getFont());
                int width = dialog.getPreferredSize().width;

                for (String family : Appearance.EDITOR_FONTS) {
                    for (int size : new int[]{11, Appearance.MAX_EDITOR_SIZE}) {
                        var chosen = withEditor(start, family, size, 100);
                        sample.preview(chosen);
                        assertEquals(chosen.codeFont(), code.getFont());
                        assertEquals(family + ", size " + size, code.getAccessibleContext()
                                .getAccessibleDescription().replace("Groovy sample in ", ""));
                        assertEquals(width, dialog.getPreferredSize().width, family + " " + size);
                    }
                }
            } finally {
                dialog.dispose();
            }
        });
    }

    @Test
    void sampleFitsAtEveryZoom() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            var sample = new CodeSample();
            var code = only(sample, RSyntaxTextArea.class);
            for (String family : Appearance.EDITOR_FONTS) {
                for (int zoom = Appearance.MIN_ZOOM; zoom <= Appearance.MAX_ZOOM; zoom += Appearance.ZOOM_STEP) {
                    var style = withEditor(Appearance.defaults(true), family, Appearance.MAX_EDITOR_SIZE, zoom);
                    sample.preview(style);
                    var metrics = code.getFontMetrics(style.codeFont());
                    int widest = CodeSample.GROOVY.lines().mapToInt(metrics::stringWidth).max().orElseThrow();
                    assertTrue(code.getPreferredSize().width >= widest, family + " at " + zoom + "%");
                }
            }
        });
    }

    @Test
    void sampleIsReadByScreenReadersButTakesNoFocusOrClicks() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            var dialog = new AppearanceDialog(null, Appearance.defaults(false), next -> { });
            try {
                var code = only(dialog, RSyntaxTextArea.class);
                assertEquals("Editor font preview", code.getAccessibleContext().getAccessibleName());
                assertFalse(code.isEditable());
                assertFalse(code.isFocusable());
                assertNotSame(code, SwingUtilities.getDeepestComponentAt(code.getParent(),
                        code.getX() + code.getWidth() / 2, code.getY() + code.getHeight() / 2));
            } finally {
                dialog.dispose();
            }
        });
    }

    @Test
    void shortScreenTakesWholeLinesFromTheSampleBeforeAnythingElse() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            var dialog = new AppearanceDialog(null, Appearance.defaults(false), next -> { });
            try {
                var sample = only(dialog, CodeSample.class);
                int line = only(sample, RSyntaxTextArea.class).getLineHeight();
                var tall = new Rectangle(0, 0, 4000, 4000);
                // The constructor fits the real display, which can be short too.
                sample.preview(Appearance.defaults(false));
                dialog.fit(tall);
                int full = dialog.getHeight();

                dialog.fit(new Rectangle(0, 0, 4000, full));
                assertEquals(full, dialog.getHeight());

                sample.preview(Appearance.defaults(false));
                dialog.fit(new Rectangle(0, 0, 4000, full - line - 1));
                assertEquals(full - 2 * line, dialog.getHeight());
                assertTrue(sample.isVisible());

                sample.preview(Appearance.defaults(false));
                dialog.fit(new Rectangle(0, 0, 4000, 300));
                assertFalse(sample.isVisible());

                sample.preview(Appearance.defaults(false));
                dialog.fit(tall);
                assertTrue(sample.isVisible());
                assertEquals(full, dialog.getHeight());
            } finally {
                dialog.dispose();
            }
        });
    }

    @Test
    void dialogMovesOnlyWhenAnEdgeIsOffTheUsableScreen() {
        // A second monitor above the first, with a 40 px taskbar.
        var screen = new Rectangle(0, -768, 1366, 728);
        assertEquals(-700, AppearanceDialog.yOnScreen(-700, 600, screen));
        assertEquals(-716, AppearanceDialog.yOnScreen(-700, 676, screen));
        assertEquals(-768, AppearanceDialog.yOnScreen(-700, 900, screen));
        assertEquals(-768, AppearanceDialog.yOnScreen(-780, 600, screen));
    }

    private static Appearance withEditor(Appearance base, String family, int size, int zoom) {
        return new Appearance(base.dark(), base.accent(), base.family(), base.size(), family, size, zoom,
                base.compact(), base.methods(), base.guides(), base.lastRun(), base.lastRunAggregate(),
                base.lightTheme(), base.darkTheme());
    }

    private static <T extends Component> T only(Container root, Class<T> type) {
        var found = descendants(root).stream().filter(type::isInstance).map(type::cast).toList();
        assertEquals(1, found.size());
        return found.get(0);
    }

    private static JComboBox<?> combo(Container root, String text) {
        return (JComboBox<?>) labelled(root, text);
    }

    private static Component labelled(Container root, String text) {
        return descendants(root).stream()
                .filter(component -> component instanceof JLabel label && text.equals(label.getText()) && label.getLabelFor() != null)
                .map(component -> ((JLabel) component).getLabelFor()).findFirst().orElseThrow();
    }

    private static List<Component> descendants(Container root) {
        var found = new ArrayList<Component>();
        for (Component child : root.getComponents()) {
            found.add(child);
            if (child instanceof Container nested) found.addAll(descendants(nested));
        }
        return found;
    }
}
