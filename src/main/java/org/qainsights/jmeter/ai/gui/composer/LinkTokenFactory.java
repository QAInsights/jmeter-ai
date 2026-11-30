package org.qainsights.jmeter.ai.gui.composer;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Detects GitHub and GitLab URLs in composer text and derives concise labels
 * for their inline pills. Parsing is deliberately local and deterministic;
 * the original URL is always retained as the model-facing payload.
 */
public final class LinkTokenFactory {

    private static final Pattern LINK_PATTERN = Pattern.compile(
            "(?i)(?<![A-Za-z0-9@])(?:https?://)?(?:www\\.)?(?:github|gitlab)\\.com"
                    + "(?=$|\\s|/|[^\\p{L}\\p{N}_])(?:/\\S*)?");

    private LinkTokenFactory() {
    }

    public record LinkMatch(
            int start,
            int end,
            int rawEnd,
            String url,
            String trailing,
            ComposerToken token) {
    }

    public static List<LinkMatch> find(String text, boolean includeEndToken) {
        List<LinkMatch> matches = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            return matches;
        }
        Matcher matcher = LINK_PATTERN.matcher(text);
        while (matcher.find()) {
            int start = matcher.start();
            int rawEnd = matcher.end();
            int end = rawEnd;
            while (end > start && shouldStripTrailingPunctuation(text, start, end)) {
                end--;
            }
            if (end <= start) {
                continue;
            }
            boolean terminated = rawEnd < text.length();
            if (!terminated && !includeEndToken) {
                continue;
            }
            String url = text.substring(start, end);
            String trailing = text.substring(end, rawEnd);
            ComposerToken token = tokenFor(url);
            if (token != null) {
                matches.add(new LinkMatch(start, end, rawEnd, url, trailing, token));
            }
        }
        return matches;
    }

    static boolean isTrailingPunctuation(char c) {
        return c == '.' || c == ',' || c == ';' || c == ':' || c == '!' || c == '?'
                || c == ')' || c == ']' || c == '}' || c == '\'' || c == '"';
    }

    private static boolean shouldStripTrailingPunctuation(String text, int start, int end) {
        char trailing = text.charAt(end - 1);
        if (!isTrailingPunctuation(trailing)) {
            return false;
        }
        char opening = switch (trailing) {
            case ')' -> '(';
            case ']' -> '[';
            case '}' -> '{';
            default -> '\0';
        };
        if (opening == '\0') {
            return true;
        }
        int opens = 0;
        int closes = 0;
        for (int i = start; i < end; i++) {
            if (text.charAt(i) == opening) {
                opens++;
            } else if (text.charAt(i) == trailing) {
                closes++;
            }
        }
        return closes > opens;
    }

    static ComposerToken tokenFor(String url) {
        ParsedLink parsed = parse(url);
        if (parsed == null) {
            return null;
        }
        return ComposerToken.link(url, labelFor(parsed), parsed.provider(), tooltipFor(parsed, url));
    }

    /** Ensures bare links like {@code github.com/...} have an https scheme for display and browsing. */
    public static String normalizeUrl(String url) {
        if (url == null || url.isBlank()) {
            return "";
        }
        if (!url.regionMatches(true, 0, "http", 0, 4)) {
            return "https://" + url;
        }
        int schemeEnd = url.indexOf("://");
        if (schemeEnd > 0) {
            String scheme = url.substring(0, schemeEnd).toLowerCase(Locale.ROOT);
            return scheme + url.substring(schemeEnd);
        }
        return url;
    }

    private static ParsedLink parse(String url) {
        try {
            String normalized = normalizeUrl(url);
            URI uri = new URI(normalized);
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
            String provider;
            if (host.endsWith("github.com")) {
                provider = "GitHub";
            } else if (host.endsWith("gitlab.com")) {
                provider = "GitLab";
            } else {
                return null;
            }
            String path = uri.getRawPath() == null ? "" : uri.getRawPath();
            String[] parts = path.substring(path.startsWith("/") ? 1 : 0).split("/");
            return new ParsedLink(provider, parts);
        } catch (Exception e) {
            return null;
        }
    }

    private static String tooltipFor(ParsedLink link, String url) {
        return summaryFor(link) + "\n" + normalizeUrl(url) + "\nClick to open in browser";
    }

    private static String summaryFor(ParsedLink link) {
        String[] parts = link.parts();
        if (parts.length == 0 || parts[0].isBlank()) {
            return link.provider();
        }
        if ("GitHub".equals(link.provider())) {
            return gitHubSummary(parts);
        }
        return gitLabSummary(parts);
    }

    private static String gitHubSummary(String[] parts) {
        String owner = parts[0];
        if (parts.length == 1) {
            return "GitHub Profile · " + owner;
        }
        String repoPath = owner + "/" + stripGitSuffix(parts[1]);
        if (parts.length >= 4 && "issues".equals(parts[2])) {
            return "GitHub Issue · " + repoPath + " #" + parts[3];
        }
        if (parts.length >= 4 && "pull".equals(parts[2])) {
            return "GitHub Pull Request · " + repoPath + " #" + parts[3];
        }
        if (parts.length >= 4 && "commit".equals(parts[2])) {
            return "GitHub Commit · " + repoPath;
        }
        if (parts.length >= 3 && ("blob".equals(parts[2]) || "tree".equals(parts[2]))) {
            return "GitHub Code · " + repoPath;
        }
        return "GitHub Repository · " + repoPath;
    }

    private static String gitLabSummary(String[] parts) {
        int dash = java.util.Arrays.asList(parts).indexOf("-");
        if (dash > 1 && parts.length > dash + 2) {
            String projectPath = joinPath(parts, dash);
            if ("merge_requests".equals(parts[dash + 1])) {
                return "GitLab Merge Request · " + projectPath + " !" + parts[dash + 2];
            }
            if ("issues".equals(parts[dash + 1])) {
                return "GitLab Issue · " + projectPath + " #" + parts[dash + 2];
            }
        }
        if (parts.length == 1) {
            return "GitLab Group · " + parts[0];
        }
        if (dash < 0) {
            for (int i = 2; i + 1 < parts.length; i++) {
                if (("issues".equals(parts[i]) || "merge_requests".equals(parts[i])) && isNumeric(parts[i + 1])) {
                    String projectPath = joinPath(parts, i);
                    return "issues".equals(parts[i])
                            ? "GitLab Issue · " + projectPath + " #" + parts[i + 1]
                            : "GitLab Merge Request · " + projectPath + " !" + parts[i + 1];
                }
            }
        }
        int end = dash > 0 ? dash : parts.length;
        return "GitLab Project · " + joinPath(parts, end);
    }

    private static String joinPath(String[] parts, int endExclusive) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < endExclusive; i++) {
            if (i > 0) {
                sb.append('/');
            }
            String segment = i == endExclusive - 1 ? stripGitSuffix(parts[i]) : parts[i];
            sb.append(segment);
        }
        return sb.toString();
    }

    private static String labelFor(ParsedLink link) {
        String[] parts = link.parts();
        if (parts.length == 0 || parts[0].isBlank()) {
            return link.provider().toLowerCase(Locale.ROOT) + ".com";
        }
        String owner = parts[0];
        String repo = parts.length > 1 ? stripGitSuffix(parts[1]) : owner;

        if ("GitHub".equals(link.provider())) {
            if (parts.length >= 4 && ("issues".equals(parts[2]) || "pull".equals(parts[2]))) {
                return repo + " #" + parts[3];
            }
        } else {
            int dash = java.util.Arrays.asList(parts).indexOf("-");
            if (dash > 1 && parts.length > dash + 2) {
                String project = stripGitSuffix(parts[dash - 1]);
                if ("merge_requests".equals(parts[dash + 1])) {
                    return project + " !" + parts[dash + 2];
                }
                if ("issues".equals(parts[dash + 1])) {
                    return project + " #" + parts[dash + 2];
                }
            }
        }
        if (!"GitHub".equals(link.provider()) && java.util.Arrays.asList(parts).indexOf("-") < 0) {
            for (int i = 2; i + 1 < parts.length; i++) {
                if ("issues".equals(parts[i]) || "merge_requests".equals(parts[i])) {
                    String project = stripGitSuffix(parts[i - 1]);
                    if (isNumeric(parts[i + 1])) {
                        return project + ("issues".equals(parts[i]) ? " #" : " !") + parts[i + 1];
                    }
                    return owner + "/" + project;
                }
            }
            if (parts.length > 2) {
                return owner + "/" + stripGitSuffix(parts[parts.length - 1]);
            }
        }
        return parts.length > 1 ? owner + "/" + repo : owner;
    }

    private static boolean isNumeric(String value) {
        return value != null && value.chars().allMatch(Character::isDigit);
    }

    private static String stripGitSuffix(String repo) {
        return repo != null && repo.endsWith(".git") ? repo.substring(0, repo.length() - 4) : repo;
    }

    private record ParsedLink(String provider, String[] parts) {
    }
}
