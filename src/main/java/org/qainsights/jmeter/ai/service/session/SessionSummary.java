package org.qainsights.jmeter.ai.service.session;

import java.util.Locale;

import org.qainsights.jmeter.ai.service.attach.AttachmentMarkerParser;

/**
 * Lightweight sidebar index entry for a persisted {@link ConversationSession}.
 * Avoids holding attachment payloads or full JSON trees in memory while
 * supporting instant search across title, test plan name, and message text.
 */
public record SessionSummary(
        String id,
        String title,
        boolean customTitle,
        boolean pinned,
        long createdAt,
        long updatedAt,
        String model,
        int turnCount,
        String testPlanKey,
        String testPlanName,
        String searchableText) {

    public SessionSummary {
        id = id == null ? "" : id;
        title = title == null || title.isBlank() ? SessionTitleGenerator.DEFAULT_TITLE : title;
        model = model == null ? "" : model;
        testPlanKey = testPlanKey == null ? "" : testPlanKey;
        testPlanName = testPlanName == null ? "" : testPlanName;
        searchableText = searchableText == null ? "" : searchableText.toLowerCase(Locale.ROOT);
    }

    /** Builds a summary from a full session and its effective last-updated timestamp. */
    public static SessionSummary from(ConversationSession session, long effectiveUpdatedAt) {
        String resolvedTitle = session.effectiveTitle();
        var displayTurns = session.displayTurns();
        StringBuilder search = new StringBuilder();
        search.append(resolvedTitle).append(' ');
        if (!session.testPlanName().isEmpty()) {
            search.append(session.testPlanName()).append(' ');
        }
        for (ConversationSession.Turn turn : displayTurns) {
            String stripped = AttachmentMarkerParser.stripMarkers(turn.text());
            if (!stripped.isBlank()) {
                search.append(stripped).append(' ');
            }
        }
        long updated = effectiveUpdatedAt > 0 ? effectiveUpdatedAt
                : (session.updatedAt() > 0 ? session.updatedAt() : session.createdAt());
        return new SessionSummary(
                session.id(),
                resolvedTitle,
                session.customTitle(),
                session.pinned(),
                session.createdAt(),
                updated,
                session.model(),
                displayTurns.size(),
                session.testPlanKey(),
                session.testPlanName(),
                search.toString().toLowerCase(Locale.ROOT));
    }

    /** True when the summary matches the given case-insensitive search query. */
    public boolean matches(String query) {
        if (query == null || query.isBlank()) {
            return true;
        }
        String needle = query.trim().toLowerCase(Locale.ROOT);
        return searchableText.contains(needle);
    }

    /** True when this session is associated with a specific JMeter test plan. */
    public boolean hasTestPlan() {
        return !testPlanKey.isEmpty();
    }
}
