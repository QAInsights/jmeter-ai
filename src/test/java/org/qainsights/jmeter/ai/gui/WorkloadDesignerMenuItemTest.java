package org.qainsights.jmeter.ai.gui;

import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.gui.ds.DsMessage;
import org.qainsights.jmeter.ai.load.LoadCommandHandler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mockStatic;

class WorkloadDesignerMenuItemTest {

    @Test
    void runMenuOpensWorkloadDesignerWithoutTheChat() {
        try (var launcher = mockStatic(WorkloadDesignerLauncher.class)) {
            var item = new WorkloadDesignerMenuItem();
            assertEquals(16, item.getIcon().getIconWidth());
            item.doClick(0);
            launcher.verify(WorkloadDesignerLauncher::open);
        }
    }

    @Test
    void designerStaysClosedWhileAnAgentIsChangingThePlan() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try (var chat = mockStatic(AiMenuItem.class); var message = mockStatic(DsMessage.class);
                    var load = mockStatic(LoadCommandHandler.class)) {
                chat.when(AiMenuItem::isChatWorking).thenReturn(true);
                WorkloadDesignerLauncher.open();
                message.verify(() -> DsMessage.show(any(), eq("Workload Designer"), contains("still working")));
                load.verifyNoInteractions();
            }
        });
    }

    @Test
    void loadIconsAreAvailableAtBundledSizes() {
        for (int size : new int[] {16, 22, 32, 48}) {
            var icon = WorkloadDesignerMenuItem.getLoadIcon(size);
            assertEquals(size, icon.getIconWidth());
            assertEquals(size, icon.getIconHeight());
        }
    }
}
