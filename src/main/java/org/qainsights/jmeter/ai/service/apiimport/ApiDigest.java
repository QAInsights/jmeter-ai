package org.qainsights.jmeter.ai.service.apiimport;

/** Compact text summary of an {@link ApiSource} that is sent to the model in place of the file. */
public final class ApiDigest {

    private ApiDigest() {
    }

    public static String digest(ApiSource source, String fileName, int budget) {
        StringBuilder out = new StringBuilder();
        boolean spec = source.kind() == ApiSource.Kind.OPENAPI;
        out.append(spec ? "OpenAPI/Swagger " : "HAR ").append(source.version().isBlank() ? "" : source.version() + " ")
                .append(spec ? "API description" : "browser recording");
        if (!source.title().isBlank()) {
            out.append(": ").append(oneLine(source.title()));
        }
        out.append("\n").append(source.requests().size()).append(' ').append(source.kind().unit());
        if (source.skipped() > 0) {
            out.append(" (").append(source.skipped()).append(" static or non-HTTP entries left out)");
        }
        out.append("\nServers: ").append(source.servers().isEmpty() ? "none given, ask the user for the host"
                : String.join(", ", source.servers()));
        if (!source.auth().isEmpty()) {
            out.append("\nAuth: ").append(String.join("; ", source.auth()));
        }
        out.append(spec ? "\n\n# | operation id | method path | parameters and body\n"
                : "\n\n# | method | URL | status and response type\n");
        int shown = 0;
        String footer = footer(source, fileName);
        for (ImportedRequest request : source.requests()) {
            String line = spec
                    ? request.number() + " | " + oneLine(request.id()) + " | " + request.method() + " "
                            + request.path() + " | " + (request.note().isBlank() ? "-" : oneLine(request.note()))
                    : request.number() + " | " + request.method() + " | " + request.origin() + request.path()
                            + " | " + request.note();
            if (out.length() + line.length() + footer.length() + 120 > budget) {
                break;
            }
            out.append(line).append('\n');
            shown++;
        }
        if (shown < source.requests().size()) {
            out.append("... ").append(source.requests().size() - shown)
                    .append(" more not shown here; import_requests still reads all of them.\n");
        }
        return out.append(footer).toString();
    }

    private static String footer(ApiSource source, String fileName) {
        return "\nThis is a summary, not the file. To add these requests to the test plan call import_requests "
                + "with file=\"" + fileName + "\" and, for a subset, selection set to the # numbers above. "
                + "Do not recreate them with add_element.";
    }

    private static String oneLine(String text) {
        String flat = text.replaceAll("\\s+", " ").trim();
        return flat.length() > 160 ? flat.substring(0, 157) + "..." : flat;
    }
}
