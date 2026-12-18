package org.qainsights.jmeter.ai.service.apiimport;

import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.service.apiimport.ImportedRequest.Pair;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApiSourceParserTest {

    @Test
    void readsOpenApi3Yaml() {
        ApiSource source = ApiSourceParser.parse("petstore.yaml", ApiFixtures.OPENAPI_YAML).orElseThrow();
        assertEquals(ApiSource.Kind.OPENAPI, source.kind());
        assertEquals("Pet Store", source.title());
        assertEquals(List.of("https://api.example.com/v1"), source.servers());
        assertEquals("OpenAPI, 4 operations", source.chipLabel());
        assertEquals(List.of("bearerAuth (http bearer)", "apiKey (apiKey in header 'X-API-Key')"), source.auth());

        ImportedRequest list = source.requests().get(0);
        assertEquals("listPets", list.id());
        assertEquals("GET", list.method());
        assertEquals("https", list.protocol());
        assertEquals("api.example.com", list.host());
        assertEquals("/v1/pets", list.path());
        assertEquals(List.of(new Pair("limit", "20")), list.query());
        assertEquals(List.of(new Pair("X-Trace", "abc"), new Pair("Authorization", "Bearer ${access_token}")),
                list.headers());

        ImportedRequest create = source.requests().get(1);
        assertEquals("Create a pet", create.name());
        assertTrue(create.body().contains("\"name\" : \"Rex\""), create.body());
        assertTrue(create.body().contains("user@example.com"), create.body());
        assertFalse(create.body().contains("\"id\""), "readOnly properties are left out");
        assertTrue(create.headers().contains(new Pair("Content-Type", "application/json")));

        ImportedRequest get = source.requests().get(2);
        assertEquals("/v1/pets/${petId}", get.path());
        assertTrue(get.headers().isEmpty(), "security: [] turns auth off");

        ImportedRequest delete = source.requests().get(3);
        assertEquals("DELETE /pets/{petId}", delete.id());
        assertEquals(List.of(new Pair("X-API-Key", "${api_key}")), delete.headers());
        assertEquals(java.util.Set.of("access_token", "petId", "api_key"), source.variables());
    }

    @Test
    void readsSwagger2Json() {
        ApiSource source = ApiSourceParser.parse("orders.json", ApiFixtures.SWAGGER_JSON).orElseThrow();
        assertEquals("2.0", source.version());
        assertEquals(List.of("https://orders.example.com:8443/api"), source.servers());
        ImportedRequest order = source.requests().get(0);
        assertEquals(8443, order.port());
        assertEquals("/api/orders", order.path());
        assertTrue(order.body().contains("\"sku\" : \"A1\""), order.body());
        assertTrue(order.headers().contains(new Pair("Authorization", "Basic ${basic_credentials}")));
        assertTrue(order.headers().contains(new Pair("Content-Type", "application/json")));
        ImportedRequest login = source.requests().get(1);
        assertNull(login.body());
        assertEquals(List.of(new Pair("user", "demo"), new Pair("remember", "true")), login.form());
    }

    @Test
    void readsHarWithoutStaticAssetsOrCredentials() {
        ApiSource source = ApiSourceParser.parse("shop.har", ApiFixtures.HAR).orElseThrow();
        assertEquals(ApiSource.Kind.HAR, source.kind());
        assertEquals(4, source.requests().size());
        assertEquals(2, source.skipped());
        assertEquals("HAR, 4 requests", source.chipLabel());
        assertEquals(List.of("https://shop.example.com", "https://auth.example.org"), source.servers());

        ImportedRequest home = source.requests().get(0);
        assertEquals(List.of(new Pair("User-Agent", "Mozilla")), home.headers());
        ImportedRequest items = source.requests().get(1);
        assertEquals("4", items.id(), "id is the entry's position in the recording");
        assertEquals(2, items.number());
        assertEquals(List.of(new Pair("q", "red shoe"), new Pair("page", "2")), items.query());
        assertTrue(items.headers().contains(new Pair("Authorization", "${authorization}")));
        assertEquals("200 application/json", items.note());
        ImportedRequest cart = source.requests().get(2);
        assertEquals("{\"sku\":\"A1\"}", cart.body());
        assertTrue(cart.headers().contains(new Pair("X-CSRF-Token", "${x_csrf_token}")));
        ImportedRequest login = source.requests().get(3);
        assertEquals(List.of(new Pair("user", "demo"), new Pair("pass", "pw")), login.form());
        assertNull(login.body());
        assertFalse(source.toString().contains("top-secret"));
        assertFalse(source.toString().contains("secret-cookie"));
    }

    @Test
    void slimDropsResponseBodiesButKeepsRequests() throws Exception {
        String slim = HarParser.slim(new ByteArrayInputStream(ApiFixtures.HAR.getBytes(StandardCharsets.UTF_8)));
        assertFalse(slim.contains("BIG BODY"));
        assertTrue(slim.contains("{\\\"sku\\\":\\\"A1\\\"}"), "request bodies stay");
        assertTrue(slim.length() < ApiFixtures.HAR.length());
        ApiSource source = ApiSourceParser.parse("shop.har", slim).orElseThrow();
        assertEquals(4, source.requests().size());
        assertEquals("200 text/html", source.requests().get(0).note());
    }

    @Test
    void recordedTextIsNotEvaluatedByJMeter() throws Exception {
        String recorded = "{\"a\":\"${__threadNum}\",\"b\":\"c:\\\\d\\\\,e\"}";
        String har = ApiFixtures.HAR.replace("{\\\"sku\\\":\\\"A1\\\"}",
                recorded.replace("\\", "\\\\").replace("\"", "\\\""));
        ApiSource source = ApiSourceParser.parse("shop.har", har).orElseThrow();
        String body = source.requests().get(2).body();
        if (org.apache.jmeter.util.JMeterUtils.getJMeterProperties() == null) {
            org.apache.jmeter.util.JMeterUtils.loadJMeterProperties("nonexistent.properties");
        }
        org.apache.jmeter.engine.util.CompoundVariable compiled =
                new org.apache.jmeter.engine.util.CompoundVariable(body);
        assertTrue(compiled.hasFunction(), "JMeter keeps the stored text unchanged when it holds no function");
        // __char is not loaded in unit tests, where JMeter echoes the unknown reference back.
        assertEquals(recorded, compiled.execute().replace("${__char(36)}", "$"));
        assertFalse(body.contains("${__threadNum"));
        assertEquals("plain \\ text", HarParser.literal("plain \\ text"));
    }

    @Test
    void relativeAndOperationServersKeepTheirBasePath() {
        String yaml = ApiFixtures.OPENAPI_YAML.replace("https://{env}.example.com/v1", "/api/v3")
                .replace("  /pets/{petId}:\n", "  /pets/{petId}:\n    servers:\n"
                        + "      - url: http://files.example.com:8080/files/\n");
        ApiSource source = ApiSourceParser.parse("petstore.yaml", yaml).orElseThrow();
        ImportedRequest list = source.requests().get(0);
        assertEquals("", list.host());
        assertEquals("/api/v3/pets", list.path());
        ImportedRequest get = source.requests().get(2);
        assertEquals("files.example.com", get.host());
        assertEquals(8080, get.port());
        assertEquals("/files/pets/${petId}", get.path());

        ApiSource swagger = ApiSourceParser.parse("orders.json",
                ApiFixtures.SWAGGER_JSON.replace("\"host\": \"orders.example.com:8443\",", "")).orElseThrow();
        assertEquals("/api/orders", swagger.requests().get(0).path());
    }

    @Test
    void arrayAndCredentialParametersAreSerialized() {
        String yaml = ApiFixtures.OPENAPI_YAML.replace("""
                        - name: limit
                          in: query
                          schema:
                            type: integer
                            example: 20
                """, """
                        - name: status
                          in: query
                          schema:
                            type: array
                            items:
                              type: string
                          example: [available, sold]
                        - name: ids
                          in: query
                          explode: false
                          example: [1, 2]
                        - name: X-Session-Token
                          in: header
                          example: real-secret
                """);
        ApiSource source = ApiSourceParser.parse("petstore.yaml", yaml).orElseThrow();
        ImportedRequest list = source.requests().get(0);
        assertEquals(List.of(new Pair("status", "available"), new Pair("status", "sold"), new Pair("ids", "1,2")),
                list.query());
        assertTrue(list.headers().contains(new Pair("X-Session-Token", "${x_session_token}")));
        assertFalse(source.toString().contains("real-secret"));
    }

    @Test
    void nestedYamlAliasesAreRefused() {
        StringBuilder bomb = new StringBuilder("openapi: 3.0.0\npaths: {}\na0: &a0 [x, x, x, x, x, x, x, x, x, x]\n");
        for (int i = 1; i <= 9; i++) {
            String ref = "*a" + (i - 1);
            bomb.append("a").append(i).append(": &a").append(i).append(" [")
                    .append(String.join(", ", java.util.Collections.nCopies(10, ref))).append("]\n");
        }
        assertTrue(ApiSourceParser.parse("bomb.yaml", bomb.toString()).isEmpty());
    }

    @Test
    void readsOpenApi31SchemaKeywords() {
        String yaml = """
                openapi: 3.1.0
                info:
                  title: Tickets
                  version: "1"
                servers:
                  - url: https://tickets.example.com
                paths:
                  /tickets:
                    post:
                      operationId: openTicket
                      requestBody:
                        content:
                          application/json:
                            schema:
                              type: object
                              properties:
                                kind:
                                  const: incident
                                title:
                                  type: [string, "null"]
                                  examples: [Checkout is slow, Other]
                                assignee:
                                  type: ["null", string]
                                priority:
                                  type: integer
                                  examples: [2]
                                channel:
                                  $ref: '#/components/schemas/Channel'
                                  const: email
                                fallback:
                                  $ref: '#/components/schemas/Channel'
                      responses:
                        "201":
                          description: created
                components:
                  schemas:
                    Channel:
                      type: string
                      enum: [sms, email]
                webhooks:
                  ticketClosed:
                    post:
                      responses:
                        "200":
                          description: ok
                """;
        ApiSource source = ApiSourceParser.parse("tickets.yaml", yaml).orElseThrow();
        assertEquals("3.1.0", source.version());
        assertEquals(1, source.requests().size());
        String body = source.requests().get(0).body();
        assertTrue(body.contains("\"kind\" : \"incident\""), body);
        assertTrue(body.contains("\"title\" : \"Checkout is slow\""), body);
        assertTrue(body.contains("\"assignee\" : \"string\""), body);
        assertTrue(body.contains("\"priority\" : 2"), body);
        assertTrue(body.contains("\"channel\" : \"email\""), body);
        assertTrue(body.contains("\"fallback\" : \"sms\""), body);

        String older = ApiSourceParser.parse("tickets.yaml", yaml.replace("openapi: 3.1.0", "openapi: 3.0.3"))
                .orElseThrow().requests().get(0).body();
        assertTrue(older.contains("\"channel\" : \"sms\""), older);
    }

    @Test
    void harBodyKeepsItsMediaTypeWhenNoHeaderWasRecorded() {
        String har = """
                {"log":{"version":"1.2","entries":[
                 {"request":{"method":"POST","url":"https://a.example.com/x","headers":[],
                   "postData":{"mimeType":"application/json","text":"{}"}},"response":{"status":200}},
                 {"request":{"method":"POST","url":"https://a.example.com/y",
                   "headers":[{"name":"content-type","value":"application/json; charset=utf-8"}],
                   "postData":{"mimeType":"application/json","text":"{}"}},"response":{"status":200}}]}}
                """;
        ApiSource source = ApiSourceParser.parse("a.har", har).orElseThrow();
        assertEquals(List.of(new ImportedRequest.Pair("Content-Type", "application/json")),
                source.requests().get(0).headers());
        assertEquals(List.of(new ImportedRequest.Pair("content-type", "application/json; charset=utf-8")),
                source.requests().get(1).headers());
    }

    @Test
    void ignoresOtherFiles() {
        assertTrue(ApiSourceParser.parse("notes.txt", "openapi is a nice format\nreally").isEmpty());
        assertTrue(ApiSourceParser.parse("data.json", "{\"log\": 3}").isEmpty());
        assertTrue(ApiSourceParser.parse("data.json", "{\"swagger\": \"2.0\"}").isEmpty());
        assertTrue(ApiSourceParser.parse("broken.yaml", "openapi: 3.0.0\npaths: [unclosed").isEmpty());
        assertTrue(ApiSourceParser.parse("results.jtl", "timeStamp,elapsed,label\n1,2,Home").isEmpty());
        assertTrue(ApiSourceParser.parse("empty.har", "").isEmpty());
    }

    @Test
    void digestListsEveryRequestAndPointsToTheImportTool() {
        ApiSource spec = ApiSourceParser.parse("petstore.yaml", ApiFixtures.OPENAPI_YAML).orElseThrow();
        String digest = ApiDigest.digest(spec, "petstore.yaml", 50_000);
        assertTrue(digest.contains("OpenAPI/Swagger 3.0.1 API description: Pet Store"), digest);
        assertTrue(digest.contains("1 | listPets | GET /v1/pets | query: limit"), digest);
        assertTrue(digest.contains("2 | createPet | POST /v1/pets | body: Pet"), digest);
        assertTrue(digest.contains("import_requests with file=\"petstore.yaml\""), digest);

        ApiSource har = ApiSourceParser.parse("shop.har", ApiFixtures.HAR).orElseThrow();
        String harDigest = ApiDigest.digest(har, "shop.har", 50_000);
        assertTrue(harDigest.contains("4 requests (2 static or non-HTTP entries left out)"), harDigest);
        assertTrue(harDigest.contains("3 | POST | https://shop.example.com/api/cart | 201 application/json"),
                harDigest);
        assertFalse(harDigest.contains("csrf-secret"));
    }

    @Test
    void digestStaysInsideTheBudget() {
        ApiSource har = ApiSourceParser.parse("shop.har", ApiFixtures.HAR).orElseThrow();
        String digest = ApiDigest.digest(har, "shop.har", 700);
        assertTrue(digest.length() <= 700, String.valueOf(digest.length()));
        assertTrue(digest.contains("more not shown here"), digest);
        assertTrue(digest.contains("import_requests"), digest);
    }
}
