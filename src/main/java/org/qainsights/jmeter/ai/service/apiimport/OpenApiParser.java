package org.qainsights.jmeter.ai.service.apiimport;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.qainsights.jmeter.ai.service.apiimport.ImportedRequest.Pair;

import java.net.URI;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Reads the operations of an OpenAPI 3 or Swagger 2 document. */
final class OpenApiParser {

    private static final List<String> METHODS = List.of("get", "post", "put", "patch", "delete", "head", "options");
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final int MAX_SCHEMA_DEPTH = 6;

    private final JsonNode root;
    private final boolean swagger2;
    /** OpenAPI 3.1 and later read keywords beside a {@code $ref}; 3.0 and Swagger 2 ignore them. */
    private final boolean refSiblings;
    private final Set<String> variables = new LinkedHashSet<>();

    private OpenApiParser(JsonNode root) {
        this.root = root;
        this.swagger2 = root.hasNonNull("swagger");
        this.refSiblings = !swagger2 && !root.path("openapi").asText("").startsWith("3.0");
    }

    static boolean looksLikeSpec(JsonNode root) {
        return root != null && root.isObject() && (root.hasNonNull("openapi") || root.hasNonNull("swagger"))
                && root.path("paths").isObject();
    }

    static ApiSource parse(JsonNode root) {
        return new OpenApiParser(root).parse();
    }

    private ApiSource parse() {
        List<String> servers = servers();
        String rootServer = servers.isEmpty() ? (swagger2 ? root.path("basePath").asText("") : "")
                : servers.get(0);
        Map<String, JsonNode> schemes = securitySchemes();
        List<ImportedRequest> requests = new ArrayList<>();
        Iterator<Map.Entry<String, JsonNode>> paths = root.path("paths").fields();
        while (paths.hasNext()) {
            Map.Entry<String, JsonNode> pathEntry = paths.next();
            JsonNode pathItem = resolve(pathEntry.getValue());
            for (String method : METHODS) {
                JsonNode operation = pathItem.path(method);
                if (!operation.isObject()) {
                    continue;
                }
                String server = rootServer;
                for (JsonNode holder : List.of(operation, pathItem)) {
                    List<String> own = swagger2 ? List.<String>of() : servers(holder);
                    if (!own.isEmpty()) {
                        server = own.get(0);
                        break;
                    }
                }
                URI base = uri(server);
                requests.add(operation(requests.size() + 1, method.toUpperCase(Locale.ROOT), pathEntry.getKey(),
                        pathItem, operation, base, basePath(base, server), schemes));
            }
        }
        List<String> auth = new ArrayList<>();
        schemes.forEach((name, scheme) -> auth.add(name + " (" + describe(scheme) + ")"));
        String version = swagger2 ? root.path("swagger").asText() : root.path("openapi").asText();
        return new ApiSource(ApiSource.Kind.OPENAPI, root.path("info").path("title").asText(""), version, servers,
                auth, requests, 0, variables);
    }

    private ImportedRequest operation(int number, String method, String rawPath, JsonNode pathItem,
                                      JsonNode operation, URI base, String basePath,
                                      Map<String, JsonNode> schemes) {
        Map<String, JsonNode> parameters = new LinkedHashMap<>();
        for (JsonNode source : List.of(pathItem.path("parameters"), operation.path("parameters"))) {
            for (JsonNode raw : source) {
                JsonNode parameter = resolve(raw);
                parameters.put(parameter.path("in").asText() + ":" + parameter.path("name").asText(), parameter);
            }
        }
        List<Pair> query = new ArrayList<>();
        List<Pair> headers = new ArrayList<>();
        List<Pair> form = new ArrayList<>();
        String body = null;
        String contentType = null;
        String bodyNote = "";
        for (JsonNode parameter : parameters.values()) {
            String name = parameter.path("name").asText("");
            switch (parameter.path("in").asText("")) {
                case "query" -> addParameter(query, parameter, true);
                case "header" -> addParameter(headers, parameter, false);
                case "formData" -> form.add(new Pair(name, text(parameterValue(parameter))));
                case "body" -> {
                    body = json(example(parameter.path("schema"), parameter, 0));
                    bodyNote = "body: " + shape(parameter.path("schema"));
                }
                default -> { }
            }
        }
        if (swagger2) {
            JsonNode consumes = operation.path("consumes").isArray() ? operation.path("consumes")
                    : root.path("consumes");
            if (body != null) {
                contentType = preferred(consumes, "application/json");
            } else if (!form.isEmpty()) {
                bodyNote = "form: " + names(form);
            }
        } else {
            JsonNode content = resolve(operation.path("requestBody")).path("content");
            String type = preferredContent(content);
            if (type != null) {
                JsonNode media = content.path(type);
                JsonNode schema = media.path("schema");
                if (type.startsWith("application/x-www-form-urlencoded") || type.startsWith("multipart/form-data")) {
                    JsonNode value = example(schema, media, 0);
                    Iterator<Map.Entry<String, JsonNode>> fields = value.fields();
                    while (fields.hasNext()) {
                        Map.Entry<String, JsonNode> field = fields.next();
                        form.add(new Pair(field.getKey(), text(field.getValue())));
                    }
                    bodyNote = "form: " + names(form);
                } else {
                    JsonNode value = example(schema, media, 0);
                    body = type.contains("json") ? json(value) : text(value);
                    contentType = type;
                    bodyNote = "body: " + shape(schema);
                }
            }
        }
        if (contentType != null && headers.stream().noneMatch(h -> "content-type".equalsIgnoreCase(h.name()))) {
            headers.add(new Pair("Content-Type", contentType));
        }
        applySecurity(operation, schemes, headers, query);

        String path = (basePath + (rawPath.startsWith("/") ? rawPath : "/" + rawPath))
                .replaceAll("\\{([^}/]+)}", "\\${$1}");
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("\\{([^}/]+)}").matcher(rawPath);
        while (matcher.find()) {
            variables.add(matcher.group(1));
        }
        String operationId = operation.path("operationId").asText("");
        String id = operationId.isBlank() ? method + " " + rawPath : operationId;
        String summary = operation.path("summary").asText("");
        String name = !summary.isBlank() ? summary : !operationId.isBlank() ? operationId : method + " " + rawPath;
        String note = (query.isEmpty() ? "" : "query: " + names(query))
                + (!query.isEmpty() && !bodyNote.isEmpty() ? "; " : "") + bodyNote;
        return new ImportedRequest(number, id, name, method, base == null ? "" : base.getScheme(),
                base == null ? "" : base.getHost(), base == null ? -1 : base.getPort(), path, query, headers, form,
                body, note);
    }

    /** Path prefix of a server URL; a relative server such as {@code /api/v3} is all prefix. */
    private static String basePath(URI base, String server) {
        String path = base != null ? base.getRawPath() : server.startsWith("/") ? server.split("[?#]")[0] : "";
        return path == null ? "" : path.replaceAll("/+$", "");
    }

    /** Adds a query or header parameter; credentials become variables and arrays are serialized. */
    private void addParameter(List<Pair> target, JsonNode parameter, boolean query) {
        String name = parameter.path("name").asText("");
        if (SensitiveHeaders.secret(name)) {
            String variable = SensitiveHeaders.variableFor(name);
            variables.add(variable);
            target.add(new Pair(name, "${" + variable + "}"));
            return;
        }
        JsonNode value = parameterValue(parameter);
        if (!value.isArray()) {
            target.add(new Pair(name, text(value)));
            return;
        }
        List<String> items = new ArrayList<>();
        value.forEach(item -> items.add(text(item)));
        String style = swagger2 ? parameter.path("collectionFormat").asText("csv")
                : parameter.path("style").asText(query ? "form" : "simple");
        boolean repeat = query && (swagger2 ? "multi".equals(style)
                : "form".equals(style) && parameter.path("explode").asBoolean(true));
        if (repeat) {
            items.forEach(item -> target.add(new Pair(name, item)));
            return;
        }
        String separator = switch (style) {
            case "ssv", "spaceDelimited" -> " ";
            case "tsv" -> "\t";
            case "pipes", "pipeDelimited" -> "|";
            default -> ",";
        };
        target.add(new Pair(name, String.join(separator, items)));
    }

    private void applySecurity(JsonNode operation, Map<String, JsonNode> schemes, List<Pair> headers,
                               List<Pair> query) {
        JsonNode security = operation.has("security") ? operation.path("security") : root.path("security");
        if (!security.isArray() || security.isEmpty()) {
            return;
        }
        Iterator<String> names = security.get(0).fieldNames();
        while (names.hasNext()) {
            JsonNode scheme = schemes.get(names.next());
            if (scheme == null) {
                continue;
            }
            String type = scheme.path("type").asText("");
            String httpScheme = scheme.path("scheme").asText("").toLowerCase(Locale.ROOT);
            if ("apiKey".equals(type)) {
                String key = scheme.path("name").asText("");
                variables.add("api_key");
                if ("query".equals(scheme.path("in").asText())) {
                    query.add(new Pair(key, "${api_key}"));
                } else if ("header".equals(scheme.path("in").asText())) {
                    headers.add(new Pair(key, "${api_key}"));
                }
            } else if ("basic".equals(type) || "http".equals(type) && "basic".equals(httpScheme)) {
                variables.add("basic_credentials");
                headers.add(new Pair("Authorization", "Basic ${basic_credentials}"));
            } else if ("http".equals(type) || "oauth2".equals(type) || "openIdConnect".equals(type)) {
                variables.add("access_token");
                headers.add(new Pair("Authorization", "Bearer ${access_token}"));
            }
        }
    }

    private List<String> servers() {
        List<String> servers = new ArrayList<>();
        if (swagger2) {
            String host = root.path("host").asText("");
            if (!host.isBlank()) {
                JsonNode schemes = root.path("schemes");
                String scheme = preferred(schemes, "https");
                if (schemes.isArray() && !schemes.isEmpty() && !contains(schemes, "https")) {
                    scheme = schemes.get(0).asText("https");
                }
                servers.add(scheme + "://" + host + root.path("basePath").asText(""));
            }
            return servers;
        }
        return servers(root);
    }

    private static List<String> servers(JsonNode holder) {
        List<String> servers = new ArrayList<>();
        for (JsonNode server : holder.path("servers")) {
            String url = server.path("url").asText("");
            Iterator<Map.Entry<String, JsonNode>> vars = server.path("variables").fields();
            while (vars.hasNext()) {
                Map.Entry<String, JsonNode> variable = vars.next();
                url = url.replace("{" + variable.getKey() + "}", variable.getValue().path("default").asText(""));
            }
            if (!url.isBlank()) {
                servers.add(url);
            }
        }
        return servers;
    }

    private Map<String, JsonNode> securitySchemes() {
        Map<String, JsonNode> schemes = new LinkedHashMap<>();
        JsonNode source = swagger2 ? root.path("securityDefinitions")
                : root.path("components").path("securitySchemes");
        Iterator<Map.Entry<String, JsonNode>> fields = source.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> field = fields.next();
            schemes.put(field.getKey(), resolve(field.getValue()));
        }
        return schemes;
    }

    private static String describe(JsonNode scheme) {
        String type = scheme.path("type").asText("");
        return switch (type) {
            case "apiKey" -> "apiKey in " + scheme.path("in").asText() + " '" + scheme.path("name").asText() + "'";
            case "http" -> "http " + scheme.path("scheme").asText();
            default -> type;
        };
    }

    private JsonNode parameterValue(JsonNode parameter) {
        JsonNode schema = swagger2 ? parameter : parameter.path("schema");
        return example(schema, parameter, 0);
    }

    /** Example for a schema: explicit examples first, then a placeholder built from the type. */
    private JsonNode example(JsonNode rawSchema, JsonNode holder, int depth) {
        if (holder != null) {
            if (holder.has("example")) {
                return holder.get("example");
            }
            JsonNode examples = holder.path("examples");
            if (examples.isObject() && examples.size() > 0) {
                JsonNode first = resolve(examples.elements().next());
                if (first.has("value")) {
                    return first.get("value");
                }
                if (swagger2) {
                    return first;
                }
            }
        }
        JsonNode declared = refSiblings && rawSchema != null && rawSchema.has("$ref")
                ? declaredValue(rawSchema) : null;
        JsonNode schema = resolve(rawSchema);
        if (declared == null) {
            declared = declaredValue(schema);
        }
        if (declared != null) {
            return declared;
        }
        JsonNodeFactory nodes = JsonNodeFactory.instance;
        if (depth >= MAX_SCHEMA_DEPTH) {
            return nodes.nullNode();
        }
        for (String composite : List.of("oneOf", "anyOf")) {
            if (schema.path(composite).isArray() && schema.path(composite).size() > 0) {
                return example(schema.path(composite).get(0), null, depth + 1);
            }
        }
        String type = type(schema);
        if (schema.path("allOf").isArray() || "object".equals(type) || schema.has("properties")) {
            ObjectNode object = nodes.objectNode();
            for (JsonNode part : schema.path("allOf")) {
                JsonNode value = example(part, null, depth + 1);
                if (value.isObject()) {
                    object.setAll((ObjectNode) value);
                }
            }
            Iterator<Map.Entry<String, JsonNode>> properties = schema.path("properties").fields();
            while (properties.hasNext()) {
                Map.Entry<String, JsonNode> property = properties.next();
                if (!resolve(property.getValue()).path("readOnly").asBoolean(false)) {
                    object.set(property.getKey(), example(property.getValue(), null, depth + 1));
                }
            }
            return object;
        }
        return switch (type) {
            case "array" -> {
                ArrayNode array = nodes.arrayNode();
                array.add(example(schema.path("items"), null, depth + 1));
                yield array;
            }
            case "integer" -> nodes.numberNode(0);
            case "number" -> nodes.numberNode(0.0);
            case "boolean" -> nodes.booleanNode(true);
            case "string" -> nodes.textNode(switch (schema.path("format").asText("")) {
                case "date" -> "2024-01-01";
                case "date-time" -> "2024-01-01T00:00:00Z";
                case "uuid" -> "00000000-0000-0000-0000-000000000000";
                case "email" -> "user@example.com";
                case "uri", "url" -> "https://example.com";
                default -> "string";
            });
            default -> nodes.nullNode();
        };
    }

    private static String type(JsonNode schema) {
        JsonNode type = schema.path("type");
        if (type.isArray()) {
            for (JsonNode candidate : type) {
                if (!"null".equals(candidate.asText())) {
                    return candidate.asText();
                }
            }
            return "";
        }
        return type.asText("");
    }

    private String shape(JsonNode rawSchema) {
        String ref = rawSchema.path("$ref").asText("");
        if (!ref.isEmpty()) {
            return ref.substring(ref.lastIndexOf('/') + 1);
        }
        JsonNode schema = resolve(rawSchema);
        if ("array".equals(type(schema))) {
            return shape(schema.path("items")) + "[]";
        }
        if (schema.path("properties").isObject()) {
            List<String> names = new ArrayList<>();
            schema.path("properties").fieldNames().forEachRemaining(names::add);
            return "{" + String.join(", ", names.size() > 8 ? names.subList(0, 8) : names)
                    + (names.size() > 8 ? ", ..." : "") + "}";
        }
        String type = type(schema);
        return type.isEmpty() ? "object" : type;
    }

    /** The value a schema states for itself (example, examples, const, default, first enum), or null. */
    private static JsonNode declaredValue(JsonNode schema) {
        if (schema.has("example")) {
            return schema.get("example");
        }
        if (schema.path("examples").isArray() && schema.path("examples").size() > 0) {
            return schema.path("examples").get(0);
        }
        if (schema.has("const")) {
            return schema.get("const");
        }
        if (schema.has("default")) {
            return schema.get("default");
        }
        if (schema.path("enum").isArray() && schema.path("enum").size() > 0) {
            return schema.path("enum").get(0);
        }
        return null;
    }

    /** Follows local {@code $ref} pointers; unknown or remote references resolve to an empty node. */
    private JsonNode resolve(JsonNode node) {
        JsonNode current = node;
        for (int hops = 0; hops < 10 && current != null && current.has("$ref"); hops++) {
            String ref = current.path("$ref").asText("");
            if (!ref.startsWith("#/")) {
                return JsonNodeFactory.instance.objectNode();
            }
            current = root.at(ref.substring(1));
        }
        return current == null || current.isMissingNode() ? JsonNodeFactory.instance.objectNode() : current;
    }

    private static String preferredContent(JsonNode content) {
        if (!content.isObject() || content.isEmpty()) {
            return null;
        }
        String first = null;
        Iterator<String> names = content.fieldNames();
        while (names.hasNext()) {
            String name = names.next();
            if (first == null) {
                first = name;
            }
            if (name.toLowerCase(Locale.ROOT).contains("json")) {
                return name;
            }
        }
        return first;
    }

    private static String preferred(JsonNode values, String preferred) {
        if (!values.isArray() || values.isEmpty() || contains(values, preferred)) {
            return preferred;
        }
        return values.get(0).asText(preferred);
    }

    private static boolean contains(JsonNode values, String wanted) {
        for (JsonNode value : values) {
            if (wanted.equalsIgnoreCase(value.asText())) {
                return true;
            }
        }
        return false;
    }

    private static String names(List<Pair> pairs) {
        return String.join(", ", pairs.stream().map(Pair::name).toList());
    }

    private static String text(JsonNode value) {
        if (value == null || value.isNull() || value.isMissingNode()) {
            return "";
        }
        return value.isValueNode() ? value.asText() : json(value);
    }

    private static String json(JsonNode value) {
        try {
            return MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(value);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            return String.valueOf(value);
        }
    }

    private static URI uri(String server) {
        try {
            URI uri = new URI(server);
            return uri.getHost() == null ? null : uri;
        } catch (java.net.URISyntaxException e) {
            return null;
        }
    }
}
