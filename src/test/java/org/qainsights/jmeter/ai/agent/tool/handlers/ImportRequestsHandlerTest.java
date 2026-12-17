package org.qainsights.jmeter.ai.agent.tool.handlers;

import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.util.JMeterUtils;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.agent.jmeter.ElementIdResolver;
import org.qainsights.jmeter.ai.agent.tool.StagedArguments;
import org.qainsights.jmeter.ai.agent.tool.Tool;
import org.qainsights.jmeter.ai.agent.tool.ToolResult;
import org.qainsights.jmeter.ai.service.apiimport.ApiFixtures;
import org.qainsights.jmeter.ai.service.apiimport.ApiSource;
import org.qainsights.jmeter.ai.service.apiimport.ApiSourceParser;
import org.qainsights.jmeter.ai.service.apiimport.ImportedRequest;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ImportRequestsHandlerTest {

    private final ApiSource spec = ApiSourceParser.parse("petstore.yaml", ApiFixtures.OPENAPI_YAML).orElseThrow();
    private final JMeterTreeModel model = new JMeterTreeModel(new Object());
    private final List<Map<String, Object>> added = new ArrayList<>();

    @BeforeAll
    static void initJMeter() {
        if (JMeterUtils.getJMeterProperties() == null) {
            JMeterUtils.loadJMeterProperties("nonexistent.properties");
        }
    }

    private Tool tool(ApiSource source) {
        return new ImportRequestsHandler(name -> "petstore.yaml".equals(name) ? source : null, args -> {
            added.add(args);
            return ToolResult.ok("Added. New element id: " + args.get("parent_id") + "/" + args.get("name"));
        }, () -> (JMeterTreeNode) model.getRoot(), new ElementIdResolver()).tool();
    }

    @Test
    void specDeclaresOnlyTheFileAsRequired() {
        var spec = tool(this.spec).getSpec();
        assertEquals("import_requests", spec.getName());
        assertEquals(List.of("file"), spec.getRequiredParameters().stream().map(p -> p.getName()).toList());
    }

    @Test
    void importsEverythingUnderANewThreadGroup() {
        ToolResult result = tool(spec).execute(Map.of("file", "petstore.yaml", "group_name", "Pets"));
        assertTrue(result.isSuccess(), result::toString);
        assertEquals(List.of("ThreadGroup", "ConfigTestElement", "HTTPSamplerProxy", "HeaderManager",
                "HTTPSamplerProxy", "HeaderManager", "HTTPSamplerProxy", "HTTPSamplerProxy", "HeaderManager"),
                added.stream().map(args -> args.get("element_type")).toList());
        assertEquals("Pets", added.get(0).get("name"));
        Map<?, ?> defaults = (Map<?, ?>) added.get(1).get("config");
        assertEquals("api.example.com", defaults.get("HTTPSampler.domain"));
        assertFalse(defaults.containsKey("HTTPSampler.port"));
        Map<?, ?> list = (Map<?, ?>) added.get(2).get("config");
        assertEquals("/v1/pets", list.get("HTTPSampler.path"));
        assertFalse(list.containsKey("HTTPSampler.domain"), "host comes from HTTP Request Defaults");
        assertEquals(List.of(Map.of("name", "limit", "value", "20")), list.get("HTTPsampler.Arguments"));
        assertTrue(result.getData().contains("${access_token}"), result::getData);
    }

    @Test
    void unknownFileHostAndSelectionAreReportedWithoutAddingAnything() {
        assertEquals(ImportRequestsHandler.ERR_NO_SOURCE,
                tool(spec).execute(Map.of("file", "other.json")).getErrorCode());
        assertEquals(ImportRequestsHandler.ERR_INVALID_SELECTION, tool(spec)
                .execute(Map.of("file", "petstore.yaml", "selection", List.of("9"))).getErrorCode());
        assertEquals(ImportRequestsHandler.ERR_INVALID_SELECTION, tool(spec)
                .execute(Map.of("file", "petstore.yaml", "selection", List.of("nope"))).getErrorCode());
        assertEquals(ImportRequestsHandler.ERR_NO_HOST, tool(spec)
                .execute(Map.of("file", "petstore.yaml", "host", "://")).getErrorCode());
        ApiSource hostless = ApiSourceParser.parse("petstore.yaml",
                ApiFixtures.OPENAPI_YAML.replace("https://{env}.example.com/v1", "/v1")).orElseThrow();
        ToolResult result = tool(hostless).execute(Map.of("file", "petstore.yaml"));
        assertEquals(ImportRequestsHandler.ERR_NO_HOST, result.getErrorCode());
        assertTrue(result.getMessage().contains("Ask the user"), result::getMessage);
        assertTrue(added.isEmpty());
    }

    @Test
    void refusesMoreThanTheLimitWithoutASelection() {
        List<ImportedRequest> many = new ArrayList<>();
        for (int i = 1; i <= ImportRequestsHandler.MAX_REQUESTS + 1; i++) {
            many.add(new ImportedRequest(i, String.valueOf(i), "r" + i, "GET", "https", "h", -1, "/" + i,
                    List.of(), List.of(), List.of(), null, ""));
        }
        ApiSource big = new ApiSource(ApiSource.Kind.HAR, "", "1.2", List.of(), List.of(), many, 0,
                java.util.Set.of());
        assertEquals(ImportRequestsHandler.ERR_TOO_MANY,
                tool(big).execute(Map.of("file", "petstore.yaml")).getErrorCode());
        assertTrue(tool(big).execute(Map.of("file", "petstore.yaml", "selection", List.of("1-200"))).isSuccess());
    }

    @Test
    void selectionAcceptsNumbersRangesAndIdsInFileOrder() {
        assertEquals(List.of(1, 2, 3), numbers(List.of("3", "1-2")));
        assertEquals(List.of(1, 4), numbers(List.of("DELETE /pets/{petId}", "listpets")));
        assertEquals(List.of(2), numbers(List.of(2)));
        assertEquals(List.of(1, 2, 3, 4), numbers(null));
        assertThrows(IllegalArgumentException.class, () -> numbers(List.of("0")));
    }

    @Test
    void harReplayKeepsQueriesPortsAndRedirectsAsRecorded() {
        String har = ApiFixtures.HAR.replace("https://shop.example.com", "https://shop.example.com:8443")
                .replace("\"postData\": {\"mimeType\": \"application/json\", \"text\": "
                        + "\"{\\\"sku\\\":\\\"A1\\\"}\"}", "\"x\": 1");
        ApiSource source = ApiSourceParser.parse("shop.har", har).orElseThrow();
        assertTrue(tool(source).execute(Map.of("file", "petstore.yaml")).isSuccess());
        List<Map<?, ?>> samplers = added.stream().filter(a -> "HTTPSamplerProxy".equals(a.get("element_type")))
                .<Map<?, ?>>map(a -> (Map<?, ?>) a.get("config")).toList();
        Map<?, ?> cart = samplers.get(2);
        assertEquals("/api/cart?src=web", cart.get("HTTPSampler.path"), "bodyless POST keeps its query in the URL");
        assertFalse(cart.containsKey("HTTPsampler.Arguments"));
        Map<?, ?> login = samplers.get(3);
        assertEquals(443, login.get("HTTPSampler.port"), "does not inherit 8443 from HTTP Request Defaults");
        assertEquals(false, login.get("HTTPSampler.follow_redirects"), "302 target is its own sampler");
        assertFalse(samplers.get(1).containsKey("HTTPSampler.follow_redirects"));
    }

    @Test
    void stagingArgumentsCarryTheParsedAttachment() {
        StagedArguments staged = (StagedArguments) tool(spec);
        Map<String, Object> args = new HashMap<>(Map.of("file", "petstore.yaml"));
        assertSame(spec, staged.forStaging(args).get(ImportRequestsHandler.SOURCE_ARGUMENT));
        assertFalse(args.containsKey(ImportRequestsHandler.SOURCE_ARGUMENT), "caller's map is not changed");
        Map<String, Object> unknown = Map.of("file", "other");
        assertSame(unknown, staged.forStaging(unknown));
    }

    @Test
    void aFailedAddStopsTheImportAndSaysSo() {
        Tool failing = new ImportRequestsHandler(name -> spec,
                args -> "ThreadGroup".equals(args.get("element_type"))
                        ? ToolResult.ok("New element id: Test Plan/G") : ToolResult.error("add_failed", "boom"),
                () -> (JMeterTreeNode) model.getRoot(), new ElementIdResolver()).tool();
        ToolResult result = failing.execute(Map.of("file", "petstore.yaml"));
        assertEquals(ImportRequestsHandler.ERR_IMPORT_FAILED, result.getErrorCode());
        assertTrue(result.getMessage().contains("boom"), result::getMessage);
    }

    private List<Integer> numbers(Object selection) {
        return ImportRequestsHandler.select(spec, selection).stream().map(ImportedRequest::number).toList();
    }
}
