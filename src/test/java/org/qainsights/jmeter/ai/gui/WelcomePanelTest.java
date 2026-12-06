package org.qainsights.jmeter.ai.gui;

import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Font;
import java.awt.BorderLayout;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WelcomePanelTest {

    @Test
    void freeWelcomeShowsPrivacyAndOnlyItsExactMessageGetsDetailsAction() {
        String freeWelcome = WelcomeMessages.freeWelcome();
        assertTrue(freeWelcome.contains(
                org.qainsights.jmeter.ai.service.StarterAiService.PRIVACY_NOTICE));
        WelcomePanel freePanel = new WelcomePanel(
                freeWelcome, new Font(Font.DIALOG, Font.PLAIN, 13), () -> { });
        WelcomePanel otherPanel = new WelcomePanel(
                "# Welcome\n\nFeather Wand Free is available.",
                new Font(Font.DIALOG, Font.PLAIN, 13), () -> { });

        assertTrue(findTextPane(freePanel).getText().contains(
                org.qainsights.jmeter.ai.service.StarterAiService.PRIVACY_NOTICE));
        assertNotNull(findButton(freePanel, "How Free works"));
        assertNull(findButton(otherPanel, "How Free works"));
    }

    @Test
    void freeWelcomeActionsWrapAtMinimumWidthWithoutClipping() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            WelcomePanel panel = new WelcomePanel(WelcomeMessages.freeWelcome(),
                    new Font(Font.DIALOG, Font.PLAIN, 13), () -> { });
            int minimumWidth = panel.getMinimumSize().width;
            JPanel parent = new JPanel(new BorderLayout());
            parent.add(panel, BorderLayout.CENTER);
            parent.setSize(minimumWidth, 800);
            parent.doLayout();
            panel.getPreferredSize();
            panel.doLayout();

            JPanel body = (JPanel) panel.getComponent(0);
            body.doLayout();
            JPanel actionRow = null;
            for (Component child : body.getComponents()) {
                if (child instanceof JPanel candidate && candidate.getLayout() instanceof WrapLayout) {
                    actionRow = candidate;
                    break;
                }
            }
            assertNotNull(actionRow);
            actionRow.doLayout();
            JButton connect = findButton(actionRow, "Connect a provider");
            JButton howFreeWorks = findButton(actionRow, "How Free works");
            assertNotNull(connect);
            assertNotNull(howFreeWorks);
            assertTrue(connect.getY() != howFreeWorks.getY());
            assertTrue(connect.getX() >= 0 && connect.getY() >= 0);
            assertTrue(connect.getX() + connect.getWidth() <= actionRow.getWidth());
            assertTrue(connect.getY() + connect.getHeight() <= actionRow.getHeight());
            assertTrue(howFreeWorks.getX() >= 0 && howFreeWorks.getY() >= 0);
            assertTrue(howFreeWorks.getX() + howFreeWorks.getWidth() <= actionRow.getWidth());
            assertTrue(howFreeWorks.getY() + howFreeWorks.getHeight() <= actionRow.getHeight());
            assertTrue(actionRow.getX() >= 0 && actionRow.getY() >= 0);
            assertTrue(actionRow.getX() + actionRow.getWidth() <= body.getWidth());
            assertTrue(actionRow.getY() + actionRow.getHeight() <= body.getHeight());
        });
    }

    @Test
    void keepsWelcomeContentInADedicatedAccessibleSurface() {
        String markdown = "# Welcome to Feather Wand\n\nAsk about your test plan.";
        WelcomePanel panel = new WelcomePanel(
                markdown, new Font(Font.DIALOG, Font.PLAIN, 13));

        assertEquals(markdown, panel.getMarkdown());
        assertNotNull(findTextPane(panel));
        assertEquals(0, countLabels(panel));
        panel.applyTheme();
        panel.applyFont(new Font(Font.DIALOG, Font.PLAIN, 15));
    }

    @Test
    void preferredHeightAdaptsWhenTheTranscriptNarrows() {
        WelcomePanel panel = new WelcomePanel(
                "# Welcome\n\nA longer setup message that wraps across several lines "
                        + "when the chat panel becomes narrow.",
                new Font(Font.DIALOG, Font.PLAIN, 13));
        javax.swing.JPanel parent = new javax.swing.JPanel();
        parent.add(panel);
        parent.setSize(500, 600);
        int wideHeight = panel.getPreferredSize().height;

        parent.setSize(350, 600);
        int narrowHeight = panel.getPreferredSize().height;
        org.junit.jupiter.api.Assertions.assertTrue(narrowHeight >= wideHeight);
    }

    @Test
    void optionalConnectButtonInvokesItsAction() {
        AtomicInteger invoked = new AtomicInteger();
        WelcomePanel panel = new WelcomePanel(
                "# Welcome", new Font(Font.DIALOG, Font.PLAIN, 13), invoked::incrementAndGet);

        assertNotNull(panel.connectButton());
        assertEquals("Connect a provider", panel.connectButton().getText());
        panel.connectButton().doClick();
        assertEquals(1, invoked.get());
    }

    @Test
    void benchmarkCardWrapsAndOpensTheSameLinkWhenAProviderIsUnconfigured() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AtomicInteger opened = new AtomicInteger();
            WelcomePanel welcome = new WelcomePanel("# Welcome\n\nSetup instructions.",
                    new Font(Font.DIALOG, Font.PLAIN, 13),
                    () -> { }, opened::incrementAndGet);
            JPanel transcript = new JPanel();
            transcript.add(welcome);
            transcript.setSize(520, 500);
            int wideHeight = welcome.getPreferredSize().height;
            transcript.setSize(320, 500);
            assertTrue(welcome.getPreferredSize().height > wideHeight);
            assertNotNull(welcome.connectButton());
            JPanel body = (JPanel) welcome.getComponent(0);
            assertTrue(body.getComponent(body.getComponentCount() - 1) instanceof WelcomeLinkCard);
            assertTrue(findTextPane(welcome).getText().contains("Setup instructions."));
            JButton link = findButton(welcome, "Explore P95 Bench");
            assertNotNull(link);
            link.doClick(0);
            assertEquals(1, opened.get());
        });
    }

    @Test
    void feedbackCardStacksBelowBenchmarkAndOpensItsOwnLink() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AtomicInteger feedback = new AtomicInteger();
            AtomicInteger benchmark = new AtomicInteger();
            WelcomePanel welcome = new WelcomePanel("# Welcome\n\nSetup instructions.",
                    new Font(Font.DIALOG, Font.PLAIN, 13),
                    () -> { }, benchmark::incrementAndGet, feedback::incrementAndGet);
            JPanel transcript = new JPanel();
            transcript.add(welcome);
            transcript.setSize(520, 500);
            int wideHeight = welcome.getPreferredSize().height;
            transcript.setSize(320, 500);
            assertTrue(welcome.getPreferredSize().height > wideHeight);
            JPanel body = (JPanel) welcome.getComponent(0);
            assertTrue(body.getComponent(body.getComponentCount() - 1) instanceof WelcomeLinkCard);
            JButton link = findButton(welcome, "Share feedback");
            assertNotNull(link);
            link.doClick(0);
            assertEquals(1, feedback.get());
            assertEquals(0, benchmark.get());
            assertNotNull(findButton(welcome, "Explore P95 Bench"));
        });
    }

    @Test
    void feedbackCardAloneStillRendersTheWelcomeHeading() {
        WelcomePanel welcome = new WelcomePanel("# Welcome to Feather Wand\n\nAsk anything.",
                new Font(Font.DIALOG, Font.PLAIN, 13), null, null, () -> { });
        JPanel body = (JPanel) welcome.getComponent(0);
        assertTrue(body.getComponent(0) instanceof javax.swing.JLabel);
        assertNotNull(findButton(welcome, "Share feedback"));
    }

    @Test
    void remoteCardsRenderEscapedCopyAndInvokeClickCallback() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            java.util.concurrent.atomic.AtomicReference<WelcomeCardSpec> clicked =
                    new java.util.concurrent.atomic.AtomicReference<>();
            WelcomeCardSpec card = new WelcomeCardSpec(
                    "release_notes", "announcement",
                    "New <script> & release", "Try <b>remote</b> cards.",
                    new WelcomeCardSpec.Action("<html><b>Learn more</b>", "https://jmeter.ai/"), null);
            WelcomePanel welcome = new WelcomePanel("# Welcome\n\nReady.",
                    new Font(Font.DIALOG, Font.PLAIN, 13),
                    null, java.util.List.of(card), clicked::set);
            JButton link = findButton(welcome, card.action().label());
            assertNotNull(link);
            assertNull(link.getClientProperty(javax.swing.plaf.basic.BasicHTML.propertyKey));
            assertNotNull(findLabel(welcome, "<html>New &lt;script&gt; &amp; release</html>"));
            assertNotNull(findLabel(welcome, "<html>Try &lt;b&gt;remote&lt;/b&gt; cards.</html>"));
            link.doClick(0);
            assertEquals(card, clicked.get());
            assertEquals("New &lt;script&gt; &amp; release", WelcomeCardSpec.escapeHtml(card.title()));
        });
    }

    private static javax.swing.JLabel findLabel(java.awt.Container root, String text) {
        for (java.awt.Component child : root.getComponents()) {
            if (child instanceof javax.swing.JLabel label && text.equals(label.getText())) {
                return label;
            }
            if (child instanceof java.awt.Container container) {
                javax.swing.JLabel found = findLabel(container, text);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    @Test
    void connectButtonUsesCompactSpacingAndCaretIsInvisible() {
        WelcomePanel panel = new WelcomePanel(
                "# Welcome\n\nClick **Connect a provider** below to continue.",
                new Font(Font.DIALOG, Font.PLAIN, 13),
                () -> { });
        javax.swing.JPanel body = (javax.swing.JPanel) panel.getComponent(0);
        javax.swing.JTextPane textPane = findTextPane(panel);
        assertEquals(new Color(0, 0, 0, 0), textPane.getCaretColor());
        assertEquals(org.qainsights.jmeter.ai.gui.theme.UiTokens.SPACE_3,
                body.getComponent(1).getPreferredSize().height);
    }

    private static int countLabels(java.awt.Container root) {
        int count = 0;
        for (java.awt.Component component : root.getComponents()) {
            if (component instanceof javax.swing.JLabel) {
                count++;
            }
            if (component instanceof java.awt.Container container) {
                count += countLabels(container);
            }
        }
        return count;
    }

    private static JButton findButton(Container root, String text) {
        for (Component component : root.getComponents()) {
            if (component instanceof JButton button && text.equals(button.getText())) {
                return button;
            }
            if (component instanceof Container container) {
                JButton nested = findButton(container, text);
                if (nested != null) {
                    return nested;
                }
            }
        }
        return null;
    }

    private static javax.swing.JTextPane findTextPane(java.awt.Container root) {
        for (java.awt.Component component : root.getComponents()) {
            if (component instanceof javax.swing.JTextPane textPane) {
                return textPane;
            }
            if (component instanceof java.awt.Container container) {
                javax.swing.JTextPane found = findTextPane(container);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }
}
