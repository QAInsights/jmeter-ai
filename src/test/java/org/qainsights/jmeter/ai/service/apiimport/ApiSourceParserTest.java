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
