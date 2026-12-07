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
    }

    @Test
    void welcomePanelShowsUseCaseGridAndDemotesPromosToSlimFooter() {
        WelcomeCardSpec promo = new WelcomeCardSpec(
                "p95_bench", "benchmark", "P95 Bench", "Compare latency",
                new WelcomeCardSpec.Action("Explore P95 Bench", "https://p95.qainsights.com/"), null);
        WelcomePanel panel = new WelcomePanel(
                "# Welcome to Feather Wand\n\nAsk about your test plan.",
                new Font(Font.DIALOG, Font.PLAIN, 13),
                null,
                List.of(promo),
                ignored -> { },
                ignored -> { });

        assertNotNull(panel.useCaseGrid());
        assertEquals(4, panel.useCaseGrid().cards().size());
        assertNotNull(panel.promoFooter());
        assertEquals(1, panel.promoFooter().getComponentCount());
        javax.swing.JButton promoBtn = (javax.swing.JButton) panel.promoFooter().getComponent(0);
        assertTrue(promoBtn.getToolTipText().startsWith("<html>"));
    }
}
