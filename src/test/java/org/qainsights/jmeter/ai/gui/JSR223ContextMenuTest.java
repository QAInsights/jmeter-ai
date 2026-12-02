package org.qainsights.jmeter.ai.gui;

import org.apache.jmeter.gui.util.JSyntaxTextArea;
import org.apache.jmeter.protocol.java.sampler.JSR223Sampler;
import org.apache.jmeter.testbeans.gui.TestBeanGUI;
import org.apache.jmeter.util.JMeterUtils;
import org.apache.jorphan.gui.ui.TextAreaUIWithUndo;
import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.qainsights.jmeter.ai.service.AiService;
import org.qainsights.jmeter.ai.utils.AiConfig;
import org.qainsights.jmeter.ai.utils.Constants;

import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.event.PopupMenuEvent;
import java.awt.GraphicsEnvironment;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

class JSR223ContextMenuTest {

    @Test
    void samplerEditorUndoesAndRedoesAFullSelectionRefactorWithJMeterUndoInstalled() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        if (JMeterUtils.getJMeterProperties() == null) {
            JMeterUtils.loadJMeterProperties("nonexistent.properties");
        }
        String original = "def first = 100\ndef second = 200\nlog.info((first + second).toString())\n";
        String refactored = "def total = 100 + 200\nlog.info(total.toString())";
        AiService service = mock(AiService.class);
        when(service.generateResponse(anyList(), eq("test-model"))).thenReturn(refactored);
        JSyntaxTextArea[] editor = new JSyntaxTextArea[1];
        CountDownLatch completed = new CountDownLatch(1);
        SwingUtilities.invokeAndWait(() -> {
            Object previousUi = UIManager.get(TextAreaUIWithUndo.UI_CLASS);
            Object previousBackup = UIManager.get(TextAreaUIWithUndo.BACKUP_UI_CLASS);
            try {
                TextAreaUIWithUndo.install(UIManager.getDefaults());
                var panel = new TestBeanGUI(JSR223Sampler.class);
                panel.configure(new JSR223Sampler());
                editor[0] = (JSyntaxTextArea) CodeCommandHandler.findRSyntaxTextArea(panel);
            } finally {
                UIManager.put(TextAreaUIWithUndo.UI_CLASS, previousUi);
                UIManager.put(TextAreaUIWithUndo.BACKUP_UI_CLASS, previousBackup);
            }
            JSyntaxTextArea area = editor[0];
            assertNotNull(area);
            assertEquals("undo", area.getInputMap().get(Constants.UNDO_KEY_STROKE));
            area.setInitialText("println 'existing'");
            area.selectAll();
            area.replaceSelection(original);
            area.selectAll();
            area.addPropertyChangeListener("editable", event -> {
                if (Boolean.TRUE.equals(event.getNewValue())) {
                    completed.countDown();
                }
            });
            JSR223ContextMenu.addContextMenu(area, () -> service, () -> "test-model");
            Arrays.stream(area.getPopupMenu().getComponents())
                    .filter(JMenuItem.class::isInstance)
                    .map(JMenuItem.class::cast)
                    .filter(item -> "Refactor Code".equals(item.getText()))
                    .findFirst().orElseThrow().doClick(0);
        });
        assertTrue(completed.await(5, TimeUnit.SECONDS));
        SwingUtilities.invokeAndWait(() -> {
            JSyntaxTextArea area = editor[0];
            assertEquals(refactored, area.getText());
            area.setCaretPosition(1);
            invokeEditorShortcut(area, Constants.UNDO_KEY_STROKE);
            assertEquals(original, area.getText());
            int modifier = Constants.UNDO_KEY_STROKE.getModifiers();
            KeyStroke redo = KeyStroke.getKeyStroke(KeyEvent.VK_Y, modifier);
            invokeEditorShortcut(area, area.getInputMap().get(redo) != null ? redo : Constants.REDO_KEY_STROKE);
            assertEquals(refactored, area.getText());
            invokeEditorShortcut(area, Constants.UNDO_KEY_STROKE);
            invokeEditorShortcut(area, Constants.REDO_KEY_STROKE);
            assertEquals(refactored, area.getText());
        });
    }

    private static void invokeEditorShortcut(JSyntaxTextArea area, KeyStroke shortcut) {
        var action = area.getActionMap().get(area.getInputMap().get(shortcut));
        assertNotNull(action);
        action.actionPerformed(new ActionEvent(area, ActionEvent.ACTION_PERFORMED, null));
    }

    @Test
    void addContextMenuUsesRsyntaxPopupMenu() {
        RSyntaxTextArea textArea = new RSyntaxTextArea();
        JPopupMenu existingPopup = textArea.getPopupMenu();
        AiService aiService = mock(AiService.class);

        try (MockedStatic<AiConfig> aiConfig = mockStatic(AiConfig.class)) {
            aiConfig.when(() -> AiConfig.getProperty("jmeter.ai.refactoring.enabled", "true")).thenReturn("true");

            JSR223ContextMenu.addContextMenu(textArea, aiService);

            assertSame(existingPopup, textArea.getPopupMenu());
            assertTrue(Arrays.stream(textArea.getPopupMenu().getComponents())
                    .filter(JMenuItem.class::isInstance)
                    .map(JMenuItem.class::cast)
                    .anyMatch(item -> "Refactor Code".equals(item.getText())));
            assertTrue(Arrays.stream(textArea.getPopupMenu().getComponents())
                    .filter(JMenuItem.class::isInstance)
                    .map(JMenuItem.class::cast)
                    .anyMatch(item -> "Functions Dialog".equals(item.getText())));
            assertTrue(Boolean.TRUE.equals(textArea.getClientProperty("contextMenuAdded")));
        }
    }

    @Test
    void addContextMenuLeavesAiActionsDisabledWithoutService() {
        RSyntaxTextArea textArea = new RSyntaxTextArea();
        textArea.setText("vars.put('key', 'value')");
        textArea.select(0, textArea.getText().length());

        try (MockedStatic<AiConfig> aiConfig = mockStatic(AiConfig.class)) {
            aiConfig.when(() -> AiConfig.getProperty("jmeter.ai.refactoring.enabled", "true")).thenReturn("true");

            JSR223ContextMenu.addContextMenu(textArea, null);
            JPopupMenu popupMenu = textArea.getPopupMenu();
            for (javax.swing.event.PopupMenuListener listener : popupMenu.getPopupMenuListeners()) {
                listener.popupMenuWillBecomeVisible(new PopupMenuEvent(popupMenu));
            }

            JMenuItem cutItem = Arrays.stream(popupMenu.getComponents())
                    .filter(JMenuItem.class::isInstance)
                    .map(JMenuItem.class::cast)
                    .filter(item -> "Cut".equals(item.getText()))
                    .findFirst()
                    .orElse(null);
            JMenuItem refactorItem = Arrays.stream(popupMenu.getComponents())
                    .filter(JMenuItem.class::isInstance)
                    .map(JMenuItem.class::cast)
                    .filter(item -> "Refactor Code".equals(item.getText()))
                    .findFirst()
                    .orElse(null);

            assertNotNull(cutItem);
            assertNotNull(refactorItem);
            assertTrue(cutItem.isEnabled());
            assertFalse(refactorItem.isEnabled());
        }
    }

    @Test
    void addContextMenuEnablesAiActionsWithSelectionAndService() {
        RSyntaxTextArea textArea = new RSyntaxTextArea();
        textArea.setText("vars.put('key', 'value')");
        textArea.select(0, textArea.getText().length());

        try (MockedStatic<AiConfig> aiConfig = mockStatic(AiConfig.class)) {
            aiConfig.when(() -> AiConfig.getProperty("jmeter.ai.refactoring.enabled", "true")).thenReturn("true");

            JSR223ContextMenu.addContextMenu(textArea, mock(AiService.class));
            JPopupMenu popupMenu = textArea.getPopupMenu();
            for (javax.swing.event.PopupMenuListener listener : popupMenu.getPopupMenuListeners()) {
                listener.popupMenuWillBecomeVisible(new PopupMenuEvent(popupMenu));
            }

            JMenuItem refactorItem = Arrays.stream(popupMenu.getComponents())
                    .filter(JMenuItem.class::isInstance)
                    .map(JMenuItem.class::cast)
                    .filter(item -> "Refactor Code".equals(item.getText()))
                    .findFirst()
                    .orElse(null);
            JMenuItem tryCatchItem = Arrays.stream(popupMenu.getComponents())
                    .filter(JMenuItem.class::isInstance)
                    .map(JMenuItem.class::cast)
                    .filter(item -> "Try, Catch, Finally".equals(item.getText()))
                    .findFirst()
                    .orElse(null);

            assertNotNull(refactorItem);
            assertNotNull(tryCatchItem);
            assertTrue(refactorItem.isEnabled());
            assertTrue(tryCatchItem.isEnabled());
        }
    }

    @Test
    void addContextMenuDoesNotInstallCustomItemsWhenRefactoringDisabled() {
        RSyntaxTextArea textArea = new RSyntaxTextArea();

        try (MockedStatic<AiConfig> aiConfig = mockStatic(AiConfig.class)) {
            aiConfig.when(() -> AiConfig.getProperty("jmeter.ai.refactoring.enabled", "true")).thenReturn("false");

            JSR223ContextMenu.addContextMenu(textArea, mock(AiService.class));

            assertFalse(Arrays.stream(textArea.getPopupMenu().getComponents())
                    .filter(JMenuItem.class::isInstance)
                    .map(JMenuItem.class::cast)
                    .anyMatch(item -> "Refactor Code".equals(item.getText())));
            assertFalse(Boolean.TRUE.equals(textArea.getClientProperty("contextMenuAdded")));
        }
    }
}
