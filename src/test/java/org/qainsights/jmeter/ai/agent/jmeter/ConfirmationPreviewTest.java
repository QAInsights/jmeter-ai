package org.qainsights.jmeter.ai.agent.jmeter;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.jmeter.config.ConfigTestElement;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.qainsights.jmeter.ai.agent.correlation.CorrelationCandidateStore;
import org.qainsights.jmeter.ai.agent.jmeter.ConfirmationPreview.Preview;
import org.qainsights.jmeter.ai.agent.jmeter.ConfirmationPreview.Row;
import org.qainsights.jmeter.ai.agent.tool.handlers.ImportPlanContentHandler;
import org.qainsights.jmeter.ai.correlation.CorrelationCandidate;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for {@link ConfirmationPreview}: per-tool previews over a
 * constructed tree, stale-id degradation, and the generic fallback.
 */
class ConfirmationPreviewTest {

    @Test
    void parameterizationPreviewNamesCsvAndWarnsAboutDiskChanges() {
        Preview result = preview.describe("parameterize_values", Map.of("element_id", "Test Plan/Users",
                "filename", "data/users.csv", "values", List.of(Map.of("value", "alice", "variableName", "user"))), null);
        assertTrue(result.rows().stream().anyMatch(row -> "CSV file".equals(row.label())
                && "data/users.csv".equals(row.value())));
        assertTrue(result.note().contains("overwrites or appends"));
        assertTrue(result.note().contains("Ctrl+Z does not undo disk changes"));
        assertEquals(ConfirmationPreview.Level.WARN, result.level());
    }

    @Test
    void parameterizationPreviewResolvesScopeAndDescribesCreateOverwriteAndAppend() throws Exception {
        org.apache.jmeter.threads.ThreadGroup tg = new org.apache.jmeter.threads.ThreadGroup();
        tg.setName("CSV users");
        JMeterTreeNode group = new JMeterTreeNode(tg, null);
        wrapperRoot.add(group);
        JMeterTreeNode scope = node("CSV login");
        group.add(scope);
        String id = new ElementIdResolver().idOf(scope);
        Path file = tempDir.resolve("users.csv");
        Map<String, Object> args = Map.of("element_id", id, "filename", file.toString(),
                "values", List.of(Map.of("value", "alice", "variableName", "user")));
        Preview create = preview.describe("parameterize_values", args, wrapperRoot);
        assertTrue(create.rows().stream().anyMatch(row -> row.label().equals("Scope")
                && row.value().contains("CSV login")));
        assertTrue(create.rows().contains(new ConfirmationPreview.Row("Write mode", "Create")));
        assertTrue(create.rows().contains(new ConfirmationPreview.Row("Variables", "alice → user")));
        Files.writeString(file, "id\n1234\n");
        assertTrue(preview.describe("parameterize_values", args, wrapperRoot).rows()
                .contains(new ConfirmationPreview.Row("Write mode", "Overwrite")));
        org.apache.jmeter.config.CSVDataSet csv = new org.apache.jmeter.config.CSVDataSet();
        csv.setProperty("filename", file.toString());
        group.add(new JMeterTreeNode(csv, null));
        assertTrue(preview.describe("parameterize_values", args, wrapperRoot).rows()
                .contains(new ConfirmationPreview.Row("Write mode", "Append columns")));
    }

    @Test
    void parameterizationPreviewHandlesMissingAndMalformedArguments() {
        Preview missing = preview.describe("parameterize_values", Map.of(), null);
        assertTrue(missing.note().contains("Scope not found"));
        assertTrue(missing.rows().contains(new ConfirmationPreview.Row("Variables", "none")));
        assertDoesNotThrow(() -> preview.describe("parameterize_values",
                Map.of("filename", "\u0000", "values", List.of("invalid")), null));
    }

    @TempDir
    Path tempDir;

    private JMeterTreeNode wrapperRoot;

    private static JMeterTreeNode node(String name) {
        ConfigTestElement element = new ConfigTestElement();
        element.setName(name);
        return new JMeterTreeNode(element, null);
    }

    @BeforeEach
    void setUp() {
        wrapperRoot = new JMeterTreeNode();
        JMeterTreeNode testPlan = node("Test Plan");
        JMeterTreeNode threadGroup = node("Thread Group");
        JMeterTreeNode sampler = node("Login Sampler");
        JMeterTreeNode checkout = node("Checkout Controller");
        wrapperRoot.add(testPlan);
        testPlan.add(threadGroup);
        threadGroup.add(sampler);
        threadGroup.add(checkout);
        checkout.add(node("Checkout Sampler"));
        sampler.add(node("HTTP Header Manager"));
        sampler.add(node("CSV Data Set Config"));
        sampler.add(node("Response Assertion"));
        sampler.add(node("Debug PostProcessor"));
        sampler.add(node("Extra Timer"));
    }

    private final ConfirmationPreview preview = new ConfirmationPreview();

    private static Map<String, Object> args(Object... kv) {
        Map<String, Object> args = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            args.put((String) kv[i], kv[i + 1]);
        }
        return args;
    }

    private static String rowValue(Preview p, String label) {
        for (Row row : p.rows()) {
            if (row.label().equals(label)) {
                return row.value();
            }
        }
        return null;
    }

    // --- delete_element ------------------------------------------------------

    @Test
    void deleteWithChildrenAndForceShowsSubtreeSummary() {
        Preview p = preview.describe("delete_element",
                args("element_id", "Test Plan/Thread Group/Login Sampler", "force", "true"), wrapperRoot);

        assertEquals("Delete 'Login Sampler' (ConfigTestElement)?", p.summary());
        assertEquals("5 direct · 5 total", rowValue(p, "Children"));
        assertTrue(rowValue(p, "Child names").contains("HTTP Header Manager"));
        assertTrue(rowValue(p, "Child names").contains("+1 more"));
        assertEquals(ConfirmationPreview.Level.DANGER, p.level());
        assertTrue(p.note().contains("Children"));
    }

    @Test
    void deleteWithChildrenWithoutForceWarnsAboutRejection() {
        Preview p = preview.describe("delete_element",
                args("element_id", "Test Plan/Thread Group/Login Sampler"), wrapperRoot);
        assertEquals(ConfirmationPreview.Level.WARN, p.level());
        assertTrue(p.note().contains("force=true"));
    }

    @Test
    void deleteLeafElementIsPlainInfo() {
        Preview p = preview.describe("delete_element",
                args("element_id", "Test Plan/Thread Group/Checkout Controller/Checkout Sampler"),
                wrapperRoot);
        assertEquals(ConfirmationPreview.Level.INFO, p.level());
        assertNull(rowValue(p, "Children"));
    }

    @Test
    void deleteLeafWithForceIsNotDanger() {
        Preview p = preview.describe("delete_element",
                args("element_id", "Test Plan/Thread Group/Checkout Controller/Checkout Sampler",
                        "force", "true"),
                wrapperRoot);
        // force is meaningless on a leaf: no DANGER note about children
        assertEquals(ConfirmationPreview.Level.INFO, p.level());
        assertFalse(p.note().contains("Children go with it"));
        assertNull(rowValue(p, "Force flag"));
    }

    @Test
    void nullArgsAreTolerated() {
        assertDoesNotThrow(() -> preview.describe("delete_element", null, wrapperRoot));
        assertDoesNotThrow(() -> preview.describe("open_plan", null, wrapperRoot));
        assertDoesNotThrow(() -> preview.describe(ImportPlanContentHandler.IMPORT_PLAN_CONTENT, null, wrapperRoot));
        assertDoesNotThrow(() -> preview.describe("apply_correlation", null, wrapperRoot));
        assertDoesNotThrow(() -> preview.describe("move_element", null, wrapperRoot));
    }

    @Test
    void deleteUnknownIdDegradesHonestly() {
        Preview p = preview.describe("delete_element",
                args("element_id", "Test Plan/Gone"), wrapperRoot);
        assertEquals(ConfirmationPreview.Level.WARN, p.level());
        assertTrue(p.summary().contains("Test Plan/Gone"));
        assertTrue(p.note().contains("may fail"));
        assertTrue(p.rows().isEmpty());
    }

    // --- move_element --------------------------------------------------------

    @Test
    void moveShowsFromAndTo() {
        Preview p = preview.describe("move_element",
                args("element_id", "Test Plan/Thread Group/Checkout Controller/Checkout Sampler",
                        "new_parent_id", "Test Plan/Thread Group"),
                wrapperRoot);

        assertEquals("Move 'Checkout Sampler' to 'Thread Group'?", p.summary());
        assertTrue(rowValue(p, "From").contains("Checkout Controller"));
        assertTrue(rowValue(p, "To").contains("Thread Group"));
        assertEquals("none", rowValue(p, "Children"));
        assertEquals(ConfirmationPreview.Level.INFO, p.level());
    }

    @Test
    void moveWithUnknownParentDegrades() {
        Preview p = preview.describe("move_element",
                args("element_id", "Test Plan/Thread Group/Checkout Controller",
                        "new_parent_id", "Test Plan/Nowhere"),
                wrapperRoot);
        assertEquals(ConfirmationPreview.Level.WARN, p.level());
        assertTrue(p.note().contains("Test Plan/Nowhere"));
    }

    // --- open_plan -----------------------------------------------------------

    @Test
    void openPlanShowsFileDetails() throws Exception {
        Path jmx = Files.writeString(tempDir.resolve("checkout-load.jmx"), "<jmeterTestPlan/>");
        Preview p = preview.describe("open_plan",
                args("file_path", jmx.toString(), "force", "false"), wrapperRoot);

        assertEquals("Open 'checkout-load.jmx', replacing the current plan?", p.summary());
        assertEquals("checkout-load.jmx", rowValue(p, "File"));
        assertTrue(rowValue(p, "Size").endsWith(" B"));
        assertTrue(rowValue(p, "Force flag").startsWith("no"));
        assertEquals(ConfirmationPreview.Level.WARN, p.level());
    }

    @Test
    void openPlanMissingFileSaysUnknown() {
        Preview p = preview.describe("open_plan",
                args("file_path", tempDir.resolve("nope.jmx").toString()), wrapperRoot);
        assertEquals("unknown", rowValue(p, "Size"));
    }

    @Test
    void importPlanContentShowsSizeForceAndReplacementDetails() {
        String content = "<jmeterTestPlan>é</jmeterTestPlan>";
        Preview p = preview.describe(ImportPlanContentHandler.IMPORT_PLAN_CONTENT,
                args("jmx_content", content, "force", true), wrapperRoot);

        assertEquals(content.getBytes(StandardCharsets.UTF_8).length + " B", rowValue(p, "Content"));
        assertTrue(rowValue(p, "Force flag").startsWith("yes"));
        assertEquals("the entire current test plan; the imported plan is unsaved until save_plan",
                rowValue(p, "Replaces"));
        assertEquals(ConfirmationPreview.Level.WARN, p.level());
    }

    // --- apply_correlation ---------------------------------------------------

    @Test
    void correlationCountsSelectedCandidates() {
        var candidate = new org.qainsights.jmeter.ai.correlation.CorrelationCandidate();
        candidate.setParameterName("notTheVariable");
        candidate.setVariableName(" ");
        var store = org.qainsights.jmeter.ai.agent.correlation.CorrelationCandidateStore.get();
        org.qainsights.jmeter.ai.agent.correlation.CorrelationCandidateStore.set(List.of(candidate));
        try {
            Preview p = preview.describe("apply_correlation",
                    args("candidate_ids", List.of("1", "01")), wrapperRoot);
            assertEquals("Apply correlation to 1 candidate?", p.summary());
            assertEquals("1 selected", rowValue(p, "Candidates"));
            assertEquals("${?} (source → 0 targets)", rowValue(p, "Variables"));
            assertEquals(ConfirmationPreview.Level.INFO, p.level());
            Preview invalid = preview.describe("apply_correlation",
                    args("candidate_ids", List.of("1", "2")), wrapperRoot);
            assertEquals(ConfirmationPreview.Level.WARN, invalid.level());
            assertEquals("invalid selection", rowValue(invalid, "Candidates"));
            assertTrue(invalid.note().contains("Deny this request and ask the agent to scan again."));
            assertTrue(invalid.note().contains("'2' is not a valid candidate id"));
            assertTrue(invalid.note().contains("(1-1)"));
        } finally {
            org.qainsights.jmeter.ai.agent.correlation.CorrelationCandidateStore.set(store);
        }
    }

    @Test
    void correlationWithNoCandidatesAsksForAScanWithoutShowingARange() {
        var previous = CorrelationCandidateStore.get();
        CorrelationCandidateStore.set(List.of());
        try {
            for (var selection : List.of(args("candidate_ids", List.of("1")), args("apply_all", true))) {
                Preview p = preview.describe("apply_correlation", selection, wrapperRoot);
                assertEquals(ConfirmationPreview.Level.WARN, p.level());
                assertEquals("No correlation candidates are available", p.summary());
                assertTrue(p.note().contains("ask the agent to scan for correlation candidates first"));
                assertFalse(p.note().contains("1-0"));
            }
        } finally {
            CorrelationCandidateStore.set(previous);
        }
    }

    @Test
    void correlationApplyAll() {
        var previous = CorrelationCandidateStore.get();
        CorrelationCandidateStore.set(List.of(new CorrelationCandidate()));
        try {
            Preview p = preview.describe("apply_correlation", args("apply_all", true), wrapperRoot);
            assertEquals("Apply correlation to all pending candidates?", p.summary());
            assertEquals("all pending", rowValue(p, "Candidates"));
        } finally {
            CorrelationCandidateStore.set(previous);
        }
    }

    // --- fallback / edge cases -------------------------------------------------

    @Test
    void unknownToolGetsGenericArgPreview() {
        Preview p = preview.describe("some_future_tool",
                args("element_id", "Test Plan/Thread Group", "force", "true"), wrapperRoot);
        assertTrue(p.summary().contains("some_future_tool"));
        assertEquals("Test Plan/Thread Group", rowValue(p, "Element"));
        assertEquals(ConfirmationPreview.Level.WARN, p.level());
    }

    @Test
    void nullRootStillProducesPreview() {
        Preview p = preview.describe("delete_element",
                args("element_id", "Test Plan/Thread Group"), null);
        assertEquals(ConfirmationPreview.Level.WARN, p.level());
        assertTrue(p.summary().contains("Test Plan/Thread Group"));
    }

    @Test
    void nullArgsAndToolNameDoNotThrow() {
        assertDoesNotThrow(() -> preview.describe(null, new LinkedHashMap<>(), wrapperRoot));
        Preview p = preview.describe(null, new LinkedHashMap<>(), wrapperRoot);
        assertEquals(ConfirmationPreview.Level.INFO, p.level());
    }
}
