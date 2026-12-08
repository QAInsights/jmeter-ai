package org.qainsights.jmeter.ai.service.firstrun;

import org.apache.jmeter.util.JMeterUtils;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FirstRunTargetTest {

    @BeforeAll
    static void initJMeter() {
        if (JMeterUtils.getJMeterProperties() == null) {
            JMeterUtils.loadJMeterProperties("nonexistent.properties");
        }
    }

    @Test
    void demoTargetDefaultsToJmeterAiAndSupportsPropertyOverride() {
        FirstRunTarget defaultDemo = FirstRunTarget.demoTarget();
        assertEquals(FirstRunTarget.Kind.DEMO, defaultDemo.kind());
        assertEquals("https", defaultDemo.protocol());
        assertEquals("jmeter.ai", defaultDemo.host());
        assertEquals(-1, defaultDemo.port());
        assertEquals("/", defaultDemo.path());
        assertEquals("https://jmeter.ai/", defaultDemo.displayUrl());

        String previous = JMeterUtils.getProperty(FirstRunTarget.DEMO_URL_PROPERTY);
        JMeterUtils.setProperty(FirstRunTarget.DEMO_URL_PROPERTY, "http://127.0.0.1:8080/health");
        try {
            FirstRunTarget overridden = FirstRunTarget.demoTarget();
            assertEquals(FirstRunTarget.Kind.DEMO, overridden.kind());
            assertEquals("http", overridden.protocol());
            assertEquals("127.0.0.1", overridden.host());
            assertEquals(8080, overridden.port());
            assertEquals("/health", overridden.path());
        } finally {
            if (previous == null) {
                JMeterUtils.getJMeterProperties().remove(FirstRunTarget.DEMO_URL_PROPERTY);
            } else {
                JMeterUtils.setProperty(FirstRunTarget.DEMO_URL_PROPERTY, previous);
            }
        }
    }

    @Test
    void parsesValidHttpAndHttpsUrlsAndInfersHttpsScheme() {
        var https = FirstRunTarget.parseCustomUrl("https://api.example.com/v1/items?limit=10");
        assertTrue(https.isValid());
        assertEquals("https", https.target().protocol());
        assertEquals("api.example.com", https.target().host());
        assertEquals(-1, https.target().port());
        assertEquals("/v1/items?limit=10", https.target().path());

        var inferred = FirstRunTarget.parseCustomUrl("example.org");
        assertTrue(inferred.isValid());
        assertEquals("https", inferred.target().protocol());
        assertEquals("example.org", inferred.target().host());
        assertEquals("/", inferred.target().path());
        assertEquals("https://example.org/", inferred.target().displayUrl());

        var localhostPort = FirstRunTarget.parseCustomUrl("http://localhost:9090/ping");
        assertTrue(localhostPort.isValid());
        assertEquals("http", localhostPort.target().protocol());
        assertEquals("localhost", localhostPort.target().host());
        assertEquals(9090, localhostPort.target().port());
        assertEquals("/ping", localhostPort.target().path());
    }

    @Test
    void rejectsUnsafeOrMalformedUrls() {
        for (String bad : new String[] {
                "",
                "   ",
                "file:///etc/passwd",
                "javascript:alert(1)",
                "ftp://example.com/file",
                "//example.com/path",
                "https://user:pass@example.com/",
                "https://example.com/with space",
                "https://example.com:99999/test",
                "not-a-domain",
                "https://example..com/"
        }) {
            var res = FirstRunTarget.parseCustomUrl(bad);
            assertFalse(res.isValid(), "Should reject: " + bad);
            assertNotNull(res.error());
            assertFalse(res.error().isBlank());
        }
    }
}
