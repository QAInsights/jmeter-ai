package org.qainsights.jmeter.ai.gui;

import java.awt.Font;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WelcomeUseCaseGridTest {

    @Test
    void rendersFourDefaultUseCaseCardsAndInvokesCallbackOnClick() {
        AtomicReference<WelcomeUseCaseGrid.UseCase> picked = new AtomicReference<>();
        WelcomeUseCaseGrid grid = new WelcomeUseCaseGrid(new Font(Font.DIALOG, Font.PLAIN, 13), picked::set);

        assertEquals(4, grid.cards().size());
        assertEquals("Build a load test from a URL", grid.cards().get(0).useCase().title());
        assertEquals(javax.accessibility.AccessibleRole.PUSH_BUTTON,
                grid.cards().get(0).getAccessibleContext().getAccessibleRole());
        assertEquals("Record a browser flow", grid.cards().get(1).useCase().title());
        assertEquals("Review my plan", grid.cards().get(2).useCase().title());
        assertEquals("Design a workload", grid.cards().get(3).useCase().title());

        WelcomeUseCaseGrid.UseCaseCard first = grid.cards().get(0);
        first.dispatchEvent(new MouseEvent(first, MouseEvent.MOUSE_CLICKED,
                System.currentTimeMillis(), 0, 5, 5, 1, false, MouseEvent.BUTTON1));

        assertNotNull(picked.get());
        assertEquals("build_url", picked.get().id());

        picked.set(null);
        javax.accessibility.AccessibleAction action = first.getAccessibleContext().getAccessibleAction();
        assertNotNull(action);
        assertEquals(1, action.getAccessibleActionCount());
        assertTrue(action.doAccessibleAction(0));
        assertNotNull(picked.get());
        assertEquals("build_url", picked.get().id());
    }

    @Test
    void welcomePanelShowsUseCaseGridAndFullPromoMainCardsBelow() {
        AtomicReference<WelcomeCardSpec> clicked = new AtomicReference<>();
        WelcomeCardSpec promo = new WelcomeCardSpec(
                "p95_bench", "benchmark", "P95 Bench", "Compare latency",
                new WelcomeCardSpec.Action("Explore P95 Bench", "https://p95.qainsights.com/"), null);
        WelcomePanel panel = new WelcomePanel(
                "# Welcome to Feather Wand\n\nAsk about your test plan.",
                new Font(Font.DIALOG, Font.PLAIN, 13),
                null,
                List.of(promo),
                clicked::set,
                ignored -> { });

        assertNotNull(panel.useCaseGrid());
        assertEquals(4, panel.useCaseGrid().cards().size());
        assertEquals(1, panel.linkCards().size());

        WelcomeLinkCard promoCard = panel.linkCards().get(0);
        java.awt.Container body = (java.awt.Container) panel.getComponent(0);
        int gridIndex = -1;
        int promoIndex = -1;
        for (int i = 0; i < body.getComponentCount(); i++) {
            java.awt.Component c = body.getComponent(i);
            if (c == panel.useCaseGrid()) {
                gridIndex = i;
            } else if (c == promoCard) {
                promoIndex = i;
            }
        }
        assertTrue(gridIndex >= 0, "use-case grid should be mounted in WelcomePanel body");
        assertTrue(promoIndex > gridIndex, "promo WelcomeLinkCard should appear below the use-case grid");

        javax.swing.JButton cta = findButton(promoCard, "Explore P95 Bench");
        assertNotNull(cta);
        cta.doClick();
        assertEquals(promo, clicked.get());
    }

    private static javax.swing.JButton findButton(java.awt.Container root, String text) {
        for (java.awt.Component c : root.getComponents()) {
            if (c instanceof javax.swing.JButton b && text.equals(b.getText())) {
                return b;
            }
            if (c instanceof java.awt.Container child) {
                javax.swing.JButton found = findButton(child, text);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }
}
