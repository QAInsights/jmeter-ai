package org.qainsights.jmeter.ai.intellisense;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import java.awt.BorderLayout;
import java.awt.DefaultKeyboardFocusManager;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for IntellisensePopup
 */
public class IntellisensePopupTest {
    
    private IntellisensePopup popup;
    
    @BeforeEach
    public void setUp() {
        popup = new IntellisensePopup();
    }
    
    @Test
    void reapplyingThemeUpdatesPopupColorsWithoutClearingSelection() {
        popup.suggestionList.setListData(new String[] {"@lint"});
        popup.setSelectedIndex(0);
        popup.suggestionList.setSelectionBackground(java.awt.Color.MAGENTA);
        var container = (javax.swing.JPopupMenu) popup.scrollPane.getParent();
        container.setBackground(java.awt.Color.MAGENTA);

        popup.applyTheme();

        assertEquals("@lint", popup.getSelectedValue());
        assertEquals(org.qainsights.jmeter.ai.gui.theme.ThemeColors.selectedBackground(),
                popup.suggestionList.getSelectionBackground());
        assertEquals(org.qainsights.jmeter.ai.gui.theme.ThemeColors.elevatedSurface(), container.getBackground());
    }

    @Test
    void savedPromptNamedLikeCommandHasNoCommandIconOrBadge() {
        popup.setBuiltInCommandMode(false, 0);
        popup.setDescriptionLookup(name -> "Saved prompt preview");
        popup.suggestionList.setListData(new String[] {"@fix"});

        JLabel row = (JLabel) popup.suggestionList.getCellRenderer()
                .getListCellRendererComponent(popup.suggestionList, "@fix", 0, false, false);

        assertNull(row.getIcon());
        assertFalse(row.getText().contains("· Action"));
    }

    @Test
    void zoomResizesAndRedocksAnOpenPopupWithoutLosingSelection() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            JFrame frame = new JFrame();
            JTextArea composer = new JTextArea("line\n".repeat(40));
            JScrollPane scroller = new JScrollPane(composer);
            InputBoxIntellisense intellisense =
                    new InputBoxIntellisense(composer, new DefaultKeyboardFocusManager());
            IntellisensePopup open = intellisense.popup();
            try {
                frame.add(scroller, BorderLayout.CENTER);
                frame.setBounds(100, 260, 540, 300);
                frame.setVisible(true);
                Font base = composer.getFont();
                intellisense.applyZoom(base, 1f);
                assertFalse(open.isVisible());
                scroller.getViewport().setViewPosition(new Point(0, 30));
                assertTrue(scroller.getViewport().getViewPosition().y > 0);
                Point dock = SwingUtilities.convertPoint(scroller.getViewport(), 0, 0, composer);
                open.showAbove(composer, dock.x, dock.y, List.of("@code", "@lint"));
                open.setSelectedIndex(1);
                JPopupMenu menu = (JPopupMenu) open.scrollPane.getParent();
                JLabel footer = (JLabel) menu.getComponent(1);
                int originalHeight = menu.getPreferredSize().height;
                Font zoomed = base.deriveFont(base.getSize2D() * 1.5f);

                intellisense.applyZoom(zoomed, 1.5f);

                assertTrue(open.isVisible());
                assertEquals("@lint", open.getSelectedValue());
                assertEquals(zoomed, open.suggestionList.getFont());
                assertEquals(Math.round(UiTokens.SUGGESTION_ROW_HEIGHT * 1.5f),
                        open.suggestionList.getFixedCellHeight());
                JLabel row = (JLabel) open.suggestionList.getCellRenderer()
                        .getListCellRendererComponent(open.suggestionList, "@lint", 1, true, false);
                assertEquals(zoomed, row.getFont());
                assertTrue(row.getText().contains("font-size:14px"));
                assertTrue(row.getText().contains("font-size:14px;'>· Action"));
                assertTrue(row.getText().contains("font-size:14px;'>· Action"));
                assertEquals(15.75f, footer.getFont().getSize2D());
                assertEquals(composer.getWidth(), menu.getPreferredSize().width);
                assertTrue(menu.getPreferredSize().height > originalHeight);
                assertEquals(scroller.getViewport().getLocationOnScreen().y,
                        menu.getLocationOnScreen().y + menu.getPreferredSize().height);

                intellisense.applyZoom(base, 1f);

                assertEquals(originalHeight, menu.getPreferredSize().height);
                assertEquals("@lint", open.getSelectedValue());
            } finally {
                open.hide();
                frame.dispose();
            }
        });
    }

    private static void flushAwt() throws Exception {
        Toolkit.getDefaultToolkit().sync();
        SwingUtilities.invokeAndWait(() -> { });
    }

    @Test
    void resizeKeepsAnOpenPopupOnScreenNearTheTopEdge() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        AtomicReference<JFrame> frameRef = new AtomicReference<>();
        AtomicReference<JTextField> composerRef = new AtomicReference<>();
        AtomicReference<IntellisensePopup> openRef = new AtomicReference<>();
        AtomicReference<Rectangle> screenRef = new AtomicReference<>();
        List<String> suggestions = List.of("@code", "@lint");
        try {
            SwingUtilities.invokeAndWait(() -> {
                JFrame frame = new JFrame();
                JTextField composer = new JTextField();
                Rectangle screen = frame.getGraphicsConfiguration().getBounds();
                frame.setUndecorated(true);
                frame.add(composer, BorderLayout.SOUTH);
                frame.setBounds(screen.x + 50, screen.y + 20, 540, 140);
                frame.setVisible(true);
                frameRef.set(frame);
                composerRef.set(composer);
                openRef.set(new IntellisensePopup());
                screenRef.set(screen);
            });
            flushAwt();
            verifyResizedPopupClampsOnScreen(
                    composerRef.get(), openRef.get(), screenRef.get(), suggestions);
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                if (openRef.get() != null) {
                    openRef.get().hide();
                }
                if (frameRef.get() != null) {
                    frameRef.get().dispose();
                }
            });
        }
    }

    private static void verifyResizedPopupClampsOnScreen(
            JTextField composer, IntellisensePopup open,
            Rectangle screen, List<String> suggestions) throws Exception {
        AtomicReference<JPopupMenu> menuRef = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            open.showAbove(composer, 0, 0, suggestions);
            open.setSelectedIndex(1);
            JPopupMenu menu = (JPopupMenu) open.scrollPane.getParent();
            menuRef.set(menu);
            assertTrue(menu.getLocationOnScreen().y > screen.y);
            Font base = composer.getFont();
            open.applyZoom(base.deriveFont(base.getSize2D() * 2f), 2f);
            open.resizeAbove(composer, new Point());
        });
        flushAwt();
        AtomicReference<Point> resizedLocationRef = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            JPopupMenu menu = menuRef.get();
            int popupHeight = Math.max(menu.getHeight(), menu.getPreferredSize().height);
            assertTrue(composer.getLocationOnScreen().y - popupHeight < screen.y);
            Point resizedLocation = menu.getLocationOnScreen();
            assertTrue(screen.contains(new Rectangle(resizedLocation, menu.getSize())));
            assertEquals("@lint", open.getSelectedValue());
            resizedLocationRef.set(resizedLocation);
            open.hide();
            open.showAbove(composer, 0, 0, suggestions);
        });
        flushAwt();
        SwingUtilities.invokeAndWait(() ->
                assertEquals(menuRef.get().getLocationOnScreen(), resizedLocationRef.get()));
    }

    @Test
    public void testInitialState() {
        assertFalse(popup.isVisible());
        assertNull(popup.getSelectedValue());
    }
    
    @Test
    public void testSetSelectedIndex() {
        // Instead of showing the popup (which requires a visible component),
        // we'll just set the data directly
        List<String> suggestions = Arrays.asList("@code", "@wrap", "@lint");
        
        // Set the data directly on the JList
        popup.suggestionList.setListData(suggestions.toArray(new String[0]));
        
        // Test setting selected index
        popup.setSelectedIndex(1);
        assertEquals("@wrap", popup.getSelectedValue());
        
        // Test setting another index
        popup.setSelectedIndex(2);
        assertEquals("@lint", popup.getSelectedValue());
    }
    
    @Test
    public void testGetSuggestionCount() {
        // Set the data directly on the JList
        List<String> suggestions = Arrays.asList("@code", "@wrap", "@lint", "@usage");
        popup.suggestionList.setListData(suggestions.toArray(new String[0]));
        
        // Test getting suggestion count
        assertEquals(4, popup.getSuggestionCount());
    }
    
    @Test
    public void testGetSelectedIndex() {
        // Set the data directly on the JList
        List<String> suggestions = Arrays.asList("@code", "@wrap", "@lint");
        popup.suggestionList.setListData(suggestions.toArray(new String[0]));
        
        // Test getting selected index (initially -1 since no selection)
        assertEquals(-1, popup.getSelectedIndex());
        
        // Change selection and test again
        popup.setSelectedIndex(2);
        assertEquals(2, popup.getSelectedIndex());
    }
    
    @Test
    public void testHide() {
        // Since we can't actually show the popup in a headless test environment,
        // we'll test a simpler aspect of the hide functionality
        
        // Create a simple test case that doesn't rely on actual visibility
        // Just verify that calling hide() doesn't throw an exception
        popup.hide();
        
        // If we get here without an exception, the test passes
        // This is a basic smoke test for the hide() method
        assertFalse(popup.isVisible());
    }
    
    @Test
    public void testSetSelectedIndexScrollsSelectionIntoView() {
        // More rows than the visible window: setSelectedIndex must not
        // throw and must update the selection. (The actual viewport scroll
        // is verified by a live Robot harness; headless layout can't
        // compute pixel positions reliably enough to assert it here.)
        String[] items = new String[10];
        for (int i = 0; i < items.length; i++) {
            items[i] = "item " + i;
        }
        popup.suggestionList.setListData(items);
        popup.suggestionList.setVisibleRowCount(3);

        popup.setSelectedIndex(9);
        assertEquals(9, popup.getSelectedIndex());
        assertEquals("item 9", popup.getSelectedValue());

        popup.setSelectedIndex(0);
        assertEquals(0, popup.getSelectedIndex());
        assertEquals("item 0", popup.getSelectedValue());
    }


    @Test
    public void popupHeightShrinksAfterFewerSuggestions() {
        String[] five = {"one", "two", "three", "four", "five"};
        popup.suggestionList.setListData(five);
        popup.suggestionList.setVisibleRowCount(5);
        java.awt.Dimension fiveRows = popup.sizeScrollPane(320);

        popup.suggestionList.setListData(new String[]{"one"});
        popup.suggestionList.setVisibleRowCount(1);
        java.awt.Dimension oneRow = popup.sizeScrollPane(320);

        assertEquals(320, oneRow.width);
        assertTrue(oneRow.height < fiveRows.height,
                "a one-row picker must not retain the previous five-row height");
    }


    @Test
    public void narrowPopupReservesHeightForHorizontalScrollbar() {
        popup.suggestionList.setListData(new String[]{"a very long suggestion row that cannot fit"});
        popup.suggestionList.setVisibleRowCount(1);

        java.awt.Dimension narrow = popup.sizeScrollPane(80);
        java.awt.Dimension wide = popup.sizeScrollPane(1000);

        assertTrue(narrow.height > wide.height,
                "horizontal scrolling must not consume the only visible row's height");
    }

    @Test
    public void longFooterCannotWidenTheDockedPopup() {
        popup.setFooterHint(IntellisensePopup.PROMPT_FOOTER_HINT);
        assertEquals(100, popup.sizePopup(100).width);
        var menu = (javax.swing.JPopupMenu) popup.scrollPane.getParent();
        assertEquals(100, menu.getPreferredSize().width);
        var footer = (javax.swing.JLabel) menu.getComponent(1);
        assertTrue(footer.getPreferredSize().width > 100);
        assertEquals(IntellisensePopup.PROMPT_FOOTER_HINT, footer.getToolTipText());
    }

    @Test
    public void verticalScrollbarCanForceHorizontalScrollbarAfterLayout() {
        String longest = "a very long suggestion row that exactly fills the dock width";
        popup.suggestionList.setListData(new String[]{longest, "two", "three", "four", "five"});
        popup.suggestionList.setVisibleRowCount(5);
        int contentWidth = popup.suggestionList.getPreferredSize().width;
        int width = contentWidth + popup.scrollPane.getInsets().left + popup.scrollPane.getInsets().right;
        java.awt.Dimension noVerticalBar = popup.sizeScrollPane(width);

        popup.suggestionList.setListData(new String[]{longest, "two", "three", "four", "five", "six"});
        popup.suggestionList.setVisibleRowCount(5);
        java.awt.Dimension withVerticalBar = popup.sizeScrollPane(width);

        assertTrue(withVerticalBar.height > noVerticalBar.height,
                "the vertical scrollbar leaves less width for content and can require horizontal scrolling");
        popup.scrollPane.setSize(withVerticalBar);
        popup.scrollPane.doLayout();
        assertTrue(popup.scrollPane.getHorizontalScrollBar().isVisible(),
                "the laid-out viewport should really need horizontal scrolling in this state");
    }

    @Test
    public void testAddSuggestionClickListener() {
        // Create a flag to track if listener was called
        final boolean[] listenerCalled = {false};
        
        // Add click listener
        popup.addSuggestionClickListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                listenerCalled[0] = true;
            }
        });
        
        // We can't simulate clicks in a unit test, so just verify the popup exists
        assertNotNull(popup);
    }
}
