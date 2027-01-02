package org.qainsights.jmeter.ai.gui;

import java.awt.Component;
import java.awt.Container;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.gui.ds.DsHoverCard;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.service.session.SessionSummary;

import static org.junit.jupiter.api.Assertions.*;

class SessionSidebarPanelTest {

    private static SessionSummary summary(String id, String title, boolean pinned,
            long updatedAt, String planKey, String planName) {
        return new SessionSummary(id, title, false, pinned, updatedAt, updatedAt,
                "openai:gpt-5.1", 4, planKey, planName,
                (title + " " + planName).toLowerCase(java.util.Locale.ROOT));
    }

    @Test
    void rendersGroupedSessionsAndFiltersBySearchAndScope() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            SessionSidebarPanel sidebar = new SessionSidebarPanel(null);
            long now = System.currentTimeMillis();
            sidebar.setSessions(List.of(
                    summary("s1", "Pinned checkout", true, now - 1000, "/p/checkout.jmx", "checkout.jmx"),
                    summary("s2", "Fix 500 error", false, now - 2000, "/p/checkout.jmx", "checkout.jmx"),
                    summary("s3", "General question", false, now - 3000, "", "")),
                    "s2", "/p/checkout.jmx");

            assertEquals(3, sidebar.visibleSessionCount());
            assertEquals(List.of("Pinned", "checkout.jmx", "General"), sidebar.visibleGroupLabels());

            sidebar.setSearchText("500");
            assertEquals(1, sidebar.visibleSessionCount());
            assertEquals(List.of("checkout.jmx"), sidebar.visibleGroupLabels());

            sidebar.setSearchText("");
            sidebar.setCurrentPlanOnly(true);
            assertEquals(2, sidebar.visibleSessionCount());
            assertEquals(List.of("Pinned", "checkout.jmx"), sidebar.visibleGroupLabels());

            sidebar.applyTheme();
            sidebar.applyZoom(1.25f);
            assertEquals(2, sidebar.visibleSessionCount());
        });
    }

    @Test
    void switchesBetweenActiveDoneAndTrashViews() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            SessionSidebarPanel sidebar = new SessionSidebarPanel(null);
            long now = System.currentTimeMillis();
            SessionSummary active = new SessionSummary("a1", "Active fix", false, false, false,
                    now, now, 0L, "openai:gpt-5.1", 2, "", "", List.of("Fix"), "active fix");
            SessionSummary done = new SessionSummary("d1", "Completed load", false, false, true,
                    now, now, 0L, "openai:gpt-5.1", 4, "", "", List.of("Load"), "completed load");
            SessionSummary trashed = new SessionSummary("t1", "Deleted chat", false, false, false,
                    now, now, now, "openai:gpt-5.1", 1, "", "", List.of(), "deleted chat");

            sidebar.setSessions(List.of(active, done), List.of(trashed), "a1", "");
            assertEquals(SessionSidebarPanel.ViewMode.ACTIVE, sidebar.viewMode());
            assertEquals(List.of("Active fix"), sidebar.visibleSessionTitles());

            sidebar.setViewMode(SessionSidebarPanel.ViewMode.DONE);
            assertEquals(List.of("Completed load"), sidebar.visibleSessionTitles());

            sidebar.setViewMode(SessionSidebarPanel.ViewMode.TRASH);
            assertEquals(List.of("Deleted chat"), sidebar.visibleSessionTitles());
        });
    }

    @Test
    void clampsAndAppliesPreferredWidth() throws Exception {
        assertEquals(SessionSidebarPanel.MIN_WIDTH, SessionSidebarPanel.clampWidth(40));
        assertEquals(SessionSidebarPanel.MAX_WIDTH, SessionSidebarPanel.clampWidth(1000));
        assertEquals(260, SessionSidebarPanel.clampWidth(260));

        SwingUtilities.invokeAndWait(() -> {
            SessionSidebarPanel sidebar = new SessionSidebarPanel(null);
            AtomicReference<Integer> width = new AtomicReference<>();
            AtomicReference<Boolean> finished = new AtomicReference<>();
            sidebar.setResizeListener((newWidth, done) -> {
                width.set(newWidth);
                finished.set(done);
            });

            sidebar.setPreferredWidth(260);
            assertEquals(260, sidebar.getPreferredSize().width);
            assertEquals(260, width.get().intValue());
            assertFalse(finished.get());

            sidebar.setPreferredWidth(1000);
            assertEquals(SessionSidebarPanel.MAX_WIDTH, sidebar.getPreferredSize().width);
            assertEquals(SessionSidebarPanel.MAX_WIDTH, width.get().intValue());
        });
    }

    @Test
    void resizeHandleSupportsKeyboardAndAccessibleAdjustment() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            SessionSidebarPanel sidebar = new SessionSidebarPanel(null);
            javax.swing.JComponent handle = findResizeHandle(sidebar);
            assertNotNull(handle);
            assertTrue(handle.isFocusable());
            int original = sidebar.getPreferredSize().width;

            invokeResizeAction(handle, java.awt.event.KeyEvent.VK_RIGHT);
            assertEquals(original + SessionSidebarPanel.KEYBOARD_RESIZE_STEP,
                    sidebar.getPreferredSize().width);

            invokeResizeAction(handle, java.awt.event.KeyEvent.VK_LEFT);
            assertEquals(original, sidebar.getPreferredSize().width);

            javax.accessibility.AccessibleValue value = handle.getAccessibleContext().getAccessibleValue();
            assertNotNull(value);
            assertEquals(SessionSidebarPanel.PREFERRED_WIDTH, value.getCurrentAccessibleValue().intValue());
            assertEquals(SessionSidebarPanel.MIN_WIDTH, value.getMinimumAccessibleValue().intValue());
            assertEquals(SessionSidebarPanel.MAX_WIDTH, value.getMaximumAccessibleValue().intValue());

            AtomicReference<Boolean> finished = new AtomicReference<>();
            sidebar.setResizeListener((width, done) -> finished.set(done));
            value.setCurrentAccessibleValue(300);

            assertEquals(300, sidebar.getPreferredSize().width);
            assertEquals(Boolean.TRUE, finished.get());
        });
    }

    private static javax.swing.JComponent findResizeHandle(SessionSidebarPanel sidebar) {
        for (Component component : sidebar.getComponents()) {
            if (component instanceof javax.swing.JComponent candidate
                    && "Resize Chats sidebar".equals(
                            candidate.getAccessibleContext().getAccessibleName())) {
                return candidate;
            }
        }
        return null;
    }

    private static void invokeResizeAction(javax.swing.JComponent handle, int keyCode) {
        javax.swing.KeyStroke key = javax.swing.KeyStroke.getKeyStroke(keyCode, 0);
        Object actionKey = handle.getInputMap().get(key);
        assertNotNull(actionKey);
        javax.swing.Action action = handle.getActionMap().get(actionKey);
        assertNotNull(action);
        action.actionPerformed(new java.awt.event.ActionEvent(
                handle, java.awt.event.ActionEvent.ACTION_PERFORMED, "test"));
    }

    @Test
    void formatsRelativeTimestamps() {
        long now = 1_700_000_000_000L;
        assertEquals("Just now", SessionSidebarPanel.formatRelativeTime(now - 10_000L, now));
        assertEquals("5m ago", SessionSidebarPanel.formatRelativeTime(now - TimeUnit.MINUTES.toMillis(5), now));
        assertEquals("3h ago", SessionSidebarPanel.formatRelativeTime(now - TimeUnit.HOURS.toMillis(3), now));
        assertEquals("Yesterday", SessionSidebarPanel.formatRelativeTime(now - TimeUnit.HOURS.toMillis(30), now));
        assertEquals("4d ago", SessionSidebarPanel.formatRelativeTime(now - TimeUnit.DAYS.toMillis(4), now));
        assertEquals("", SessionSidebarPanel.formatRelativeTime(0L, now));
    }

    @Test
    void chatsHeaderHasOnlyTheNewChatAction() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            SessionSidebarPanel sidebar = new SessionSidebarPanel(null);
            QuietButton newChat = findButtonWithTooltip(sidebar, "New chat");
            assertNotNull(newChat);
            assertNotNull(newChat.getIcon());
            assertEquals(1, newChat.getParent().getComponentCount());
            assertNull(findButtonWithTooltip(sidebar, "Hide sessions sidebar"));
        });
    }

    @Test
    void inlineRenameInvokesCallback() throws Exception {
        AtomicReference<String> renamedId = new AtomicReference<>();
        AtomicReference<String> renamedTitle = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            SessionSidebarPanel sidebar = new SessionSidebarPanel(new SessionSidebarPanel.Callbacks() {
                @Override public void onSelectSession(String sessionId) {}
                @Override public void onNewChat() {}
                @Override public void onTogglePin(String sessionId, boolean pinned) {}
                @Override public void onRenameSession(String sessionId, String newTitle) {
                    renamedId.set(sessionId);
                    renamedTitle.set(newTitle);
                }
                @Override public void onDeleteSession(String sessionId) {}
            });
            sidebar.setSessions(List.of(
                    summary("s1", "Old title", false, System.currentTimeMillis(), "", "")),
                    "s1", "");
            sidebar.beginInlineRename("s1");
            javax.swing.JTextField field = findTextFieldWithText(sidebar, "Old title");
            assertNotNull(field);
            field.setText("Updated title");
            field.postActionEvent();
        });
        assertEquals("s1", renamedId.get());
        assertEquals("Updated title", renamedTitle.get());
    }

    @Test
    void rendersRunningAndNeedsInputStatusPills() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            SessionSidebarPanel sidebar = new SessionSidebarPanel(null);
            long now = System.currentTimeMillis();
            sidebar.setSessions(List.of(
                    summary("s1", "Session A", false, now - 2000, "", ""),
                    summary("s2", "Session B", false, now - 1000, "", "")),
                    "s1", "");

            assertEquals("", sidebar.runningSessionId());
            assertNull(findPillWithText(sidebar, "Running"));

            sidebar.setRunningSession("s2", false);
            assertEquals("s2", sidebar.runningSessionId());
            assertNotNull(findPillWithText(sidebar, "Running"));
            assertNull(findPillWithText(sidebar, "Needs input"));

            sidebar.setRunningSession("s2", true);
            assertNull(findPillWithText(sidebar, "Running"));
            assertNotNull(findPillWithText(sidebar, "Needs input"));

            sidebar.setRunningSession("", false);
            assertEquals("", sidebar.runningSessionId());
            assertNull(findPillWithText(sidebar, "Running"));
            assertNull(findPillWithText(sidebar, "Needs input"));
        });
    }

    private static SessionSummary tagged(String id, String title, long updatedAt, int turns,
            boolean pinned, boolean archived, long deletedAt, List<String> tags) {
        return new SessionSummary(id, title, false, pinned, archived, updatedAt, updatedAt, deletedAt,
                "openai:gpt-5.1", turns, "/p/checkout.jmx", "checkout.jmx", tags,
                title + " checkout.jmx " + String.join(" ", tags));
    }

    @Test
    void everyChatTakesOneLineWhateverItHolds() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            SessionSidebarPanel sidebar = new SessionSidebarPanel(null);
            long now = System.currentTimeMillis();
            String longTitle = "Analyze latency for Sampler \"POST /v1/checkout\" across every thread group";
            sidebar.setSessions(List.of(
                    tagged("s1", "Short", now - 1000, 3, false, false, 0L, List.of()),
                    tagged("s2", longTitle, now - 2000, 3, false, false, 0L, List.of("Correlate", "SLA", "JTL")),
                    tagged("s3", "Running", now - 3000, 3, false, false, 0L, List.of("Fix")),
                    tagged("s4", "Finished", now - 4000, 3, false, true, 0L, List.of("Load"))),
                    List.of(tagged("t1", longTitle, now, 3, false, false, now, List.of("Fix"))),
                    "s1", "");
            sidebar.setRunningSession("s3", true);

            List<javax.swing.JComponent> rows = rows(sidebar);
            assertEquals(3, rows.size());
            assertNotNull(findPillWithText(sidebar, "Needs input"));
            for (String tag : List.of("Correlate", "SLA", "JTL", "Fix")) {
                assertNull(findPillWithText(sidebar, tag), tag);
            }
            sidebar.setViewMode(SessionSidebarPanel.ViewMode.DONE);
            rows.addAll(rows(sidebar));
            sidebar.setViewMode(SessionSidebarPanel.ViewMode.TRASH);
            rows.addAll(rows(sidebar));
            assertEquals(5, rows.size());
            for (javax.swing.JComponent row : rows) {
                assertEquals(rows.get(0).getPreferredSize().height, row.getPreferredSize().height);
                assertTrue(row.getPreferredSize().height
                        < 2 * row.getFontMetrics(row.getFont()).getHeight() + 2 * UiTokens.SPACE_2);
                assertNull(row.getToolTipText());
            }

            sidebar.setViewMode(SessionSidebarPanel.ViewMode.ACTIVE);
            sidebar.beginInlineRename("s2");
            assertEquals(rows.get(0).getPreferredSize().height, rows(sidebar).get(1).getPreferredSize().height);
        });
    }

    @Test
    void screenReadersGetTheDetailsThatTheRowLeavesOut() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            SessionSidebarPanel sidebar = new SessionSidebarPanel(null);
            long now = System.currentTimeMillis();
            long twoHours = TimeUnit.HOURS.toMillis(2);
            sidebar.setSessions(
                    List.of(tagged("s1", "Fix 500s", now - twoHours, 3, false, false, 0L, List.of("Fix", "JTL"))),
                    List.of(tagged("t1", "Old", now, 1, false, false, now - twoHours, List.of())), "", "");

            var row = rows(sidebar).get(0).getAccessibleContext();
            assertEquals("Fix 500s", row.getAccessibleName());
            assertEquals("2h ago, 3 msgs, Fix, JTL, checkout.jmx", row.getAccessibleDescription());

            sidebar.setViewMode(SessionSidebarPanel.ViewMode.TRASH);
            assertEquals("Deleted 2h ago, 1 msg, checkout.jmx",
                    rows(sidebar).get(0).getAccessibleContext().getAccessibleDescription());
        });
    }

    @Test
    void searchingForATagShowsItOnTheRowsItFound() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            SessionSidebarPanel sidebar = new SessionSidebarPanel(null);
            long now = System.currentTimeMillis();
            sidebar.setSessions(List.of(
                    tagged("s1", "Token handling", now, 3, false, false, 0L, List.of("Fix", "Correlate")),
                    tagged("s2", "Plain question", now, 3, false, false, 0L, List.of())), "", "");
            assertNull(findPillWithText(sidebar, "Correlate"));

            sidebar.setSearchText("corr");
            assertEquals(List.of("Token handling"), sidebar.visibleSessionTitles());
            assertNotNull(findPillWithText(sidebar, "Correlate"));
            assertNull(findPillWithText(sidebar, "Fix"));

            sidebar.setSearchText("token");
            assertEquals(List.of("Token handling"), sidebar.visibleSessionTitles());
            assertNull(findPillWithText(sidebar, "Correlate"), "the title already shows the match");
        });
    }

    @Test
    void hoveringARowOpensTheCardAndAClickClosesItAndOpensTheChat() throws Exception {
        AtomicReference<String> selected = new AtomicReference<>();
        inWindow(selected::set, List.of(
                tagged("s1", "Pinned fix", System.currentTimeMillis(), 3, true, false, 0L, List.of("Fix"))), frame -> {
            SwingUtilities.invokeAndWait(() -> {
                mouse(rows(frame.getContentPane()).get(0), java.awt.event.MouseEvent.MOUSE_ENTERED);
                assertNull(card(frame), "opens after a pause");
            });
            waitUntil(() -> card(frame) != null);
            SwingUtilities.invokeAndWait(() -> {
                card(frame).dismiss(); // as a short scroll does
                mouse(rows(frame.getContentPane()).get(0), java.awt.event.MouseEvent.MOUSE_MOVED);
            });
            waitUntil(() -> card(frame) != null);
            SwingUtilities.invokeAndWait(() -> {
                DsHoverCard card = card(frame);
                assertEquals("Pinned fix", find(card, javax.swing.JTextArea.class).getText());
                assertNotNull(findPillWithText(card, "Fix"));
                assertTrue(says(card, "Just now \u00B7 3 msgs"));
                assertTrue(says(card, "checkout.jmx"), "the Pinned group does not name the plan");

                javax.swing.JComponent row = rows(frame.getContentPane()).get(0);
                mouse(row, java.awt.event.MouseEvent.MOUSE_PRESSED);
                assertNull(card(frame));
                mouse(row, java.awt.event.MouseEvent.MOUSE_MOVED);
                assertFalse(card.isOfferedFor(row), "a click keeps it closed");
                mouse(row, java.awt.event.MouseEvent.MOUSE_CLICKED);
                assertEquals("s1", selected.get());
            });
        });
    }

    @Test
    void tabReachesEveryChatAndItsActionsAndOpensTheCard() throws Exception {
        long now = System.currentTimeMillis();
        inWindow(id -> { }, List.of(
                tagged("s1", "First", now, 3, false, false, 0L, List.of("Fix")),
                tagged("s2", "Second", now - 1000, 3, false, false, 0L, List.of())), frame -> {
            java.util.function.Supplier<Component> focused =
                    () -> java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
            List<javax.swing.JComponent> rows = rows(frame.getContentPane());
            SwingUtilities.invokeAndWait(() -> rows.get(0).requestFocusInWindow());
            waitUntil(() -> focused.get() == rows.get(0));

            SwingUtilities.invokeAndWait(() -> rows.get(0).transferFocus());
            waitUntil(() -> focused.get() instanceof QuietButton);
            assertEquals("Chat actions for First",
                    focused.get().getAccessibleContext().getAccessibleName());

            SwingUtilities.invokeAndWait(() -> focused.get().transferFocus());
            waitUntil(() -> focused.get() == rows.get(1));
            waitUntil(() -> card(frame) != null);
            assertEquals("Second", find(card(frame), javax.swing.JTextArea.class).getText());

            SwingUtilities.invokeAndWait(() -> {
                Object key = rows.get(1).getInputMap().get(
                        javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0));
                javax.swing.Action close = rows.get(1).getActionMap().get(key);
                assertTrue(close.isEnabled());
                close.actionPerformed(null);
                assertNull(card(frame));
                assertFalse(close.isEnabled(), "Escape is free for the panel again");
            });
        });
    }

    @Test
    void tabShowsTheCardOfAChatItHasToScrollTo() throws Exception {
        long now = System.currentTimeMillis();
        List<SessionSummary> many = new java.util.ArrayList<>();
        for (int i = 0; i < 40; i++) {
            many.add(tagged("s" + i, "Chat " + i, now - i * 1000L, 3, false, false, 0L, List.of()));
        }
        inWindow(id -> { }, many, frame -> {
            javax.swing.JComponent last = rows(frame.getContentPane()).get(39);
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(last.getVisibleRect().isEmpty());
                last.requestFocusInWindow(java.awt.event.FocusEvent.Cause.TRAVERSAL_FORWARD);
            });
            waitUntil(() -> card(frame) != null);
            assertEquals("Chat 39", find(card(frame), javax.swing.JTextArea.class).getText());
            assertEquals(last.getHeight(), last.getVisibleRect().height);
            Thread.sleep(200);
            SwingUtilities.invokeAndWait(() -> assertNotNull(card(frame), "stays open"));
        });
    }

    private interface WindowCheck {
        void run(javax.swing.JFrame frame) throws Exception;
    }

    private static void inWindow(java.util.function.Consumer<String> onSelect, List<SessionSummary> sessions,
            WindowCheck check) throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless(), "Requires display");
        AtomicReference<javax.swing.JFrame> frame = new AtomicReference<>();
        try {
            SwingUtilities.invokeAndWait(() -> {
                SessionSidebarPanel sidebar = new SessionSidebarPanel(new SessionSidebarPanel.Callbacks() {
                    @Override public void onSelectSession(String sessionId) { onSelect.accept(sessionId); }
                    @Override public void onNewChat() {}
                    @Override public void onTogglePin(String sessionId, boolean pinned) {}
                    @Override public void onRenameSession(String sessionId, String newTitle) {}
                    @Override public void onDeleteSession(String sessionId) {}
                });
                sidebar.setSessions(sessions, "", "");
                frame.set(new javax.swing.JFrame());
                frame.get().add(sidebar, java.awt.BorderLayout.WEST);
                frame.get().setSize(800, 400);
                frame.get().setVisible(true);
                frame.get().validate();
            });
            new java.awt.Robot().waitForIdle();
            check.run(frame.get());
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                if (frame.get() != null) {
                    frame.get().dispose();
                }
            });
        }
    }

    private static void waitUntil(java.util.function.BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        boolean[] met = new boolean[1];
        while (!met[0] && System.nanoTime() < deadline) {
            SwingUtilities.invokeAndWait(() -> met[0] = condition.getAsBoolean());
            Thread.sleep(20);
        }
        assertTrue(met[0]);
    }

    private static DsHoverCard card(javax.swing.JFrame frame) {
        return find(frame.getLayeredPane(), DsHoverCard.class);
    }

    private static void mouse(javax.swing.JComponent target, int id) {
        int button = id == java.awt.event.MouseEvent.MOUSE_PRESSED || id == java.awt.event.MouseEvent.MOUSE_CLICKED
                ? java.awt.event.MouseEvent.BUTTON1 : java.awt.event.MouseEvent.NOBUTTON;
        target.dispatchEvent(new java.awt.event.MouseEvent(target, id, System.currentTimeMillis(), 0, 20, 8,
                button == 0 ? 0 : 1, false, button));
    }

    private static List<javax.swing.JComponent> rows(Container root) {
        List<javax.swing.JComponent> rows = new java.util.ArrayList<>();
        for (Component component : root.getComponents()) {
            String type = component.getClass().getSimpleName();
            if (type.equals("SessionRowPanel") || type.equals("TrashRowPanel")) {
                rows.add((javax.swing.JComponent) component);
            } else if (component instanceof Container child) {
                rows.addAll(rows(child));
            }
        }
        return rows;
    }

    private static <T extends Component> T find(Container root, Class<T> type) {
        for (Component component : root.getComponents()) {
            if (type.isInstance(component)) {
                return type.cast(component);
            }
            T found = component instanceof Container child ? find(child, type) : null;
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static boolean says(DsHoverCard card, String text) {
        return java.util.Arrays.stream(card.getComponents()).anyMatch(
                part -> part instanceof javax.swing.JTextArea area && text.equals(area.getText()));
    }

    private static org.qainsights.jmeter.ai.gui.ds.DsPill findPillWithText(Container root, String text) {
        for (Component component : root.getComponents()) {
            if (component instanceof org.qainsights.jmeter.ai.gui.ds.DsPill pill && text.equals(pill.getText())) {
                return pill;
            }
            if (component instanceof Container child) {
                org.qainsights.jmeter.ai.gui.ds.DsPill found = findPillWithText(child, text);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static QuietButton findButtonWithTooltip(Container root, String tooltip) {
        for (Component component : root.getComponents()) {
            if (component instanceof QuietButton button && tooltip.equals(button.getToolTipText())) {
                return button;
            }
            if (component instanceof Container child) {
                QuietButton found = findButtonWithTooltip(child, tooltip);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static javax.swing.JTextField findTextFieldWithText(java.awt.Container root, String text) {
        for (java.awt.Component c : root.getComponents()) {
            if (c instanceof javax.swing.JTextField tf && text.equals(tf.getText())) {
                return tf;
            }
            if (c instanceof java.awt.Container child) {
                javax.swing.JTextField found = findTextFieldWithText(child, text);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }
}
