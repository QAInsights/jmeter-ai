package org.qainsights.jmeter.ai.record;

import com.github.weisj.darklaf.LafManager;
import com.github.weisj.darklaf.theme.DarculaTheme;
import com.github.weisj.darklaf.theme.IntelliJTheme;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import javax.swing.JLabel;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.gui.ActionIcons;
import org.qainsights.jmeter.ai.gui.ZoomIcon;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Unit tests for {@link RecordingControlPanel}.
 */
class RecordingControlPanelTest {

    @Test
    void should_updateStatusLabel_when_controllerStateChanges() throws Exception {
        RecordingSessionController controller = new RecordingSessionController();
        RecordingArtifactStore store = mock(RecordingArtifactStore.class);

        RecordingControlPanel panel = new RecordingControlPanel(controller, store);
        JLabel statusLabel = null;
        JToggleButton recordButton = null;
        for (java.awt.Component comp : panel.getComponents()) {
            if (comp instanceof JLabel) {
                statusLabel = (JLabel) comp;
            } else if (comp instanceof JToggleButton) {
                recordButton = (JToggleButton) comp;
            }
        }

        assertNotNull(recordButton);
        assertEquals(new ZoomIcon(ActionIcons.recordIcon()), recordButton.getIcon());
        assertEquals(16, recordButton.getIcon().getIconWidth());
        assertEquals(16, recordButton.getIcon().getIconHeight());
        assertEquals("Record", recordButton.getAccessibleContext().getAccessibleName());
        assertTrue(recordButton.getPreferredSize().width
                >= org.qainsights.jmeter.ai.gui.theme.UiTokens.HEADER_TEXT_BUTTON_WIDTH);
        assertEquals(org.qainsights.jmeter.ai.gui.theme.UiTokens.HEADER_CONTROL_HEIGHT,
                recordButton.getPreferredSize().height);
        assertNotNull(statusLabel);
        assertFalse(statusLabel.isVisible());
        assertNull(statusLabel.getIcon());

        // Start session to change state to ARMED
        SessionConfig config = new SessionConfig("Intent", "https://example.com", "chromium");
        controller.startSession(config, "testDir");

        // The label is updated via SwingUtilities.invokeLater
        waitForLabelText(statusLabel, "Armed");
        assertTrue(statusLabel.isVisible());
        assertNotNull(statusLabel.getIcon());

        // Stop session to transition back to OFF
        controller.transitionTo(RecordingSessionState.OFF);
        SwingUtilities.invokeAndWait(() -> { });
        assertFalse(statusLabel.isVisible());
        assertNull(statusLabel.getIcon());
    }

    @Test
    void compactModeShowsOnlyAnAccessibleDotDuringCapture() throws Exception {
        RecordingSessionController controller = new RecordingSessionController();
        RecordingControlPanel panel = new RecordingControlPanel(
                controller, mock(RecordingArtifactStore.class));
        JLabel status = findStatusLabel(panel);
        assertNotNull(status);

        controller.startSession(new SessionConfig("Intent", "https://example.com", "chromium"), "testDir");
        controller.transitionTo(RecordingSessionState.PREFLIGHT);
        controller.transitionTo(RecordingSessionState.PLANNING);
        controller.transitionTo(RecordingSessionState.EXECUTING);
        SwingUtilities.invokeAndWait(() -> panel.setCompact(true));
        assertTrue(status.isVisible());
        assertNull(status.getText());
        assertNotNull(status.getIcon());
        assertEquals("Recording", status.getToolTipText());
        assertEquals("Recording", status.getAccessibleContext().getAccessibleName());

        controller.transitionTo(RecordingSessionState.CANCELLED);
        SwingUtilities.invokeAndWait(() -> { });
        assertFalse(status.isVisible());
        assertNull(status.getToolTipText());
    }

    private static void waitForLabelText(JLabel label, String expected) throws Exception {
        // A congested EDT during a full suite run can delay the invokeLater
        // update far beyond a fixed sleep; poll the text on the EDT instead.
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (System.nanoTime() < deadline) {
            AtomicReference<String> text = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> text.set(label.getText()));
            if (expected.equals(text.get())) {
                return;
            }
            Thread.sleep(25);
        }
        assertEquals(expected, label.getText());
    }

    @Test
    void recordButtonPreferredWidthExpandsToFitLargeFont() {
        RecordingControlPanel panel = new RecordingControlPanel(
                new RecordingSessionController(), mock(RecordingArtifactStore.class));
        JToggleButton recordButton = findRecordButton(panel);
        assertNotNull(recordButton);

        recordButton.setFont(recordButton.getFont().deriveFont(30f));

        int textWidthWithInsets = recordButton.getFontMetrics(recordButton.getFont())
                .stringWidth(recordButton.getText())
                + recordButton.getIcon().getIconWidth() + recordButton.getIconTextGap()
                + recordButton.getInsets().left + recordButton.getInsets().right;
        assertTrue(recordButton.getPreferredSize().width
                > org.qainsights.jmeter.ai.gui.theme.UiTokens.HEADER_TEXT_BUTTON_WIDTH);
        assertTrue(recordButton.getPreferredSize().width >= textWidthWithInsets);
        assertEquals(org.qainsights.jmeter.ai.gui.theme.UiTokens.HEADER_CONTROL_HEIGHT,
                recordButton.getPreferredSize().height);
    }

    @Test
    void rendersScreenshotsWhenRequested() throws Exception {
        String screenshotDirectory = System.getProperty("record.icon.screenshots");
        if (screenshotDirectory == null) {
            return;
        }
        Path directory = Files.createDirectories(Path.of(screenshotDirectory));
        var previousTheme = LafManager.getTheme();
        var previousLaf = UIManager.getLookAndFeel();
        try {
            for (boolean dark : new boolean[]{true, false}) {
                for (int scale : new int[]{1, 2}) {
                    boolean useDark = dark;
                    int deviceScale = scale;
                    SwingUtilities.invokeAndWait(() -> {
                        LafManager.install(useDark ? new DarculaTheme() : new IntelliJTheme());
                        RecordingControlPanel panel = new RecordingControlPanel(
                                new RecordingSessionController(), mock(RecordingArtifactStore.class));
                        JToggleButton button = findRecordButton(panel);
                        Dimension size = button.getPreferredSize();
                        button.setSize(size);
                        button.doLayout();
                        BufferedImage image = new BufferedImage(
                                size.width * deviceScale, size.height * deviceScale, BufferedImage.TYPE_INT_ARGB);
                        Graphics2D graphics = image.createGraphics();
                        try {
                            graphics.scale(deviceScale, deviceScale);
                            button.paint(graphics);
                        } finally {
                            graphics.dispose();
                        }
                        String theme = useDark ? "darcula" : "light";
                        try {
                            ImageIO.write(image, "png",
                                    directory.resolve(theme + "-uiscale" + deviceScale + ".png").toFile());
                        } catch (IOException exception) {
                            throw new AssertionError(exception);
                        }
                    });
                }
            }
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                LafManager.setTheme(previousTheme);
                if (!(previousLaf instanceof com.github.weisj.darklaf.DarkLaf)) {
                    try {
                        UIManager.setLookAndFeel(previousLaf);
                    } catch (javax.swing.UnsupportedLookAndFeelException exception) {
                        throw new AssertionError(exception);
                    }
                }
            });
        }
    }

    private static JToggleButton findRecordButton(RecordingControlPanel panel) {
        for (java.awt.Component component : panel.getComponents()) {
            if (component instanceof JToggleButton) {
                return (JToggleButton) component;
            }
        }
        return null;
    }

    private static JLabel findStatusLabel(RecordingControlPanel panel) {
        for (java.awt.Component component : panel.getComponents()) {
            if (component instanceof JLabel) {
                return (JLabel) component;
            }
        }
        return null;
    }
}
