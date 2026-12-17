package org.qainsights.jmeter.ai.service.apiimport;

import java.util.List;

/**
 * One HTTP request read from an API description or a browser recording, in the
 * shape the importer needs to build a JMeter HTTP sampler.
 *
 * @param number     1-based position shown in the digest; stable for a given file
 * @param id         operationId for a spec, or the HAR entry number
 * @param name       sampler name
 * @param protocol   http or https; blank when the source gives none
 * @param host       server name; blank when the source gives none
 * @param port       server port, or -1 for the protocol default
 * @param path       request path without the query string
 * @param query      query parameters
 * @param headers    request headers, already cleaned of credentials
 * @param form       form parameters; empty when {@code body} is used
 * @param body       raw request body, or null
 * @param note       short extra for the digest (response status, body shape)
 */
public record ImportedRequest(int number, String id, String name, String method, String protocol, String host,
                              int port, String path, List<Pair> query, List<Pair> headers, List<Pair> form,
                              String body, String note) {

    /** A name and value. */
    public record Pair(String name, String value) {
        public Pair {
            name = name == null ? "" : name;
            value = value == null ? "" : value;
        }
    }

    public ImportedRequest {
        query = List.copyOf(query);
        headers = List.copyOf(headers);
        form = List.copyOf(form);
    }

    public String origin() {
        if (host == null || host.isBlank()) {
            return "";
        }
        return (protocol == null || protocol.isBlank() ? "https" : protocol) + "://" + host
                + (port > 0 ? ":" + port : "");
    }
}
