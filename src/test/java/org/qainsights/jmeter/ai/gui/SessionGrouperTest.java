package org.qainsights.jmeter.ai.gui;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.service.session.SessionSummary;

import static org.junit.jupiter.api.Assertions.*;

class SessionGrouperTest {

    private static SessionSummary summary(String id, String title, boolean pinned,
            long updatedAt, String planKey, String planName, String body) {
        String searchable = (title + " " + planName + " " + body).toLowerCase(java.util.Locale.ROOT);
        return new SessionSummary(id, title, false, pinned, updatedAt - 10, updatedAt,
                "openai:gpt-5.1", 2, planKey, planName, searchable);
    }

    @Test
    void ordersPinnedThenCurrentPlanThenOtherPlansByRecencyThenGeneral() {
        List<SessionSummary> all = List.of(
                summary("g1", "General chat", false, 900, "", "", "hello"),
                summary("p1", "Pinned old", true, 100, "/plans/other.jmx", "other.jmx", "pin"),
                summary("o1", "Other newer", false, 800, "/plans/other.jmx", "other.jmx", "other"),
                summary("a1", "Older plan", false, 400, "/plans/auth.jmx", "auth.jmx", "auth"),
                summary("c1", "Current plan chat", false, 500, "/plans/checkout.jmx", "checkout.jmx", "checkout"),
                summary("c2", "Current plan newer", false, 600, "/plans/checkout.jmx", "checkout.jmx", "checkout"));

        List<SessionGrouper.SessionGroup> groups = SessionGrouper.group(
                all, "", "/plans/checkout.jmx", false);

        assertEquals(List.of("Pinned", "checkout.jmx", "other.jmx", "auth.jmx", "General"),
                groups.stream().map(SessionGrouper.SessionGroup::label).toList());
        assertTrue(groups.get(0).pinnedGroup());
        assertTrue(groups.get(1).currentPlan());
        assertEquals(List.of("c2", "c1"),
                groups.get(1).sessions().stream().map(SessionSummary::id).toList());
    }

    @Test
    void filtersBySearchQueryAcrossTitlePlanAndBody() {
        List<SessionSummary> all = List.of(
                summary("s1", "Auth token fix", false, 200, "/a.jmx", "auth.jmx", "extract bearer"),
                summary("s2", "Load profile", false, 300, "/b.jmx", "shop.jmx", "ramp up 500 users"));

        var byBody = SessionGrouper.group(all, "bearer", "", false);
        assertEquals(1, byBody.size());
        assertEquals("s1", byBody.get(0).sessions().get(0).id());

        var byPlan = SessionGrouper.group(all, "shop.jmx", "", false);
        assertEquals(1, byPlan.size());
        assertEquals("s2", byPlan.get(0).sessions().get(0).id());
    }

    @Test
    void currentPlanOnlyFiltersToActiveTestPlan() {
        List<SessionSummary> all = List.of(
                summary("p1", "Pinned in current", true, 100, "/plans/checkout.jmx", "checkout.jmx", "a"),
                summary("p2", "Pinned elsewhere", true, 200, "/plans/other.jmx", "other.jmx", "b"),
                summary("c1", "Unpinned current", false, 300, "/plans/checkout.jmx", "checkout.jmx", "c"),
                summary("g1", "General", false, 400, "", "", "d"));

        var groups = SessionGrouper.group(all, "", "/plans/checkout.jmx", true);
        assertEquals(List.of("Pinned", "checkout.jmx"),
                groups.stream().map(SessionGrouper.SessionGroup::label).toList());
        assertEquals(List.of("p1"), groups.get(0).sessions().stream().map(SessionSummary::id).toList());
        assertEquals(List.of("c1"), groups.get(1).sessions().stream().map(SessionSummary::id).toList());
    }
}
