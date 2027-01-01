package org.qainsights.jmeter.ai.gui;

import java.awt.Component;
import java.awt.Container;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;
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
