package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.Font;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import javax.accessibility.AccessibleAction;
import javax.accessibility.AccessibleContext;
import javax.accessibility.AccessibleRole;
import javax.accessibility.AccessibleState;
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

            AccessibleContext freeOptionA11y = findSelectedRadioCardContext(card);
            assertNotNull(freeOptionA11y);
            assertTrue(freeOptionA11y.getAccessibleStateSet().contains(AccessibleState.SELECTED));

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
            assertNotNull(card.urlFeedbackArea());
            assertEquals(Boolean.TRUE, card.urlFeedbackArea().getClientProperty("html.disable"));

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

            card.buildAndRunButton().doClick();
            assertEquals(FirstRunWizardCard.ProviderChoice.FREE_AGENT, chosenMode.get());
            assertEquals("api.example.com", chosenTarget.get().host());
            assertEquals("/v1/ping", chosenTarget.get().path());
        });
    }

    @Test
    void demoCardRunsDemoInOneActivationAndOnlyReselectsAfterACustomUrl() throws Exception {
        FutureTask<Void> body = new FutureTask<>(() -> {
            List<FirstRunTarget> runs = new ArrayList<>();
            FirstRunWizardCard card = new FirstRunWizardCard(
                    new FirstRunWizardCard.State(
                            FirstRunWizardCard.Step.TARGET, false, false, "Free", true, false,
                            FirstRunTarget.demoTarget()),
                    new Font(Font.DIALOG, Font.PLAIN, 13),
                    () -> { },
                    () -> { },
                    s -> { },
                    (choice, target) -> runs.add(target));
            AccessibleContext demoCardContext = findDemoCardContext(card);
            assertNotNull(demoCardContext);
            assertEquals(AccessibleRole.PUSH_BUTTON, demoCardContext.getAccessibleRole());
            assertFalse(demoCardContext.getAccessibleStateSet().contains(AccessibleState.CHECKED));
            AccessibleAction demoCard = demoCardContext.getAccessibleAction();
            assertEquals("Run demo", demoCard.getAccessibleActionDescription(0));
            assertEquals("Run demo", card.buildAndRunButton().getText());

            demoCard.doAccessibleAction(0);
            assertEquals(1, runs.size());
            assertEquals(FirstRunTarget.Kind.DEMO, runs.get(0).kind());

            for (String typed : new String[] {"https://api.example.com", "javascript:alert(1)", "  "}) {
                card.urlTextField().setText(typed);
                assertEquals(AccessibleRole.RADIO_BUTTON, demoCardContext.getAccessibleRole());
                assertEquals("Select option", demoCard.getAccessibleActionDescription(0));
                assertEquals(typed.isBlank() ? "Run demo" : "Build & Run", card.buildAndRunButton().getText());
                demoCard.doAccessibleAction(0);
                assertEquals("", card.urlTextField().getText());
                assertEquals(AccessibleRole.PUSH_BUTTON, demoCardContext.getAccessibleRole());
                assertEquals("Run demo", demoCard.getAccessibleActionDescription(0));
                assertEquals("Run demo", card.buildAndRunButton().getText());
                assertEquals(1, runs.size());
            }
            return null;
        });
        SwingUtilities.invokeLater(body);
        body.get(30, TimeUnit.SECONDS);
    }

    @Test
    void adaptsToNarrow320pxWidthZoomAndThemeSwitchesWithoutClipping() throws Exception {
        var previousLaf = UIManager.getLookAndFeel();
        var previousTheme = LafManager.getTheme();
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
                layoutRecursively(host);

                assertTrue(card.getWidth() <= 320);
                var btn = card.buildAndRunButton();
                var btnInCard = SwingUtilities.convertRectangle(btn.getParent(), btn.getBounds(), card);
                assertTrue(btnInCard.width > 0 && btnInCard.height > 0);
                assertTrue(btnInCard.x >= 0);
                assertTrue(btnInCard.x + btnInCard.width <= card.getWidth() + 1,
                        "Expected Build & Run button right edge " + (btnInCard.x + btnInCard.width)
                                + " <= card width " + card.getWidth());

                card.applyFont(new Font(Font.DIALOG, Font.PLAIN, 16));
                LafManager.install(new DarculaTheme());
                card.applyTheme();
                card.updateContentWidth(320);
                layoutRecursively(host);
                var zoomedBtn = SwingUtilities.convertRectangle(btn.getParent(), btn.getBounds(), card);
                assertTrue(zoomedBtn.width > 0 && zoomedBtn.height > 0);
                assertTrue(zoomedBtn.x + zoomedBtn.width <= card.getWidth() + 1);
                assertTrue(card.getPreferredSize().height > 0);
            });
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                try {
                    if (previousTheme != null) {
                        LafManager.install(previousTheme);
                    }
                    if (previousLaf != null && !(previousLaf instanceof com.github.weisj.darklaf.DarkLaf)) {
                        UIManager.setLookAndFeel(previousLaf);
                    }
                } catch (Exception ignored) {
                }
            });
        }
    }

    private static void layoutRecursively(Container root) {
        root.doLayout();
        for (Component child : root.getComponents()) {
            if (child instanceof Container container) {
                layoutRecursively(container);
            }
        }
    }

    private static AccessibleContext findDemoCardContext(Container root) {
        for (Component child : root.getComponents()) {
            AccessibleContext ac = child.getAccessibleContext();
            if (ac != null && ac.getAccessibleRole() == AccessibleRole.PUSH_BUTTON
                    && ac.getAccessibleAction() != null
                    && "Run demo".equals(ac.getAccessibleAction().getAccessibleActionDescription(0))) {
                return ac;
            }
            if (child instanceof Container container) {
                AccessibleContext nested = findDemoCardContext(container);
                if (nested != null) {
                    return nested;
                }
            }
        }
        return null;
    }

    private static AccessibleContext findSelectedRadioCardContext(Container root) {
        for (Component child : root.getComponents()) {
            AccessibleContext ac = child.getAccessibleContext();
            if (ac != null && ac.getAccessibleRole() == AccessibleRole.RADIO_BUTTON
                    && ac.getAccessibleStateSet().contains(AccessibleState.SELECTED)) {
                return ac;
            }
            if (child instanceof Container container) {
                AccessibleContext nested = findSelectedRadioCardContext(container);
                if (nested != null) {
                    return nested;
                }
            }
        }
        return null;
    }
}
