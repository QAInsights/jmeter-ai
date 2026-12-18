package org.qainsights.jmeter.ai.service.apiimport;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The requests read from one attached OpenAPI/Swagger document or HAR recording.
 *
 * @param kind      what the file is
 * @param title     display name, e.g. the API title
 * @param version   format version, e.g. "3.0.1" or "1.2"
 * @param servers   base URLs the source names
 * @param auth      one description per authentication scheme
 * @param requests  importable requests, numbered from 1
 * @param skipped   requests left out (static assets in a HAR)
 * @param variables JMeter variables the imported requests refer to and the user must define
 */
public record ApiSource(Kind kind, String title, String version, List<String> servers, List<String> auth,
                        List<ImportedRequest> requests, int skipped, Set<String> variables) {

    public enum Kind {
        OPENAPI("OpenAPI", "operations"), HAR("HAR", "requests");

        private final String label;
        private final String unit;

        Kind(String label, String unit) {
            this.label = label;
            this.unit = unit;
        }

        public String label() {
            return label;
        }

        public String unit() {
            return unit;
        }
    }

    public ApiSource {
        servers = List.copyOf(servers);
        auth = List.copyOf(auth);
        requests = List.copyOf(requests);
        variables = java.util.Collections.unmodifiableSet(new LinkedHashSet<>(variables));
    }

    /** Short label for the attachment chip, e.g. "OpenAPI, 42 operations". */
    public String chipLabel() {
        return kind.label() + ", " + requests.size() + " " + kind.unit();
    }
}
