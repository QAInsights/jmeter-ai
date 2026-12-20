package org.qainsights.jmeter.ai.gui;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.qainsights.jmeter.ai.service.attach.AttachmentRegistry;
import org.qainsights.jmeter.ai.utils.AiConfig;

import javax.swing.JButton;
import javax.swing.JPanel;
import java.awt.Component;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mockStatic;

class InputOptionsRowTest {

    private MockedStatic<AiConfig> aiConfigMockedStatic;
    private AttachmentBar attachmentBar;

    @BeforeEach
    void setUp() {
        aiConfigMockedStatic = mockStatic(AiConfig.class);
        aiConfigMockedStatic.when(() -> AiConfig.getProperty(anyString(), anyString()))
                .thenAnswer(invocation -> invocation.getArgument(1));
        attachmentBar = new AttachmentBar(new AttachmentRegistry(), message -> {});
    }

    @AfterEach
    void tearDown() {
        aiConfigMockedStatic.close();
    }

    @Test
    void toolsAndDeliveryActionsUseTheProvidedCallbacks() {
        AtomicBoolean mentioned = new AtomicBoolean();
        AtomicBoolean sent = new AtomicBoolean();
        InputOptionsRow row = new InputOptionsRow(null, attachmentBar, new InteractionModeSelector(true),
                () -> mentioned.set(true), () -> sent.set(true));
        JPanel tools = (JPanel) row.getComponent(0);
        JButton attach = (JButton) tools.getComponent(0);
        JButton mention = (JButton) tools.getComponent(1);
        assertNotNull(attach.getIcon());
        assertEquals("Attach file", attach.getAccessibleContext().getAccessibleName());
        assertNotNull(mention.getIcon());
        row.setDraftState(true, false);
        assertFalse(row.sendButton().isEnabled());
        mention.doClick(0);
        assertTrue(mentioned.get());
        row.setDraftState(true, true);
        row.sendButton().doClick(0);
        assertTrue(sent.get());
    }

    @Test
    void zoomedApprovalRemainsInsideTheToolbarWhenItWraps() {
        var modes = new InteractionModeSelector(true);
        var row = new InputOptionsRow(null, attachmentBar, modes, () -> { }, () -> { });
        row.setCompact(true);
        var approval = modes.getComponent(1);
        approval.setFont(approval.getFont().deriveFont(32f));
        row.setSize(modes.getPreferredSize().width - 16, 1);
        row.setSize(row.getWidth(), row.getPreferredSize().height);
        row.doLayout();
        modes.doLayout();
        assertTrue(approval.getY() >= modes.getComponent(0).getHeight());
        assertTrue(approval.getY() + approval.getHeight() <= modes.getHeight());
        assertTrue(modes.getY() + modes.getHeight() <= row.getHeight());
    }

    @Test
    void oversizedSpendMeterGetsItsOwnLineWithoutHidingTheModel() {
        var model = new JButton("GPT-5.2");
        var effort = new JButton("Thinking Medium");
        var meter = new ContextStatsLabel();
        meter.setText("90% · $120.50 / $150.00 monthly");
        meter.setFont(meter.getFont().deriveFont(28f));
        var footer = new ComposerRow(model, effort, meter);
        footer.setSize(300, 1);
        footer.setSize(300, footer.getPreferredSize().height);
        footer.doLayout();
        assertEquals(model.getPreferredSize().width, model.getWidth());
        assertTrue(meter.getY() >= effort.getY() + effort.getHeight());
        assertTrue(meter.getX() >= 0);
        assertEquals(footer.getHeight(), meter.getY() + meter.getHeight());
    }

    @Test
    void stopStaysAvailableWhileQueueFollowsTheDraft() {
        AtomicBoolean stopped = new AtomicBoolean();
        InputOptionsRow row = new InputOptionsRow(null, attachmentBar, new InteractionModeSelector(true),
                () -> { }, () -> { });
        row.setDraftState(true, false);
        row.showStop(() -> stopped.set(true), true);
        assertTrue(row.isStopShowing());
        assertFalse(row.sendButton().isVisible());
        row.setQueueHint(true);
        row.setDraftState(true, true);
        assertTrue(row.sendButton().isVisible());
        assertEquals("Queue message", row.sendButton().getToolTipText());
        for (Component action : row.sendButton().getParent().getComponents()) {
            if (action instanceof StopButton stop) {
                stop.doClick(0);
            }
        }
        assertTrue(stopped.get());
        row.hideStop();
        assertFalse(row.isStopShowing());
        row.showStop(() -> { }, false);
        assertFalse(row.sendButton().isVisible());
    }
}
