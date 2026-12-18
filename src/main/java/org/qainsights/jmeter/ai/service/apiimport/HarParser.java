package org.qainsights.jmeter.ai.service.apiimport;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.JsonNode;
import org.qainsights.jmeter.ai.record.RecordingFilters;
import org.qainsights.jmeter.ai.service.apiimport.ImportedRequest.Pair;

import java.io.IOException;
import java.io.InputStream;
import java.io.StringWriter;
import java.net.URI;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** Reads the requests of a HAR (HTTP Archive) recording. */
public final class HarParser {

    private static final List<Pattern> STATIC = RecordingFilters.defaultExcludes().stream()
            .map(HarParser::compile).filter(java.util.Objects::nonNull).toList();
    private static final Pattern STATIC_MIME = Pattern.compile(
            "(?i)^(image/|font/|audio/|video/|text/css|(application|text)/(x-)?javascript|application/font).*");

    private HarParser() {
    }

    /**
     * Copies a HAR document without its response bodies, which are most of a recording's size
     * and are not needed to rebuild the requests.
     */
    public static String slim(InputStream har) throws IOException {
        JsonFactory factory = new JsonFactory();
        StringWriter out = new StringWriter();
        try (JsonParser parser = factory.createParser(har); JsonGenerator generator = factory.createGenerator(out)) {
            Deque<String> path = new ArrayDeque<>();
            JsonToken token;
            while ((token = parser.nextToken()) != null) {
                if (token == JsonToken.FIELD_NAME) {
                    String name = parser.currentName();
                    if ("text".equals(name) && "content".equals(path.peek())) {
                        parser.nextToken();
                        parser.skipChildren();
                        continue;
                    }
                    generator.copyCurrentEvent(parser);
                    JsonToken value = parser.nextToken();
                    generator.copyCurrentEvent(parser);
                    if (value == JsonToken.START_OBJECT || value == JsonToken.START_ARRAY) {
                        path.push(name);
                    }
                    continue;
                }
                generator.copyCurrentEvent(parser);
                if (token == JsonToken.START_OBJECT || token == JsonToken.START_ARRAY) {
                    path.push("");
                } else if (token == JsonToken.END_OBJECT || token == JsonToken.END_ARRAY) {
                    path.poll();
                }
            }
        }
        return out.toString();
    }

    /**
     * Rewrites recorded text so JMeter sends it as is instead of evaluating {@code ${...}}
     * in it when the plan runs. The dollar sign is written as {@code ${__char(36)}} because
     * JMeter only honours backslash escapes in values that hold a real function.
     */
    static String literal(String recorded) {
        return recorded.contains("${") ? recorded.replace("\\", "\\\\").replace("${", "${__char(36)}{") : recorded;
    }

    static boolean looksLikeHar(JsonNode root) {
        return root != null && root.path("log").path("entries").isArray();
    }

    static ApiSource parse(JsonNode root) {
        JsonNode log = root.path("log");
        List<ImportedRequest> requests = new ArrayList<>();
        Set<String> origins = new LinkedHashSet<>();
        Set<String> variables = new LinkedHashSet<>();
        int skipped = 0;
        boolean cookies = false;
        int entryNumber = 0;
        for (JsonNode entry : log.path("entries")) {
            entryNumber++;
            JsonNode request = entry.path("request");
            String url = request.path("url").asText("");
            URI uri = uri(url);
            if (uri == null || uri.getHost() == null || !uri.getScheme().toLowerCase(Locale.ROOT).startsWith("http")) {
                skipped++;
                continue;
            }
            String mime = entry.path("response").path("content").path("mimeType").asText("");
            if (isStatic(url, mime)) {
                skipped++;
                continue;
            }
            String method = request.path("method").asText("GET").toUpperCase(Locale.ROOT);
            List<Pair> headers = new ArrayList<>();
            for (JsonNode header : request.path("headers")) {
                String name = header.path("name").asText("");
                if ("cookie".equalsIgnoreCase(name)) {
                    cookies = true;
                }
                if (SensitiveHeaders.dropped(name)) {
                    continue;
                }
                if (SensitiveHeaders.secret(name)) {
                    String variable = SensitiveHeaders.variableFor(name);
                    variables.add(variable);
                    headers.add(new Pair(name, "${" + variable + "}"));
                } else {
                    headers.add(new Pair(name, literal(header.path("value").asText(""))));
                }
            }
            List<Pair> query = pairs(request.path("queryString"));
            if (query.isEmpty() && uri.getRawQuery() != null) {
                query = splitQuery(uri.getRawQuery());
            }
            JsonNode post = request.path("postData");
            List<Pair> form = List.of();
            String body = null;
            if (post.isObject()) {
                String postMime = post.path("mimeType").asText("");
                if (postMime.toLowerCase(Locale.ROOT).startsWith("application/x-www-form-urlencoded")
                        && post.path("params").size() > 0) {
                    form = pairs(post.path("params"));
                } else if (post.hasNonNull("text")) {
                    body = literal(post.path("text").asText());
                    if (!postMime.isBlank()
                            && headers.stream().noneMatch(h -> "content-type".equalsIgnoreCase(h.name()))) {
                        headers.add(new Pair("Content-Type", literal(postMime)));
                    }
                }
            }
            String path = literal(uri.getRawPath() == null || uri.getRawPath().isEmpty() ? "/" : uri.getRawPath());
            int status = entry.path("response").path("status").asInt(0);
            String note = (status > 0 ? String.valueOf(status) : "-")
                    + (mime.isBlank() ? "" : " " + mime.split(";")[0].trim());
            ImportedRequest imported = new ImportedRequest(requests.size() + 1, String.valueOf(entryNumber),
                    method + " " + path, method, uri.getScheme().toLowerCase(Locale.ROOT), uri.getHost(),
                    uri.getPort(), path, query, headers, form, body, note);
            origins.add(imported.origin());
            requests.add(imported);
        }
        List<String> auth = new ArrayList<>();
        if (cookies) {
            auth.add("cookies (recorded Cookie headers are dropped; an HTTP Cookie Manager is added instead)");
        }
        for (String variable : variables) {
            auth.add("credential header replaced by ${" + variable + "}");
        }
        String title = log.path("pages").path(0).path("title").asText("");
        return new ApiSource(ApiSource.Kind.HAR, title, log.path("version").asText(""), List.copyOf(origins),
                auth, requests, skipped, variables);
    }

    static boolean isStatic(String url, String mime) {
        if (mime != null && STATIC_MIME.matcher(mime.trim()).matches()) {
            return true;
        }
        String withoutScheme = url.replaceFirst("(?i)^https?://", "");
        for (Pattern pattern : STATIC) {
            if (pattern.matcher(url).matches() || pattern.matcher(withoutScheme).matches()) {
                return true;
            }
        }
        return false;
    }

    private static List<Pair> pairs(JsonNode array) {
        List<Pair> pairs = new ArrayList<>();
        for (JsonNode item : array) {
            pairs.add(new Pair(literal(item.path("name").asText("")), literal(item.path("value").asText(""))));
        }
        return pairs;
    }

    private static List<Pair> splitQuery(String rawQuery) {
        List<Pair> pairs = new ArrayList<>();
        for (String part : rawQuery.split("&")) {
            if (part.isEmpty()) {
                continue;
            }
            int equals = part.indexOf('=');
            pairs.add(equals < 0 ? new Pair(decode(part), "")
                    : new Pair(decode(part.substring(0, equals)), decode(part.substring(equals + 1))));
        }
        return pairs;
    }

    private static String decode(String value) {
        try {
            return java.net.URLDecoder.decode(value, java.nio.charset.StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return value;
        }
    }

    private static URI uri(String url) {
        try {
            URI uri = new URI(url);
            return uri.getScheme() == null ? null : uri;
        } catch (java.net.URISyntaxException e) {
            try {
                java.net.URL parsed = new java.net.URL(url);
                return new URI(parsed.getProtocol(), null, parsed.getHost(), parsed.getPort(), parsed.getPath(),
                        null, null);
            } catch (java.net.MalformedURLException | java.net.URISyntaxException ignored) {
                return null;
            }
        }
    }

    private static Pattern compile(String regex) {
        try {
            return Pattern.compile(regex);
        } catch (java.util.regex.PatternSyntaxException e) {
            return null;
        }
    }
}
