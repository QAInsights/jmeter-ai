package org.qainsights.jmeter.ai.gui;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Properties;
import org.apache.jmeter.util.JMeterUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.qainsights.jmeter.ai.utils.UserPropertiesWriter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Validation and persistence of the correlation token/pattern lists editor. */
class CorrelationListsDialogTest {

    @TempDir
    Path tempDir;

    @Test
    void should_normalizeCommaAndNewlineSeparatedEntries_when_saving() {
        assertEquals("a,b,c", CorrelationListsDialog.normalizeList("a, b\na,,c\r\n"));
        assertEquals("", CorrelationListsDialog.normalizeList(" , \n"));
        assertEquals("x-1,y_2", CorrelationListsDialog.normalizeList("x-1,y_2"));
    }

    @Test
    void should_acceptValidCustomPatternLines() {
        List<CorrelationListsDialog.CustomLine> out = new ArrayList<>();
        assertNull(CorrelationListsDialog.validateCustoms(
                "orderRef::ORD-[0-9]+\nuuid::\\b[0-9a-f]{8}\\b", out));
        assertEquals(2, out.size());
        assertEquals("orderRef", out.get(0).name());
        assertEquals("\\b[0-9a-f]{8}\\b", out.get(1).regex());
    }

    @Test
    void should_rejectLineWithoutNameRegexSeparator() {
        assertNotNull(CorrelationListsDialog.validateCustoms("just-a-regex", new ArrayList<>()));
        assertNotNull(CorrelationListsDialog.validateCustoms("::regex", new ArrayList<>()));
        assertNotNull(CorrelationListsDialog.validateCustoms("name::", new ArrayList<>()));
    }

    @Test
    void should_rejectRegexThatDoesNotCompile() {
        String error = CorrelationListsDialog.validateCustoms("bad::[unclosed", new ArrayList<>());
        assertNotNull(error);
        assertTrue(error.contains("does not compile"));
    }

    @Test
    void should_capCustomPatternsAtFifty() {
        StringBuilder lines = new StringBuilder();
        for (int i = 1; i <= 51; i++) {
            lines.append("p").append(i).append("::x\n");
        }
        String error = CorrelationListsDialog.validateCustoms(lines.toString(), new ArrayList<>());
        assertNotNull(error);
        assertTrue(error.contains("50"));
    }

    @Test
    void should_rejectDuplicateCustomPatternNames() {
        String error = CorrelationListsDialog.validateCustoms(
                "orderRef::ORD-[0-9]+\nOrderRef::X", new ArrayList<>());
        assertNotNull(error);
        assertTrue(error.contains("already used"));
    }

    @Test
    void should_keepRegexBackslashesIntact_when_savedAndReloaded() throws Exception {
        Path props = tempDir.resolve("user.properties");
        Files.writeString(props, "");
        String regex = "\\b[0-9a-fA-F]{8}-[0-9a-fA-F]{4}\\b";
        String key = "jmeter.ai.correlation.custom.1";
        String previous = JMeterUtils.getJMeterProperties() == null ? null : JMeterUtils.getProperty(key);
        LinkedHashMap<String, String> values = new LinkedHashMap<>();
        values.put(key, "uuid::" + regex);
        try {
            UserPropertiesWriter.apply(props, values);

            // JMeter loads user.properties with java.util.Properties escape processing.
            Properties reloaded = new Properties();
            try (InputStream in = Files.newInputStream(props)) {
                reloaded.load(in);
            }
            assertEquals("uuid::" + regex, reloaded.getProperty(key),
                    "regex backslashes must survive a save and reload unchanged");
        } finally {
            if (JMeterUtils.getJMeterProperties() != null) {
                if (previous == null) {
                    JMeterUtils.getJMeterProperties().remove(key);
                } else {
                    JMeterUtils.setProperty(key, previous);
                }
            }
        }
    }
}
