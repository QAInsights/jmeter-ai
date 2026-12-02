package org.qainsights.jmeter.ai.gui;

import java.lang.reflect.Field;
import java.util.ArrayList;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.MainFrame;
import org.apache.jmeter.gui.tree.JMeterTreeListener;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.protocol.http.sampler.HTTPSamplerProxy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.qainsights.jmeter.ai.lint.ElementRenamer;
import org.qainsights.jmeter.ai.service.AiService;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UndoRedoDispatcherTest {

    @Test
    void parameterizeUndoRunsOnTheEdtWithoutAProvider() throws Exception {
        java.util.concurrent.atomic.AtomicBoolean onEdt = new java.util.concurrent.atomic.AtomicBoolean();
        java.util.concurrent.CountDownLatch completed = new java.util.concurrent.CountDownLatch(1);
        doAnswer(call -> {
            onEdt.set(javax.swing.SwingUtilities.isEventDispatchThread());
            completed.countDown();
            return null;
        }).when(callback).appendMessageToChat(anyString());
        new UndoRedoDispatcher(callback).undoLastParameterize();
        assertTrue(completed.await(2, java.util.concurrent.TimeUnit.SECONDS));
        verify(callback).appendMessageToChat(startsWith("Nothing to undo"));
        assertTrue(onEdt.get());
        verifyNoInteractions(aiService);
        verify(callback, never()).getSelectedModel();
        verify(callback, never()).resolveAiService(anyString());
    }

    @Mock
    private CommandCallback callback;

    @Mock
    private AiService aiService;

    @Test
    void testUndoLastRename_NoModelSelected() throws Exception {
        when(callback.getSelectedModel()).thenReturn(null);

        UndoRedoDispatcher dispatcher = new UndoRedoDispatcher(callback);
        dispatcher.undoLastRename();

        verify(callback, timeout(2000)).appendMessageToChat("Nothing to undo.");
        verifyNoInteractions(aiService);
    }

    @Test
    void undoLastRenameRestoresTheOriginalNameWithoutAModel() throws Exception {
        Field renameHistory = ElementRenamer.class.getDeclaredField("lastRenameOperation");
        Field undoHistory = ElementRenamer.class.getDeclaredField("lastUndoneOperation");
        renameHistory.setAccessible(true);
        undoHistory.setAccessible(true);
        Object previousRenameHistory = renameHistory.get(null);
        Object previousUndoHistory = undoHistory.get(null);
        try {
            renameHistory.set(null, new ArrayList<>());
            undoHistory.set(null, new ArrayList<>());
            HTTPSamplerProxy sampler = new HTTPSamplerProxy();
            sampler.setName("HTTP Request");
            sampler.setEnabled(true);
            JMeterTreeNode node = new JMeterTreeNode(sampler, null);
            AiService renameService = mock(AiService.class);
            when(renameService.generateResponse(anyList())).thenReturn("Element 1: Login");

            GuiPackage gui = mock(GuiPackage.class);
            JMeterTreeListener selection = mock(JMeterTreeListener.class);
            when(gui.getTreeListener()).thenReturn(selection);
            when(selection.getSelectedNodes()).thenReturn(new JMeterTreeNode[] {node});
            when(gui.getTreeModel()).thenReturn(mock(JMeterTreeModel.class));
            when(gui.getMainFrame()).thenReturn(mock(MainFrame.class));
            try (MockedStatic<GuiPackage> guiPackage = mockStatic(GuiPackage.class)) {
                guiPackage.when(GuiPackage::getInstance).thenReturn(gui);
                assertEquals("Successfully renamed 1 elements in the test plan",
                        new ElementRenamer(renameService).renameElements());
            }
            assertEquals("Login", node.getName());

            when(callback.getSelectedModel()).thenReturn(null);
            new UndoRedoDispatcher(callback).undoLastRename();

            verify(callback, timeout(2000)).appendMessageToChat("Successfully restored 1 element names.");
            assertEquals("HTTP Request", node.getName());
            assertEquals("HTTP Request", sampler.getName());
            verify(renameService).generateResponse(anyList());
        } finally {
            renameHistory.set(null, previousRenameHistory);
            undoHistory.set(null, previousUndoHistory);
        }
    }

    @Test
    void testUndoLastRename_WithModelSelected() throws Exception {
        when(callback.getSelectedModel()).thenReturn("openai:gpt-4o");
        when(callback.resolveAiService("openai:gpt-4o")).thenReturn(aiService);

        UndoRedoDispatcher dispatcher = new UndoRedoDispatcher(callback);
        dispatcher.undoLastRename();

        // Since lastRenameOperation is empty initially, it should return "Nothing to undo."
        verify(callback, timeout(2000)).appendMessageToChat("Nothing to undo.");
    }

    @Test
    void testRedoLastUndo() throws Exception {
        when(callback.getSelectedModel()).thenReturn("openai:gpt-4o");
        when(callback.resolveAiService("openai:gpt-4o")).thenReturn(aiService);

        UndoRedoDispatcher dispatcher = new UndoRedoDispatcher(callback);
        dispatcher.redoLastUndo();

        // Since lastUndoneOperation is empty initially, it should return "Nothing to redo."
        verify(callback, timeout(2000)).appendMessageToChat("Nothing to redo.");
    }

    @Test
    void testUndoLastWrap() throws Exception {
        UndoRedoDispatcher dispatcher = new UndoRedoDispatcher(callback);
        dispatcher.undoLastWrap();

        // Since WrapUndoRedoHandler has no wraps to undo, it should return "Nothing to undo."
        verify(callback, timeout(2000)).appendMessageToChat("Nothing to undo.");
    }
}
