package org.qainsights.jmeter.ai.gui;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.BorderLayout;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Robot;
import java.awt.Toolkit;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JFrame;
import javax.swing.JButton;
import javax.swing.Action;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.KeyStroke;
import javax.swing.ListCellRenderer;
import javax.swing.SwingUtilities;

import org.qainsights.jmeter.ai.service.prefs.ModelSelectorPreferences;
import org.qainsights.jmeter.ai.service.reasoning.ModelCapabilityCatalog;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for {@link ModelPickerPopup}: the filter/sort pipeline (pinned
 * first in pin order, then recents most-recent-first, then featured, then
 * alphabetical; matching on id, display name, or provider) and popup
 * construction with initial selection.
 */
class ModelPickerPopupTest {

    @TempDir
    Path tempDir;

    private ModelSelectorPreferences prefs() {
        return ModelSelectorPreferences.load(tempDir.resolve("preferences.json"));
    }

    private static final List<String> MODELS = List.of(
            "openai:gpt-5.1",
            "claude-opus-4-8",
            "google:gemini-2.5-pro",
            "openai:gpt-4o");

    @Test
    void noCurationSortsAlphabeticallyByDisplayName() {
        List<String> sorted = ModelPickerPopup.filterAndSort(MODELS, "", prefs());
        assertEquals(List.of(
                "claude-opus-4-8",
                "google:gemini-2.5-pro",
                "openai:gpt-4o",
                "openai:gpt-5.1"), sorted);
    }

    @Test
    void featuredModelsFollowPinnedAndRecentModelsAndPrecedeAlphabeticalRemainder() {
        List<String> models = List.of(
                "openrouter:zulu/needle-z",
                "openrouter:alpha/needle-a",
                "openrouter:beta/needle-b",
                "openrouter:charlie/other");
        List<String> featured = List.of(
                "openrouter:zulu/needle-z",
                "openrouter:alpha/needle-a",
                "openrouter:missing/not-listed");

        assertEquals(List.of(
                        "openrouter:zulu/needle-z",
                        "openrouter:alpha/needle-a",
                        "openrouter:beta/needle-b",
                        "openrouter:charlie/other"),
                ModelPickerPopup.filterAndSort(models, "", prefs(), featured));

        ModelSelectorPreferences curatedPrefs = prefs();
        curatedPrefs.togglePinned("openrouter:charlie/other");
        curatedPrefs.recordUse("openrouter:beta/needle-b");
        assertEquals(List.of(
                        "openrouter:charlie/other",
                        "openrouter:beta/needle-b",
                        "openrouter:zulu/needle-z",
                        "openrouter:alpha/needle-a"),
                ModelPickerPopup.filterAndSort(models, "", curatedPrefs, featured));
    }

    @Test
    void filteringKeepsFeaturedOrderAndIgnoresMissingFeaturedIds() {
        List<String> models = List.of(
                "openrouter:zulu/needle-z",
                "openrouter:alpha/needle-a",
                "openrouter:beta/needle-b",
                "openrouter:charlie/other");

        assertEquals(List.of(
                        "openrouter:zulu/needle-z",
                        "openrouter:alpha/needle-a",
                        "openrouter:beta/needle-b"),
                ModelPickerPopup.filterAndSort(models, "needle", prefs(), List.of(
                        "openrouter:zulu/needle-z",
                        "openrouter:missing/needle-m",
                        "openrouter:alpha/needle-a")));
    }

    @Test
    void opencodeConfiguredModelsKeepFeaturedOrderAheadOfOtherModels() {
        List<String> models = List.of(
                "opencode:opencode/beam-free",
                "opencode:opencode/big-pickle",
                "opencode:opencode/nemotron-3.5-lightning-free",
                "opencode:default");

        assertEquals(List.of(
                        "opencode:default",
                        "opencode:opencode/nemotron-3.5-lightning-free",
                        "opencode:opencode/big-pickle",
                        "opencode:opencode/beam-free"),
                ModelPickerPopup.filterAndSort(models, "", prefs(), List.of(
                        "opencode:default",
                        "opencode:opencode/nemotron-3.5-lightning-free",
                        "opencode:opencode/big-pickle")));
    }

    @Test
    void pinnedComeFirstInPinOrder() {
        ModelSelectorPreferences prefs = prefs();
        prefs.togglePinned("openai:gpt-4o");
        prefs.togglePinned("claude-opus-4-8");
        List<String> sorted = ModelPickerPopup.filterAndSort(MODELS, "", prefs);
        assertEquals(List.of(
                "openai:gpt-4o",
                "claude-opus-4-8",
                "google:gemini-2.5-pro",
                "openai:gpt-5.1"), sorted);
    }

    @Test
    void recentsSortAfterPinsMostRecentFirst() {
        ModelSelectorPreferences prefs = prefs();
        prefs.togglePinned("google:gemini-2.5-pro");
        prefs.recordUse("openai:gpt-4o");
        prefs.recordUse("openai:gpt-5.1");
        List<String> sorted = ModelPickerPopup.filterAndSort(MODELS, "", prefs);
        assertEquals(List.of(
                "google:gemini-2.5-pro",
                "openai:gpt-5.1",
                "openai:gpt-4o",
                "claude-opus-4-8"), sorted);
    }

    @Test
    void filterMatchesDisplayNameCaseInsensitively() {
        assertEquals(List.of("openai:gpt-4o", "openai:gpt-5.1"),
                ModelPickerPopup.filterAndSort(MODELS, "GPT", prefs()));
        assertEquals(List.of("google:gemini-2.5-pro"),
                ModelPickerPopup.filterAndSort(MODELS, "gemini", prefs()));
        assertEquals(List.of("claude-sonnet-4-6"),
                ModelPickerPopup.filterAndSort(List.of("claude-sonnet-4-6"), "Claude Sonnet", prefs()));
    }

    @Test
    void filterMatchesProviderAndRawId() {
        assertEquals(List.of("openai:gpt-4o", "openai:gpt-5.1"),
                ModelPickerPopup.filterAndSort(MODELS, "openai", prefs()));
        assertEquals(List.of("claude-opus-4-8"),
                ModelPickerPopup.filterAndSort(MODELS, "anthropic", prefs()));
        assertEquals(List.of("google:gemini-2.5-pro"),
                ModelPickerPopup.filterAndSort(MODELS, "google:", prefs()));
    }

    @Test
    void emptyAndNullFiltersMatchEverything() {
        assertEquals(4, ModelPickerPopup.filterAndSort(MODELS, null, prefs()).size());
        assertEquals(4, ModelPickerPopup.filterAndSort(MODELS, "  ", prefs()).size());
        assertTrue(ModelPickerPopup.filterAndSort(MODELS, "nonexistent", prefs()).isEmpty());
    }

    @Test
    void blankSpaceBelowTheLastModelIsNotASelectableRow() {
        JList<String> models = new JList<>(new String[] { "first", "second" });
        models.setFixedCellHeight(20);
        models.setSize(200, 100);
        assertEquals(1, ModelPickerPopup.modelIndexAt(models, new Point(10, 25)));
        assertEquals(1, models.locationToIndex(new Point(10, 60)));
        assertEquals(-1, ModelPickerPopup.modelIndexAt(models, new Point(10, 60)));
    }

    @Test
    void movingFromAModelRowToBlankSpaceClearsTheHighlight() throws Exception {
        withPickerList((models, row, blank) -> {
            models.dispatchEvent(mouseEvent(models, MouseEvent.MOUSE_MOVED, row, MouseEvent.NOBUTTON));
            assertEquals(0, models.getSelectedIndex());

            models.dispatchEvent(mouseEvent(models, MouseEvent.MOUSE_MOVED, blank, MouseEvent.NOBUTTON));
            assertTrue(models.isSelectionEmpty());
        });
    }

    @Test
    void filterArrowsSelectTheFirstOrLastRowAfterTheHighlightClears() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            JFrame owner = new JFrame();
            ModelPickerPopup popup = new ModelPickerPopup(owner, MODELS, null, prefs(),
                    ModelCapabilityCatalog.getInstance());
            try {
                var content = popup.getContentPane();
                var filter = ((BorderLayout) content.getLayout()).getLayoutComponent(BorderLayout.NORTH);
                var models = popup.modelList();
                int last = models.getModel().getSize() - 1;

                models.clearSelection();
                pressFilterArrow(filter, KeyEvent.VK_DOWN);
                assertEquals(0, models.getSelectedIndex());
                pressFilterArrow(filter, KeyEvent.VK_UP);
                assertEquals(last, models.getSelectedIndex());
                pressFilterArrow(filter, KeyEvent.VK_DOWN);
                assertEquals(0, models.getSelectedIndex());

                models.clearSelection();
                pressFilterArrow(filter, KeyEvent.VK_UP);
                assertEquals(last, models.getSelectedIndex());
            } finally {
                popup.dispose();
                owner.dispose();
            }
        });
    }

    private static void pressFilterArrow(java.awt.Component filter, int key) {
        var event = new KeyEvent(filter, KeyEvent.KEY_PRESSED, 0, 0, key, KeyEvent.CHAR_UNDEFINED);
        for (var listener : filter.getKeyListeners()) {
            listener.keyPressed(event);
        }
        assertTrue(event.isConsumed());
    }

    @Test
    void emptyPickerDistinguishesNoModelsFromNoSearchMatches() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            JFrame owner = new JFrame();
            var empty = new ModelPickerPopup(owner, List.of(), null, prefs(), ModelCapabilityCatalog.getInstance());
            var populated = new ModelPickerPopup(owner, MODELS, null, prefs(), ModelCapabilityCatalog.getInstance());
            try {
                assertTrue(containsLabel(empty.getContentPane(), "No models available"));
                empty.setFilterTextForTest("unknown");
                assertTrue(containsLabel(empty.getContentPane(), "No models available"));
                populated.setFilterTextForTest("unknown");
                assertTrue(containsLabel(populated.getContentPane(), "No matching models"));
            } finally {
                empty.dispose();
                populated.dispose();
                owner.dispose();
            }
        });
    }

    @Test
    void showingPopupShrinksAndGrowsWithTheFilteredModelCount() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            JFrame owner = new JFrame();
            JButton anchor = new JButton("Models");
            owner.add(anchor, BorderLayout.SOUTH);
            owner.setSize(500, 400);
            owner.setLocation(50, 300);
            owner.setVisible(true);
            ModelPickerPopup popup = new ModelPickerPopup(owner,
                    List.of("claude-sonnet-4-6", "claude-opus-4-8", "openai:gpt-4o"),
                    null, prefs(), ModelCapabilityCatalog.getInstance());
            try {
                popup.showFor(anchor, ignored -> { });
                int fullHeight = popup.getHeight();
                popup.setFilterTextForTest("Claude Sonnet");
                int filteredHeight = popup.getHeight();
                assertTrue(filteredHeight < fullHeight);

                popup.setFilterTextForTest("");
                assertTrue(popup.getHeight() > filteredHeight);
            } finally {
                popup.dispose();
                owner.dispose();
            }
        });
    }

    @Test
    void cappedPopupHeightsShowWholeRows() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        List<String> models = new ArrayList<>();
        for (int i = 0; i < 300; i++) {
            models.add("openrouter:provider/model-" + i);
        }

        SwingUtilities.invokeAndWait(() -> {
            JFrame owner = new JFrame();
            owner.setSize(500, 400);
            owner.setVisible(true);
            ModelPickerPopup popup = new ModelPickerPopup(owner, models,
                    models.get(0), prefs(), ModelCapabilityCatalog.getInstance());
            try {
                for (int maxHeight : List.of(ModelPickerPopup.HEIGHT, 250)) {
                    int height = popup.preferredContentHeight(maxHeight);
                    int rowHeight = popup.modelListFixedCellHeight();
                    popup.setBounds(100, 100, 420, height);
                    popup.setVisible(true);
                    popup.validate();
                    popup.getContentPane().doLayout();

                    assertTrue(height <= maxHeight);
                    assertEquals(0, (height - popup.chromeHeight()) % rowHeight);
                    int viewportHeight = popup.modelViewportHeight();
                    if (viewportHeight > 0) {
                        assertEquals(0, viewportHeight % rowHeight);
                    }
                }
            } finally {
                popup.dispose();
                owner.dispose();
            }
        });
    }

    @Test
    void popupHeightDoesNotExceedSpaceWhenNoWholeRowFits() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        List<String> models = new ArrayList<>();
        for (int i = 0; i < 300; i++) {
            models.add("openrouter:provider/model-" + i);
        }

        SwingUtilities.invokeAndWait(() -> {
            JFrame owner = new JFrame();
            ModelPickerPopup popup = new ModelPickerPopup(owner, models,
                    models.get(0), prefs(), ModelCapabilityCatalog.getInstance());
            try {
                int chromeHeight = popup.chromeHeight();
                int rowHeight = popup.modelListFixedCellHeight();
                int oneRowHeight = chromeHeight + rowHeight;
                org.junit.jupiter.api.Assumptions.assumeTrue(oneRowHeight <= ModelPickerPopup.HEIGHT);

                int tooShort = oneRowHeight - 1;
                assertTrue(popup.preferredContentHeight(tooShort) <= tooShort);
                assertEquals(oneRowHeight, popup.preferredContentHeight(oneRowHeight));
            } finally {
                popup.dispose();
                owner.dispose();
            }
        });
    }

    @Test
    void menuShortcutPTogglesPinFromListAndFilterAndIgnoresNoSelection() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            JFrame owner = new JFrame();
            JButton anchor = new JButton("Models");
            owner.add(anchor, BorderLayout.SOUTH);
            owner.setSize(500, 400);
            owner.setLocation(50, 300);
            owner.setVisible(true);
            ModelSelectorPreferences preferences = prefs();
            ModelPickerPopup popup = new ModelPickerPopup(
                    owner, MODELS, null, preferences, ModelCapabilityCatalog.getInstance());
            try {
                popup.showFor(anchor, ignored -> { });
                String highlighted = popup.selectedVisibleModel();
                pressMenuShortcutP(popup, popup.modelList());
                assertTrue(preferences.isPinned(highlighted));
                assertEquals(highlighted, popup.selectedVisibleModel());
                preferences.togglePinned(highlighted);

                pressMenuShortcutP(popup, popup.filterField());
                assertTrue(preferences.isPinned(highlighted));
                assertEquals(highlighted, popup.selectedVisibleModel());
                preferences.togglePinned(highlighted);

                popup.modelList().clearSelection();
                assertDoesNotThrow(() -> pressMenuShortcutP(popup, popup.modelList()));
                assertFalse(preferences.isPinned(highlighted));
            } finally {
                popup.dispose();
                owner.dispose();
            }
        });
    }

    @Test
    void menuShortcutKeepsModelListFocusAfterPinning() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        AtomicReference<JFrame> ownerReference = new AtomicReference<>();
        AtomicReference<ModelPickerPopup> popupReference = new AtomicReference<>();
        AtomicReference<ModelSelectorPreferences> preferencesReference = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            JFrame owner = new JFrame();
            JButton anchor = new JButton("Models");
            owner.add(anchor, BorderLayout.SOUTH);
            owner.setSize(500, 400);
            owner.setLocation(50, 300);
            owner.setVisible(true);
            ModelSelectorPreferences preferences = prefs();
            ModelPickerPopup popup = new ModelPickerPopup(
                    owner, MODELS, null, preferences, ModelCapabilityCatalog.getInstance());
            popup.setConnectProviderAction(() -> { });
            popup.showFor(anchor, ignored -> { });
            ownerReference.set(owner);
            popupReference.set(popup);
            preferencesReference.set(preferences);
        });

        JFrame owner = ownerReference.get();
        ModelPickerPopup popup = popupReference.get();
        Robot robot = new Robot();
        try {
            robot.waitForIdle();
            SwingUtilities.invokeAndWait(() -> popup.modelList().requestFocusInWindow());
            robot.waitForIdle();
            AtomicReference<Boolean> listHasFocus = new AtomicReference<>(false);
            SwingUtilities.invokeAndWait(() -> {
                listHasFocus.set(popup.modelList().isFocusOwner());
                if (!listHasFocus.get()) {
                    return;
                }
                String highlighted = popup.selectedVisibleModel();
                pressMenuShortcutP(popup, popup.modelList());
                assertTrue(preferencesReference.get().isPinned(highlighted));
                assertEquals(highlighted, popup.selectedVisibleModel());
            });
            org.junit.jupiter.api.Assumptions.assumeTrue(listHasFocus.get(),
                    "The model list could not receive focus in this environment");
            robot.waitForIdle();
            SwingUtilities.invokeAndWait(() ->
                    assertTrue(popup.modelList().isFocusOwner(),
                            "Pinning should keep focus on the model list"));
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                popup.dispose();
                owner.dispose();
            });
        }
    }

    private static void pressMenuShortcutP(ModelPickerPopup popup, java.awt.Component source) {
        int modifiers = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        KeyStroke keyStroke = KeyStroke.getKeyStroke(KeyEvent.VK_P, modifiers);
        Object actionKey = popup.getRootPane()
                .getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(keyStroke);
        assertNotNull(actionKey);
        Action action = popup.getRootPane().getActionMap().get(actionKey);
        assertNotNull(action);
        KeyEvent event = new KeyEvent(source, KeyEvent.KEY_PRESSED, System.currentTimeMillis(),
                modifiers, KeyEvent.VK_P, 'p');
        assertTrue(SwingUtilities.notifyAction(action, keyStroke, event, source, modifiers));
    }

    private static boolean containsLabel(java.awt.Container root, String text) {
        for (var component : root.getComponents()) {
            if (component instanceof javax.swing.JLabel label && text.equals(label.getText())) {
                return true;
            }
            if (component instanceof java.awt.Container child && containsLabel(child, text)) {
                return true;
            }
        }
        return false;
    }

    @Test
    void pressingBlankSpaceDoesNotMoveTheSelectionToTheLastRow() throws Exception {
        withPickerList((models, row, blank) -> {
            models.setSelectedIndex(0);
            MouseEvent press = mouseEvent(models, MouseEvent.MOUSE_PRESSED, blank, MouseEvent.BUTTON1);
            models.dispatchEvent(press);

            assertTrue(press.isConsumed());
            assertEquals(0, models.getSelectedIndex());
        });
    }

    private void withPickerList(PickerListCheck check) throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            JFrame owner = new JFrame();
            ModelPickerPopup popup = new ModelPickerPopup(owner, MODELS,
                    "google:gemini-2.5-pro", prefs(), ModelCapabilityCatalog.getInstance());
            try {
                JList<String> models = popup.modelList();
                models.setSize(340, models.getPreferredSize().height + 50);
                Point row = new Point(50, models.getFixedCellHeight() / 2);
                Point blank = new Point(50, models.getPreferredSize().height + 10);
                check.verify(models, row, blank);
            } finally {
                popup.dispose();
                owner.dispose();
            }
        });
    }

    private interface PickerListCheck {
        void verify(JList<String> models, Point row, Point blank);
    }

    private static MouseEvent mouseEvent(JList<?> models, int id, Point point, int button) {
        return new MouseEvent(models, id, System.currentTimeMillis(), 0,
                point.x, point.y, button == MouseEvent.NOBUTTON ? 0 : 1, false, button);
    }

    @Test
    void mouseMovementNeverDismissesThePopup() {
        javax.swing.JPanel popupRoot = new javax.swing.JPanel();
        javax.swing.JButton outside = new javax.swing.JButton();
        java.awt.event.MouseEvent movement = new java.awt.event.MouseEvent(
                outside, java.awt.event.MouseEvent.MOUSE_MOVED,
                System.currentTimeMillis(), 0, 4, 4, 0, false);
        assertFalse(ModelPickerPopup.shouldDismissForMouseEvent(movement, popupRoot));
    }

    @Test
    void onlyMousePressOutsideThePopupDismissesIt() {
        javax.swing.JPanel popupRoot = new javax.swing.JPanel();
        javax.swing.JButton inside = new javax.swing.JButton();
        javax.swing.JButton outside = new javax.swing.JButton();
        popupRoot.add(inside);

        java.awt.event.MouseEvent insidePress = new java.awt.event.MouseEvent(
                inside, java.awt.event.MouseEvent.MOUSE_PRESSED,
                System.currentTimeMillis(), 0, 4, 4, 1, false);
        java.awt.event.MouseEvent outsidePress = new java.awt.event.MouseEvent(
                outside, java.awt.event.MouseEvent.MOUSE_PRESSED,
                System.currentTimeMillis(), 0, 4, 4, 1, false);
        assertFalse(ModelPickerPopup.shouldDismissForMouseEvent(insidePress, popupRoot));
        assertTrue(ModelPickerPopup.shouldDismissForMouseEvent(outsidePress, popupRoot));
    }

    @Test
    void popupWidthIsCompactAndCappedToTheScreen() {
        assertEquals(340, ModelPickerPopup.popupWidth(120, 1920));
        assertEquals(500, ModelPickerPopup.popupWidth(500, 1920));
        assertEquals(300, ModelPickerPopup.popupWidth(120, 300));
    }

    @Test
    void opensAboveWhenMoreRoomAbove() {
        // button at the bottom of a 1080p screen: 1040px above, 8px below
        ModelPickerPopup.Placement p = ModelPickerPopup.verticalPlacement(
                1040, 32, ModelPickerPopup.HEIGHT, 0, 1080);
        assertTrue(p.above());
        assertEquals(1040 - p.height(), p.y());
    }

    @Test
    void opensBelowWhenMoreRoomBelow() {
        // button near the top: 40px above, 1008px below
        ModelPickerPopup.Placement p = ModelPickerPopup.verticalPlacement(
                40, 32, ModelPickerPopup.HEIGHT, 0, 1080);
        assertFalse(p.above());
        assertEquals(72, p.y());
    }

    @Test
    void heightIsCappedToAvailableSpace() {
        // 200px above, 60px below -> opens above but only 200px tall
        ModelPickerPopup.Placement p = ModelPickerPopup.verticalPlacement(
                200, 32, ModelPickerPopup.HEIGHT, 0, 292);
        assertTrue(p.above());
        assertEquals(200, p.height());
        assertEquals(0, p.y());
    }

    @Test
    void tieBreaksUpward() {
        // exactly equal space on both sides -> prefer the chat side (above)
        ModelPickerPopup.Placement p = ModelPickerPopup.verticalPlacement(
                500, 32, ModelPickerPopup.HEIGHT, 0, 1032);
        assertTrue(p.above());
    }

    @Test
    @org.junit.jupiter.api.condition.DisabledIfSystemProperty(
            named = "java.awt.headless", matches = "true")
    void popupSelectsCurrentModelInitially() {
        javax.swing.JFrame owner = new javax.swing.JFrame();
        ModelPickerPopup popup = new ModelPickerPopup(owner, MODELS,
                "google:gemini-2.5-pro", prefs(), ModelCapabilityCatalog.getInstance());
        try {
            assertTrue(popup.modelList().getFixedCellWidth() > 0);
            assertEquals(4, popup.visibleModelCount());
            assertEquals("google:gemini-2.5-pro", popup.selectedVisibleModel());
            assertEquals("", popup.filterText());
            assertEquals(javax.swing.ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER,
                    popup.horizontalScrollBarPolicy());
            assertTrue(popup.modelListTracksViewportWidth());
            assertTrue(popup.modelListFixedCellHeight() > 0);
        } finally {
            popup.dispose();
            owner.dispose();
        }
    }

    @Test
    @org.junit.jupiter.api.condition.DisabledIfSystemProperty(
            named = "java.awt.headless", matches = "true")
    void filteringLargeModelListRendersOnlyVisibleRows() throws Exception {
        List<String> models = new ArrayList<>();
        for (int i = 1; i <= 400; i++) {
            String suffix = String.format("%04d", i);
            models.add("opencode:prov/model-" + suffix);
            models.add("openrouter:prov/router-" + suffix);
        }

        AtomicReference<JFrame> ownerReference = new AtomicReference<>();
        AtomicReference<ModelPickerPopup> popupReference = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            JFrame owner = new JFrame();
            owner.setSize(420, 360);
            owner.setVisible(true);
            ModelPickerPopup popup = new ModelPickerPopup(owner, models, models.get(0),
                    prefs(), ModelCapabilityCatalog.getInstance());
            popup.setBounds(100, 100, 420, 360);
            popup.setVisible(true);
            ownerReference.set(owner);
            popupReference.set(popup);
        });

        JFrame owner = ownerReference.get();
        ModelPickerPopup popup = popupReference.get();
        AtomicInteger rendererCalls = new AtomicInteger();
        try {
            SwingUtilities.invokeAndWait(() -> {
                ListCellRenderer<? super String> delegate = popup.modelList().getCellRenderer();
                popup.modelList().setCellRenderer((list, value, index, selected, cellHasFocus) -> {
                    rendererCalls.incrementAndGet();
                    return delegate.getListCellRendererComponent(
                            list, value, index, selected, cellHasFocus);
                });
                popup.validate();
                paintPopup(popup);
                rendererCalls.set(0);
            });

            String[] filters = { "m", "mo", "mod", "" };
            int[] expectedCounts = { 400, 400, 400, 800 };
            for (int i = 0; i < filters.length; i++) {
                String filter = filters[i];
                int expectedCount = expectedCounts[i];
                SwingUtilities.invokeAndWait(() -> {
                    popup.setFilterTextForTest(filter);
                    popup.validate();
                    paintPopup(popup);
                    assertEquals(expectedCount, popup.visibleModelCount());
                    assertNotNull(popup.selectedVisibleModel());
                });
            }

            assertTrue(rendererCalls.get() > 0);
            assertTrue(rendererCalls.get() < 200,
                    "expected only visible rows to be rendered, got " + rendererCalls.get());
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                popup.dispose();
                owner.dispose();
            });
        }
    }

    private static void paintPopup(ModelPickerPopup popup) {
        BufferedImage image = new BufferedImage(
                popup.getWidth(), popup.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = image.createGraphics();
        try {
            popup.getRootPane().printAll(graphics);
        } finally {
            graphics.dispose();
        }
    }

    @Test
    @org.junit.jupiter.api.condition.DisabledIfSystemProperty(
            named = "java.awt.headless", matches = "true")
    void popupFallsBackToFirstRowWhenCurrentModelUnknown() {
        javax.swing.JFrame owner = new javax.swing.JFrame();
        ModelPickerPopup popup = new ModelPickerPopup(owner, MODELS,
                "openai:gpt-9-turbo", prefs(), ModelCapabilityCatalog.getInstance());
        try {
            assertEquals("claude-opus-4-8", popup.selectedVisibleModel());
        } finally {
            popup.dispose();
            owner.dispose();
        }
    }

    @Test
    @org.junit.jupiter.api.condition.DisabledIfSystemProperty(
            named = "java.awt.headless", matches = "true")
    void customModelIsRememberedAndSelectedImmediately() {
        // the CLI providers publish no model list, so a typed id has to work
        // without a properties edit and a JMeter restart
        ModelSelectorPreferences prefs = prefs();
        javax.swing.JFrame owner = new javax.swing.JFrame();
        owner.setSize(200, 40);
        owner.setVisible(true);
        ModelPickerPopup popup = new ModelPickerPopup(owner, MODELS,
                "claude-opus-4-8", prefs, ModelCapabilityCatalog.getInstance());
        java.util.List<String> selected = new java.util.ArrayList<>();
        try {
            popup.showFor(owner, selected::add);
            popup.useCustomModel("codex:gpt-5.6-sol");

            assertEquals(java.util.List.of("codex:gpt-5.6-sol"), selected);
            assertEquals("codex:gpt-5.6-sol", popup.lastCustomModel());
            assertEquals(java.util.List.of("codex:gpt-5.6-sol"), prefs.customModels());
        } finally {
            popup.dispose();
            owner.dispose();
        }
    }

    @Test
    @org.junit.jupiter.api.condition.DisabledIfSystemProperty(
            named = "java.awt.headless", matches = "true")
    void popupWindowIsOwnedAndFocusable() {
        // regression: an ownerless JWindow cannot take keyboard focus on
        // Windows, leaving the search field untypable. The JDK only considers
        // a non-Frame/Dialog window focusable while its owner is showing -
        // in production that is JMeter's main frame.
        javax.swing.JFrame owner = new javax.swing.JFrame();
        owner.setVisible(true);
        ModelPickerPopup popup = new ModelPickerPopup(owner, MODELS,
                null, prefs(), ModelCapabilityCatalog.getInstance());
        try {
            assertSame(owner, popup.getOwner());
            assertTrue(popup.isFocusableWindow(),
                    "search field needs a focusable window to receive typing");
        } finally {
            popup.dispose();
            owner.dispose();
        }
    }
}
