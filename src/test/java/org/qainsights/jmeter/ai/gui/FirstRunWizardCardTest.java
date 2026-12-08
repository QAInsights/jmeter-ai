package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.Font;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

import com.github.weisj.darklaf.LafManager;
import com.github.weisj.darklaf.theme.DarculaTheme;
import com.github.weisj.darklaf.theme.IntelliJTheme;
import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.service.firstrun.FirstRunTarget;

import static org.junit.jupiter.api.Assertions.*;

class FirstRunWizardCardTest {

    @Test
    void supportsStepNavigationSkipAndConnectedProviderState() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AtomicInteger connectClicks = new AtomicInteger();
            AtomicInteger skipClicks = new AtomicInteger();
            AtomicReference<FirstRunWizardCard.Step> stepSeen = new AtomicReference<>();
            FirstRunWizardCard.State state = new FirstRunWizardCard.State(
                    FirstRunWizardCard.Step.PROVIDER, false, false, "Free", true, false,
                    FirstRunTarget.demoTarget());

            FirstRunWizardCard card = new FirstRunWizardCard(
                    state,
                    new Font(Font.DIALOG, Font.PLAIN, 13),
                    connectClicks::incrementAndGet,
                    skipClicks::incrementAndGet,
                    stepSeen::set,
                    (choice, target) -> { });

            assertEquals(FirstRunWizardCard.Step.PROVIDER, card.currentStep());
            assertEquals("Continue Free", card.step1PrimaryButton().getText());

            card.step1PrimaryButton().doClick();
            assertEquals(FirstRunWizardCard.Step.TARGET, card.currentStep());
            assertEquals(FirstRunWizardCard.Step.TARGET, stepSeen.get());

            card.skipButton().doClick();
            assertEquals(1, skipClicks.get());

            FirstRunWizardCard.State usedState = new FirstRunWizardCard.State(
                    FirstRunWizardCard.Step.PROVIDER, false, false, "Free", true, true,
                    FirstRunTarget.demoTarget());
            FirstRunWizardCard usedCard = new FirstRunWizardCard(
                    usedState,
                    new Font(Font.DIALOG, Font.PLAIN, 13),
                    connectClicks::incrementAndGet,
                    () -> { },
                    s -> { },
                    (choice, target) -> { });
            assertEquals("Connect a provider", usedCard.step1PrimaryButton().getText());
            usedCard.step1PrimaryButton().doClick();
            assertEquals(1, connectClicks.get());
        });
    }

    @Test
    void validatesCustomUrlsDisablesHtmlAndBuildsSelectedTarget() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AtomicReference<FirstRunWizardCard.ProviderChoice> chosenMode = new AtomicReference<>();
            AtomicReference<FirstRunTarget> chosenTarget = new AtomicReference<>();
            FirstRunWizardCard.State state = new FirstRunWizardCard.State(
                    FirstRunWizardCard.Step.TARGET, false, false, "Free", true, false,
                    FirstRunTarget.demoTarget());

            FirstRunWizardCard card = new FirstRunWizardCard(
                    state,
                    new Font(Font.DIALOG, Font.PLAIN, 13),
                    () -> { },
                    () -> { },
                    s -> { },
                    (choice, target) -> {
                        chosenMode.set(choice);
                        chosenTarget.set(target);
                    });

            assertTrue(card.buildAndRunButton().isEnabled());
            assertFalse(card.urlField().isInvalid());
            assertTrue(card.urlFeedbackText().contains("jmeter.ai"));

            // Invalid URL marks DsField invalid & disables Build & Run
            card.urlTextField().setText("javascript:alert(1)");
            assertTrue(card.urlField().isInvalid());
            assertFalse(card.buildAndRunButton().isEnabled());
            assertTrue(card.urlFeedbackText().contains("http:// and https://"));

            // Clearing reverts cleanly to Demo target
            card.urlTextField().setText("");
            assertFalse(card.urlField().isInvalid());
            assertTrue(card.buildAndRunButton().isEnabled());
            assertTrue(card.urlFeedbackText().contains("jmeter.ai"));

            // Valid custom URL enables Build & Run with single-click inline consent
            card.urlTextField().setText("https://api.example.com/v1/ping");
            assertFalse(card.urlField().isInvalid());
            assertTrue(card.buildAndRunButton().isEnabled());
            assertTrue(card.urlFeedbackText().contains("api.example.com"));

            JTextArea feedback = findTextArea(card);
            assertNotNull(feedback);
            assertEquals(Boolean.TRUE, feedback.getClientProperty("html.disable"));

            card.buildAndRunButton().doClick();
            assertEquals(FirstRunWizardCard.ProviderChoice.FREE_AGENT, chosenMode.get());
            assertEquals("api.example.com", chosenTarget.get().host());
            assertEquals("/v1/ping", chosenTarget.get().path());
        });
    }

    @Test
    void adaptsToNarrow320pxWidthZoomAndThemeSwitchesWithoutClipping() throws Exception {
        var previousLaf = UIManager.getLookAndFeel();
        try {
            SwingUtilities.invokeAndWait(() -> {
                LafManager.install(new IntelliJTheme());
                FirstRunWizardCard.State state = new FirstRunWizardCard.State(
                        FirstRunWizardCard.Step.TARGET, true, true, "Claude", true, false,
                        FirstRunTarget.demoTarget());
                FirstRunWizardCard card = new FirstRunWizardCard(
                        state, new Font(Font.DIALOG, Font.PLAIN, 13),
                        () -> { }, () -> { }, s -> { }, (c, t) -> { });

                JPanel host = new JPanel(new BorderLayout());
                host.add(card, BorderLayout.NORTH);
                host.setSize(320, 700);
                card.updateContentWidth(320);
                host.doLayout();
                card.doLayout();

                assertTrue(card.getWidth() <= 320);
                assertTrue(card.buildAndRunButton().isShowing() || card.buildAndRunButton().getPreferredSize().width > 0);
                assertTrue(card.buildAndRunButton().getX() + card.buildAndRunButton().getWidth() <= card.getWidth() + 1);

                card.applyFont(new Font(Font.DIALOG, Font.PLAIN, 16));
                LafManager.install(new DarculaTheme());
                card.applyTheme();
                card.updateContentWidth(320);
                host.doLayout();
                assertTrue(card.getPreferredSize().height > 0);
            });
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                try {
                    if (previousLaf != null) {
                        UIManager.setLookAndFeel(previousLaf);
                    }
                } catch (Exception ignored) {
                }
            });
        }
    }

    private static JTextArea findTextArea(Container root) {
        for (Component child : root.getComponents()) {
            if (child instanceof JTextArea area) {
                return area;
            }
            if (child instanceof Container container) {
                JTextArea nested = findTextArea(container);
                if (nested != null) {
                    return nested;
                }
            }
        }
        return null;
    }
}
