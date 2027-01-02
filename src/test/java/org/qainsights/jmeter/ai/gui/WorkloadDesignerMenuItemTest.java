package org.qainsights.jmeter.ai.gui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mockStatic;

class WorkloadDesignerMenuItemTest {

    @Test
    void runMenuOpensWorkloadDesignerInChat() {
        try (var chat = mockStatic(AiMenuItem.class)) {
            var item = new WorkloadDesignerMenuItem();
            assertEquals(16, item.getIcon().getIconWidth());
            item.doClick(0);
            chat.verify(() -> AiMenuItem.runInChat("@load"));
        }
    }
}
