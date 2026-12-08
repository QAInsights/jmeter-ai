package org.qainsights.jmeter.ai.gui;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.qainsights.jmeter.ai.service.session.SessionSummary;

/**
 * Pure, headless-testable grouping and filtering logic for the Sessions sidebar.
 * <p>
 * Ordering rules:
 * <ol>
 *   <li>Pinned sessions appear first in a dedicated {@code Pinned} group.</li>
 *   <li>Unpinned sessions are grouped by JMeter test plan:
 *       <ul>
 *         <li>The currently open test plan group appears first (marked {@code currentPlan = true}).</li>
 *         <li>Other test plan groups follow, ordered by their most recent session's {@code updatedAt} descending.</li>
 *         <li>Sessions without a test plan appear last in the {@code General} group.</li>
 *       </ul>
 *   </li>
 *   <li>Within each group, sessions are sorted by {@code updatedAt} descending, then {@code id} descending.</li>
 * </ol>
 */
final class SessionGrouper {

    static final String PINNED_GROUP_KEY = "__pinned__";
    static final String GENERAL_GROUP_KEY = "__general__";
    static final String PINNED_LABEL = "Pinned";
    static final String GENERAL_LABEL = "General";

    private static final Comparator<SessionSummary> RECENCY_ORDER = Comparator
            .comparingLong(SessionSummary::updatedAt).reversed()
            .thenComparing(Comparator.comparing(SessionSummary::id).reversed());

    record SessionGroup(
            String key,
            String label,
            String tooltip,
            boolean pinnedGroup,
            boolean currentPlan,
            List<SessionSummary> sessions) {
    }

    private SessionGrouper() {
    }

    static List<SessionGroup> group(
            List<SessionSummary> allSessions,
            String query,
            String currentTestPlanKey,
            boolean currentPlanOnly) {
        return group(allSessions, query, currentTestPlanKey, currentPlanOnly, false);
    }

    static List<SessionGroup> group(
            List<SessionSummary> allSessions,
            String query,
            String currentTestPlanKey,
            boolean currentPlanOnly,
            boolean archivedOnly) {
        if (allSessions == null || allSessions.isEmpty()) {
            return List.of();
        }
        String normalizedCurrent = currentTestPlanKey == null ? "" : currentTestPlanKey.trim();
        boolean filterToCurrent = currentPlanOnly && !normalizedCurrent.isEmpty();

        List<SessionSummary> pinned = new ArrayList<>();
        Map<String, List<SessionSummary>> byPlan = new LinkedHashMap<>();
        List<SessionSummary> general = new ArrayList<>();

        for (SessionSummary summary : allSessions) {
            if (summary.archived() != archivedOnly) {
                continue;
            }
            if (!summary.matches(query)) {
                continue;
            }
            if (filterToCurrent && !normalizedCurrent.equals(summary.testPlanKey())) {
                continue;
            }
            if (!archivedOnly && summary.pinned()) {
                pinned.add(summary);
            } else if (summary.hasTestPlan()) {
                byPlan.computeIfAbsent(summary.testPlanKey(), k -> new ArrayList<>()).add(summary);
            } else {
                general.add(summary);
            }
        }

        List<SessionGroup> groups = new ArrayList<>();
        if (!pinned.isEmpty()) {
            pinned.sort(RECENCY_ORDER);
            groups.add(new SessionGroup(PINNED_GROUP_KEY, PINNED_LABEL, null,
                    true, false, List.copyOf(pinned)));
        }

        List<Map.Entry<String, List<SessionSummary>>> planEntries = new ArrayList<>(byPlan.entrySet());
        for (Map.Entry<String, List<SessionSummary>> entry : planEntries) {
            entry.getValue().sort(RECENCY_ORDER);
        }
        planEntries.sort((a, b) -> {
            boolean aCurrent = !normalizedCurrent.isEmpty() && normalizedCurrent.equals(a.getKey());
            boolean bCurrent = !normalizedCurrent.isEmpty() && normalizedCurrent.equals(b.getKey());
            if (aCurrent != bCurrent) {
                return aCurrent ? -1 : 1;
            }
            long aLatest = a.getValue().get(0).updatedAt();
            long bLatest = b.getValue().get(0).updatedAt();
            int byTime = Long.compare(bLatest, aLatest);
            return byTime != 0 ? byTime : a.getKey().compareTo(b.getKey());
        });

        for (Map.Entry<String, List<SessionSummary>> entry : planEntries) {
            String planKey = entry.getKey();
            List<SessionSummary> list = entry.getValue();
            String label = list.get(0).testPlanName();
            if (label.isEmpty()) {
                label = planKey;
            }
            String tooltip = planKey.startsWith("unsaved:") ? label + " (unsaved)" : planKey;
            boolean isCurrent = !normalizedCurrent.isEmpty() && normalizedCurrent.equals(planKey);
            groups.add(new SessionGroup(planKey, label, tooltip, false, isCurrent, List.copyOf(list)));
        }

        if (!general.isEmpty()) {
            general.sort(RECENCY_ORDER);
            groups.add(new SessionGroup(GENERAL_GROUP_KEY, GENERAL_LABEL,
                    "Chats without an associated test plan", false, false, List.copyOf(general)));
        }

        return List.copyOf(groups);
    }
}
