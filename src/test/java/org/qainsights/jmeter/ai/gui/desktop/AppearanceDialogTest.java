package org.qainsights.jmeter.ai.gui.desktop;

import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JSpinner;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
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
    void pickingAnEditorFontAndSizeInTheOpenDialogUpdatesTheSample() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        var start = Appearance.defaults(false);
        var previews = new LinkedBlockingQueue<Appearance>();
        var opened = new LinkedBlockingQueue<AppearanceDialog>();
        // The dialog is modal, so this call returns only after dispose.
        SwingUtilities.invokeLater(() -> {
            var dialog = new AppearanceDialog(null, start, previews::add);
            opened.add(dialog);
            dialog.showPreview();
        });
        var dialog = opened.poll(20, TimeUnit.SECONDS);
        assertNotNull(dialog);
        try {
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(dialog.isShowing());
                combo(dialog, "Editor font").setSelectedItem("Geist Mono");
                editorSize(dialog).setValue(20);
            });
            var chosen = previews.poll(20, TimeUnit.SECONDS);
            assertEquals(withEditor(start, "Geist Mono", 20, 100), chosen);
            SwingUtilities.invokeAndWait(() -> assertEquals(chosen.codeFont(),
                    only(dialog, RSyntaxTextArea.class).getFont()));
        } finally {
            SwingUtilities.invokeAndWait(dialog::dispose);
        }
    }

    @Test
    void noTimerKeepsRunningInTheSample() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        var start = Appearance.defaults(false);
        var opened = new LinkedBlockingQueue<AppearanceDialog>();
        var previews = new LinkedBlockingQueue<Appearance>();
        SwingUtilities.invokeLater(() -> {
            var dialog = new AppearanceDialog(null, start, previews::add);
            opened.add(dialog);
            dialog.showPreview();
        });
        var dialog = opened.poll(20, TimeUnit.SECONDS);
        assertNotNull(dialog);
        var code = only(dialog, RSyntaxTextArea.class);
        try {
            assertTimersStop(code, "after opening");
            SwingUtilities.invokeAndWait(() -> {
                combo(dialog, "Mode").setSelectedItem("Dark");
                combo(dialog, "Editor font").setSelectedItem("JetBrains Mono");
                editorSize(dialog).setValue(20);
            });
            assertNotNull(previews.poll(20, TimeUnit.SECONDS));
            assertTimersStop(code, "after changing mode, font and size");
        } finally {
            SwingUtilities.invokeAndWait(dialog::dispose);
        }
        assertTimersStop(code, "after closing");
    }

    /** RSyntaxTextArea has no public way to ask, so look at every timer it holds. */
    private static void assertTimersStop(RSyntaxTextArea code, String when) throws Exception {
        var running = new ArrayList<String>();
        for (long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5); System.nanoTime() < end; Thread.sleep(50)) {
            SwingUtilities.invokeAndWait(() -> {
                running.clear();
                for (Class<?> type = code.getClass(); type.getName().startsWith("org."); type = type.getSuperclass()) {
                    for (var field : type.getDeclaredFields()) {
                        if (!Timer.class.isAssignableFrom(field.getType())) continue;
                        field.setAccessible(true);
                        try {
                            if (field.get(code) instanceof Timer timer && timer.isRunning()) running.add(field.getName());
                        } catch (IllegalAccessException failure) {
                            throw new AssertionError(failure);
                        }
                    }
                }
            });
            if (running.isEmpty()) return;
        }
        fail(running + " still running " + when);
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
                int full = fitted(dialog, sample, 4000);
                int withoutSample = fitted(dialog, sample, 300);
                assertFalse(sample.isVisible());

                // Every step starts from a different height, like a zoom change does.
                for (int lost : new int[]{0, 2, 4, 1, 3}) {
                    assertEquals(full - lost * line, fitted(dialog, sample, full - lost * line), lost + " lines");
                    assertTrue(sample.isVisible());
                }
                assertEquals(full - 2 * line, fitted(dialog, sample, full - line - 1));
                assertEquals(withoutSample, fitted(dialog, sample, withoutSample));
                assertEquals(full, fitted(dialog, sample, 4000));
            } finally {
                dialog.dispose();
            }
        });
    }

    /** The height the dialog asks for. X11 can still report an earlier size right after packing. */
    private static int fitted(AppearanceDialog dialog, CodeSample sample, int screenHeight) {
        sample.preview(Appearance.defaults(false));
        dialog.fit(new Rectangle(0, 0, 4000, screenHeight));
        return dialog.getPreferredSize().height;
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

    private static JSpinner editorSize(Container root) {
        return descendants(root).stream().filter(JSpinner.class::isInstance).map(JSpinner.class::cast)
                .filter(spinner -> "Editor font size".equals(spinner.getAccessibleContext().getAccessibleName()))
                .findFirst().orElseThrow();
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
