package org.qainsights.jmeter.ai.agent.tool.handlers;

import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.qainsights.jmeter.ai.agent.jmeter.ElementIdResolver;
import org.qainsights.jmeter.ai.agent.tool.ParamType;
import org.qainsights.jmeter.ai.agent.tool.StagedArguments;
import org.qainsights.jmeter.ai.agent.tool.Tool;
import org.qainsights.jmeter.ai.agent.tool.ToolParameter;
import org.qainsights.jmeter.ai.agent.tool.ToolResult;
import org.qainsights.jmeter.ai.agent.tool.ToolSpec;
import org.qainsights.jmeter.ai.service.apiimport.ApiSource;
import org.qainsights.jmeter.ai.service.apiimport.ImportedRequest;
import org.qainsights.jmeter.ai.service.apiimport.ImportedRequest.Pair;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Handler for the {@code import_requests} tool: turns the requests of an attached
 * OpenAPI/Swagger document or HAR recording into HTTP samplers in one step.
 * <p>
 * The import is deterministic: it reads the parsed attachment (never the digest the model
 * saw) and creates elements through the same code path as {@code add_element}, so it works
 * both against the live plan and against a plan review proposal.
 */
public final class ImportRequestsHandler {

    public static final String IMPORT_REQUESTS = "import_requests";

    public static final String ERR_NO_SOURCE = "attachment_not_found";
    public static final String ERR_INVALID_SELECTION = "invalid_selection";
    public static final String ERR_TOO_MANY = "too_many_requests";
    public static final String ERR_NO_HOST = "host_required";
    public static final String ERR_IMPORT_FAILED = "import_failed";

    /** Most samplers one call may create; larger sources need a selection. */
    public static final int MAX_REQUESTS = 200;

    /** Private argument carrying the parsed attachment from the live run into plan review staging. */
    static final String SOURCE_ARGUMENT = "_source";

    private static final String NEW_ID_MARKER = "New element id: ";

    private final Function<String, ApiSource> sources;
    private final Function<Map<String, Object>, ToolResult> addElement;
    private final Supplier<JMeterTreeNode> root;
    private final ElementIdResolver resolver;

    /** Production constructor: imports into the live plan. */
    public ImportRequestsHandler(Function<String, ApiSource> sources) {
        this(sources, new AddElementHandler().tool()::execute, ReadToolHandlers.guiPackageTree()::getRoot,
                new ElementIdResolver());
    }

    public ImportRequestsHandler(Function<String, ApiSource> sources,
                                 Function<Map<String, Object>, ToolResult> addElement,
                                 Supplier<JMeterTreeNode> root, ElementIdResolver resolver) {
        this.sources = sources == null ? name -> null : sources;
        this.addElement = addElement;
        this.root = root;
        this.resolver = resolver;
    }

    public Tool tool() {
        ToolSpec spec = ToolSpec.builder(IMPORT_REQUESTS)
                .description("Adds the requests of an attached OpenAPI/Swagger document or HAR recording to the "
                        + "current test plan as HTTP Request samplers with their paths, parameters, headers and "
                        + "bodies. Reads the whole attached file, not the summary. By default it adds a new "
                        + "Thread Group holding HTTP Request Defaults and the samplers; it never replaces the "
                        + "plan. Credential headers are replaced by JMeter variables listed in the result.")
                .addParameter(ToolParameter.builder("file", ParamType.STRING)
                        .description("Name of the attached file, as shown in its <attached file=\"...\"> tag.")
                        .required(true).build())
                .addParameter(ToolParameter.builder("selection", ParamType.STRING_ARRAY)
                        .description("Optional subset to import: the # numbers from the attachment summary, "
                                + "ranges like \"3-7\", or operation ids. Omit to import every request.")
                        .build())
                .addParameter(ToolParameter.builder("host", ParamType.STRING)
                        .description("Optional base URL to test against, e.g. https://staging.example.com. "
                                + "Overrides the server named in the file; required when the file names none.")
                        .build())
                .addParameter(ToolParameter.builder("parent_id", ParamType.STRING)
                        .description("Optional tree-path id of an existing Thread Group or controller to add the "
                                + "samplers under. Omit to create a new Thread Group.")
                        .build())
                .addParameter(ToolParameter.builder("group_name", ParamType.STRING)
                        .description("Optional name for the new Thread Group.")
                        .build())
                .build();
        return new ImportTool(spec);
    }

    private final class ImportTool implements Tool, StagedArguments {
        private final ToolSpec spec;

        private ImportTool(ToolSpec spec) {
            this.spec = spec;
        }

        @Override
        public ToolSpec getSpec() {
            return spec;
        }

        @Override
        public ToolResult execute(Map<String, Object> arguments) {
            return importRequests(arguments);
        }

        @Override
        public Map<String, Object> forStaging(Map<String, Object> arguments) {
            ApiSource source = sources.apply(string(arguments.get("file")));
            if (source == null) {
                return arguments;
            }
            Map<String, Object> resolved = new HashMap<>(arguments);
            resolved.put(SOURCE_ARGUMENT, source);
            return resolved;
        }
    }

    private ToolResult importRequests(Map<String, Object> args) {
        String file = string(args.get("file"));
        ApiSource source = args.get(SOURCE_ARGUMENT) instanceof ApiSource resolved ? resolved : sources.apply(file);
        if (source == null) {
            return ToolResult.error(ERR_NO_SOURCE, "No attached OpenAPI/Swagger or HAR file named '" + file
                    + "'. Use the file name from the <attached file=\"...\"> tag; the file must be attached in "
                    + "smart mode to this conversation.");
        }
        List<ImportedRequest> requests;
        try {
            requests = select(source, args.get("selection"));
        } catch (IllegalArgumentException e) {
            return ToolResult.error(ERR_INVALID_SELECTION, e.getMessage());
        }
        if (requests.isEmpty()) {
            return ToolResult.error(ERR_INVALID_SELECTION, "The file has no importable requests.");
        }
        if (requests.size() > MAX_REQUESTS) {
            return ToolResult.error(ERR_TOO_MANY, requests.size() + " requests selected; one call imports at most "
                    + MAX_REQUESTS + ". Ask the user which ones matter and pass them in 'selection'.");
        }

        Origin origin;
        String host = string(args.get("host")).trim();
        if (!host.isEmpty()) {
            origin = Origin.parse(host);
            if (origin == null) {
                return ToolResult.error(ERR_NO_HOST, "'host' must be a base URL such as https://api.example.com.");
            }
        } else {
            origin = mostCommonOrigin(requests);
            if (origin == null) {
                return ToolResult.error(ERR_NO_HOST, "The file names no server. Ask the user which host to test "
                        + "and pass it as 'host', e.g. https://api.example.com.");
            }
        }
        boolean override = !host.isEmpty();

        String parentId = string(args.get("parent_id")).trim();
        boolean newGroup = parentId.isEmpty();
        List<Pair> shared = newGroup ? sharedHeaders(requests) : List.of();
        try {
            if (newGroup) {
                String groupName = string(args.get("group_name")).trim();
                if (groupName.isEmpty()) {
                    groupName = source.title().isBlank() ? source.kind().label() + " import"
                            : safeName(source.title());
                }
                parentId = add("ThreadGroup", testPlanId(), groupName, Map.of());
                Map<String, Object> defaults = new LinkedHashMap<>();
                defaults.put("HTTPSampler.protocol", origin.protocol());
                defaults.put("HTTPSampler.domain", origin.host());
                if (origin.port() > 0) {
                    defaults.put("HTTPSampler.port", origin.port());
                }
                add("ConfigTestElement", parentId, "HTTP Request Defaults", defaults);
                if (source.kind() == ApiSource.Kind.HAR) {
                    add("CookieManager", parentId, "HTTP Cookie Manager", Map.of());
                }
                if (!shared.isEmpty()) {
                    add("HeaderManager", parentId, "HTTP Header Manager",
                            Map.of("HeaderManager.headers", entries(shared)));
                }
            }
            for (ImportedRequest request : requests) {
                Map<String, Object> config = samplerConfig(request, origin, override, newGroup,
                        source.kind() == ApiSource.Kind.HAR && request.note().matches("3\\d\\d\\b.*"));
                String samplerId = add("HTTPSamplerProxy", parentId, safeName(request.name()), config);
                List<Pair> headers = request.headers().stream().filter(header -> !shared.contains(header)).toList();
                if (!headers.isEmpty()) {
                    add("HeaderManager", samplerId, "HTTP Header Manager",
                            Map.of("HeaderManager.headers", entries(headers)));
                }
            }
        } catch (ImportFailure failure) {
            return ToolResult.error(ERR_IMPORT_FAILED, failure.getMessage());
        }

        StringBuilder out = new StringBuilder("Imported ").append(requests.size()).append(" of ")
                .append(source.requests().size()).append(' ').append(source.kind().unit()).append(" from '")
                .append(file).append("' under '").append(parentId).append("'");
        out.append(newGroup ? " (new Thread Group with HTTP Request Defaults for " + origin.url() + ")."
                : " targeting " + origin.url() + ".");
        Set<String> variables = usedVariables(requests, source);
        if (!variables.isEmpty()) {
            out.append(" The samplers refer to JMeter variables that are not defined yet: ")
                    .append(String.join(", ", variables.stream().map(name -> "${" + name + "}").toList()))
                    .append(". Define them (User Defined Variables, CSV, or an extractor) or ask the user for "
                            + "the values.");
        }
        out.append(" Nothing else was added: thread count, think time, assertions and correlation are still "
                + "to do if the user wants them.");
        return ToolResult.ok(out.toString());
    }

    private Map<String, Object> samplerConfig(ImportedRequest request, Origin origin, boolean override,
                                              boolean hasDefaults, boolean redirected) {
        Map<String, Object> config = new LinkedHashMap<>();
        Origin own = override || request.host().isBlank() ? origin
                : new Origin(request.protocol(), request.host(), request.port());
        if (!hasDefaults || !own.equals(origin)) {
            config.put("HTTPSampler.protocol", own.protocol());
            config.put("HTTPSampler.domain", own.host());
            if (own.port() > 0) {
                config.put("HTTPSampler.port", own.port());
            } else if (hasDefaults && origin.port() > 0) {
                config.put("HTTPSampler.port", "http".equals(own.protocol()) ? 80 : 443);
            }
        }
        if (redirected) {
            config.put("HTTPSampler.follow_redirects", false);
        }
        config.put("HTTPSampler.method", request.method());
        String path = request.path();
        boolean hasBody = request.body() != null && !request.body().isEmpty();
        if (hasBody || !request.form().isEmpty() || !"GET".equals(request.method())) {
            if (!request.query().isEmpty()) {
                path += (path.contains("?") ? "&" : "?") + queryString(request.query());
            }
            if (hasBody) {
                config.put("HTTPSampler.postBodyRaw", true);
                config.put("HTTPsampler.Arguments", List.of(entry("", request.body())));
            } else if (!request.form().isEmpty()) {
                config.put("HTTPsampler.Arguments", entries(request.form()));
            }
        } else if (!request.query().isEmpty()) {
            config.put("HTTPsampler.Arguments", entries(request.query()));
        }
        config.put("HTTPSampler.path", path);
        return config;
    }

    private String add(String type, String parentId, String name, Map<String, Object> config) {
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("element_type", type);
        arguments.put("parent_id", parentId);
        arguments.put("name", name);
        if (!config.isEmpty()) {
            arguments.put("config", config);
        }
        ToolResult result = addElement.apply(arguments);
        if (result == null || !result.isSuccess()) {
            throw new ImportFailure("Could not add " + type + " '" + name + "' under '" + parentId + "': "
                    + (result == null ? "no result" : result.getMessage())
                    + " Elements added before this one remain; check get_tree_state before retrying.");
        }
        String data = result.getData();
        int marker = data == null ? -1 : data.indexOf(NEW_ID_MARKER);
        if (marker < 0) {
            throw new ImportFailure("Could not read the id of the new " + type + ".");
        }
        return data.substring(marker + NEW_ID_MARKER.length()).trim();
    }

    private String testPlanId() {
        JMeterTreeNode treeRoot = root.get();
        if (treeRoot == null) {
            throw new ImportFailure("No test plan is open.");
        }
        for (int i = 0; i < treeRoot.getChildCount(); i++) {
            if (treeRoot.getChildAt(i) instanceof JMeterTreeNode child
                    && child.getTestElement() instanceof org.apache.jmeter.testelement.TestPlan) {
                return resolver.idOf(child);
            }
        }
        if (treeRoot.getTestElement() instanceof org.apache.jmeter.testelement.TestPlan) {
            String id = resolver.idOf(treeRoot);
            return id == null || id.isEmpty() ? treeRoot.getName() : id;
        }
        throw new ImportFailure("The open plan has no Test Plan element.");
    }

    /** Resolves a selection of numbers, ranges and operation ids, keeping the file's order. */
    static List<ImportedRequest> select(ApiSource source, Object selection) {
        List<?> items = selection instanceof List<?> list ? list : selection == null ? List.of() : List.of(selection);
        if (items.isEmpty()) {
            return source.requests();
        }
        int total = source.requests().size();
        Set<Integer> numbers = new LinkedHashSet<>();
        for (Object item : items) {
            String text = item instanceof Number number ? String.valueOf(number.intValue())
                    : string(item).trim();
            if (text.isEmpty()) {
                continue;
            }
            if (text.matches("\\d+")) {
                numbers.add(inRange(Integer.parseInt(text), total));
            } else if (text.matches("\\d+\\s*-\\s*\\d+")) {
                String[] ends = text.split("-");
                int from = inRange(Integer.parseInt(ends[0].trim()), total);
                int to = inRange(Integer.parseInt(ends[1].trim()), total);
                for (int number = Math.min(from, to); number <= Math.max(from, to); number++) {
                    numbers.add(number);
                }
            } else {
                boolean found = false;
                for (ImportedRequest request : source.requests()) {
                    if (request.id().equalsIgnoreCase(text)
                            || (request.method() + " " + request.path()).equalsIgnoreCase(text)) {
                        numbers.add(request.number());
                        found = true;
                    }
                }
                if (!found) {
                    throw new IllegalArgumentException("Nothing in the file matches '" + text
                            + "'. Use the # numbers or operation ids from the attachment summary.");
                }
            }
        }
        return source.requests().stream().filter(request -> numbers.contains(request.number())).toList();
    }

    private static int inRange(int number, int total) {
        if (number < 1 || number > total) {
            throw new IllegalArgumentException("Selection " + number + " is out of range; the file has "
                    + total + " requests numbered from 1.");
        }
        return number;
    }

    private static Origin mostCommonOrigin(List<ImportedRequest> requests) {
        Map<Origin, Integer> counts = new LinkedHashMap<>();
        for (ImportedRequest request : requests) {
            if (!request.host().isBlank()) {
                counts.merge(new Origin(request.protocol(), request.host(), request.port()), 1, Integer::sum);
            }
        }
        return counts.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(null);
    }

    /** Headers every selected request sends with the same value; they move to one shared Header Manager. */
    private static List<Pair> sharedHeaders(List<ImportedRequest> requests) {
        if (requests.size() < 2) {
            return List.of();
        }
        List<Pair> shared = new ArrayList<>(requests.get(0).headers());
        for (ImportedRequest request : requests) {
            shared.retainAll(request.headers());
        }
        return shared;
    }

    private static Set<String> usedVariables(List<ImportedRequest> requests, ApiSource source) {
        Set<String> used = new LinkedHashSet<>();
        for (String variable : source.variables()) {
            String reference = "${" + variable + "}";
            for (ImportedRequest request : requests) {
                if (request.path().contains(reference)
                        || request.headers().stream().anyMatch(header -> header.value().contains(reference))
                        || request.query().stream().anyMatch(param -> param.value().contains(reference))) {
                    used.add(variable);
                    break;
                }
            }
        }
        return used;
    }

    private static String queryString(List<Pair> query) {
        List<String> parts = new ArrayList<>();
        for (Pair pair : query) {
            parts.add(encode(pair.name()) + "=" + encode(pair.value()));
        }
        return String.join("&", parts);
    }

    private static String encode(String value) {
        return value.contains("${") ? value : URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static List<Map<String, String>> entries(List<Pair> pairs) {
        return pairs.stream().map(pair -> entry(pair.name(), pair.value())).toList();
    }

    private static Map<String, String> entry(String name, String value) {
        Map<String, String> entry = new LinkedHashMap<>();
        entry.put("name", name);
        entry.put("value", value);
        return entry;
    }

    private static String safeName(String name) {
        String flat = name.replaceAll("\\s+", " ").trim();
        return flat.length() > 120 ? flat.substring(0, 117) + "..." : flat;
    }

    private static String string(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private record Origin(String protocol, String host, int port) {
        Origin {
            protocol = protocol == null || protocol.isBlank() ? "https" : protocol.toLowerCase(Locale.ROOT);
            port = port > 0 ? port : -1;
        }

        static Origin parse(String url) {
            try {
                URI uri = new URI(url.contains("://") ? url : "https://" + url);
                return uri.getHost() == null ? null : new Origin(uri.getScheme(), uri.getHost(), uri.getPort());
            } catch (java.net.URISyntaxException e) {
                return null;
            }
        }

        String url() {
            return protocol + "://" + host + (port > 0 ? ":" + port : "");
        }
    }

    private static final class ImportFailure extends RuntimeException {
        private ImportFailure(String message) {
            super(message);
        }
    }
}
