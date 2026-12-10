package org.qainsights.jmeter.ai.service.session;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.qainsights.jmeter.ai.service.attach.AttachmentMarkerParser;

/**
 * Lightweight sidebar index entry for a persisted {@link ConversationSession}.
 * Avoids holding attachment payloads or full JSON trees in memory while
 * supporting instant search across title, test plan name, workflow tags, and
 * message text.
 */
public record SessionSummary(
        String id,
        String title,
        boolean customTitle,
        boolean pinned,
        boolean archived,
        long createdAt,
        long updatedAt,
        long deletedAt,
        String model,
        int turnCount,
        String testPlanKey,
        String testPlanName,
        List<String> tags,
        String searchableText) {

    public SessionSummary {
        id = id == null ? "" : id;
        title = title == null || title.isBlank() ? SessionTitleGenerator.DEFAULT_TITLE : title;
        model = model == null ? "" : model;
        testPlanKey = testPlanKey == null ? "" : testPlanKey;
        testPlanName = testPlanName == null ? "" : testPlanName;
        tags = tags == null ? List.of() : List.copyOf(tags);
        searchableText = searchableText == null ? "" : searchableText.toLowerCase(Locale.ROOT);
    }

    /** Convenience constructor for active (non-archived, non-deleted) summaries without explicit tags. */
    public SessionSummary(
            String id, String title, boolean customTitle, boolean pinned,
            long createdAt, long updatedAt, String model, int turnCount,
            String testPlanKey, String testPlanName, String searchableText) {
        this(id, title, customTitle, pinned, false, createdAt, updatedAt, 0L,
                model, turnCount, testPlanKey, testPlanName, List.of(), searchableText);
    }

    /** Builds a summary from a full session and its effective last-updated timestamp. */
    public static SessionSummary from(ConversationSession session, long effectiveUpdatedAt) {
        String resolvedTitle = session.effectiveTitle();
        var displayTurns = session.displayTurns();
        List<String> attachmentNames = session.attachments().stream()
                .map(ConversationSession.AttachmentSnapshot::fileName)
                .toList();
        List<String> derivedTags = deriveWorkflowTags(displayTurns, attachmentNames);
        StringBuilder search = new StringBuilder();
        search.append(resolvedTitle).append(' ');
        if (!session.testPlanName().isEmpty()) {
            search.append(session.testPlanName()).append(' ');
        }
        for (String tag : derivedTags) {
            search.append(tag).append(' ');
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
                session.archived(),
                session.createdAt(),
                updated,
                0L,
                session.model(),
                displayTurns.size(),
                session.testPlanKey(),
                session.testPlanName(),
                derivedTags,
                search.toString());
    }

    private static final java.util.regex.Pattern CMD_FIX = commandPattern("fix");
    private static final java.util.regex.Pattern CMD_LOAD =
            java.util.regex.Pattern.compile("(?<![\\w@])@load(?![\\w-])|^\\s*/load(?=\\s|$)");
    private static final java.util.regex.Pattern CMD_SLA = commandPattern("sla");
    private static final java.util.regex.Pattern CMD_CORRELATE = commandPattern("correlate");
    private static final java.util.regex.Pattern CMD_LINT = commandPattern("lint");

    private static java.util.regex.Pattern commandPattern(String cmd) {
        return java.util.regex.Pattern.compile("(?<![\\w@])@" + cmd + "(?![\\w-])");
    }

    /**
     * Derives up to 3 JMeter-native workflow badges ({@code Fix}, {@code Load},
     * {@code SLA}, {@code Correlate}, {@code Lint}, {@code JTL}) from session
     * turns and attachment filenames.
     */
    public static List<String> deriveWorkflowTags(
            List<ConversationSession.Turn> turns, List<String> attachmentFileNames) {
        Set<String> tags = new LinkedHashSet<>();
        if (attachmentFileNames != null) {
            for (String fileName : attachmentFileNames) {
                if (fileName == null) {
                    continue;
                }
                String lower = fileName.toLowerCase(Locale.ROOT);
                if (lower.endsWith(".jtl") || lower.endsWith(".csv")) {
                    tags.add("JTL");
                }
            }
        }
        if (turns != null) {
            for (ConversationSession.Turn turn : turns) {
                String text = turn.text();
                if (text == null || text.isBlank()) {
                    continue;
                }
                String lower = text.toLowerCase(Locale.ROOT);
                if (CMD_FIX.matcher(lower).find() || lower.contains("fix report")) {
                    tags.add("Fix");
                }
                if (CMD_LOAD.matcher(lower).find() || lower.contains("workload designer")) {
                    tags.add("Load");
                }
                if (CMD_SLA.matcher(lower).find()) {
                    tags.add("SLA");
                }
                if (CMD_CORRELATE.matcher(lower).find() || lower.contains("correlation studio")
                        || lower.contains("json extractor") || lower.contains("regex extractor")) {
                    tags.add("Correlate");
                }
                if (CMD_LINT.matcher(lower).find()) {
                    tags.add("Lint");
                }
            }
        }
        List<String> result = new ArrayList<>(tags);
        return result.size() > 3 ? List.copyOf(result.subList(0, 3)) : List.copyOf(result);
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

    /** True when this summary represents a soft-deleted session in Trash. */
    public boolean isTrashed() {
        return deletedAt > 0L;
    }
}
