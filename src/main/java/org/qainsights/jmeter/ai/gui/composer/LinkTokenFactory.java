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
            while (end > start && isTrailingPunctuation(text.charAt(end - 1))) {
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

    static ComposerToken tokenFor(String url) {
        ParsedLink parsed = parse(url);
        if (parsed == null) {
            return null;
        }
        return ComposerToken.link(url, labelFor(parsed), parsed.provider());
    }

    private static ParsedLink parse(String url) {
        try {
            String normalized = url.regionMatches(true, 0, "http", 0, 4)
                    ? url
                    : "https://" + url;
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
        return parts.length > 1 ? owner + "/" + repo : owner;
    }

    private static String stripGitSuffix(String repo) {
        return repo != null && repo.endsWith(".git") ? repo.substring(0, repo.length() - 4) : repo;
    }

    private record ParsedLink(String provider, String[] parts) {
    }
}
