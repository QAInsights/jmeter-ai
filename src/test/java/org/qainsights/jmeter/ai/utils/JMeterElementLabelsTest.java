package org.qainsights.jmeter.ai.utils;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JMeterElementLabelsTest {
    @Test
    void missingBeanResourcesFallBackToTheClassName() {
        assertEquals("Example Bean", JMeterElementLabels.beanLabel("example.ExampleBean"));
    }

    @Test
    void onlyASuffixProxyIsStrippedFromUnknownElementLabels() {
        assertEquals("Proxy", JMeterElementLabels.forClassName("example.Proxy"));
        assertEquals("Proxy Control", JMeterElementLabels.forClassName("example.ProxyControl"));
        assertEquals("Example", JMeterElementLabels.forClassName("example.ExampleProxy"));
    }
}
