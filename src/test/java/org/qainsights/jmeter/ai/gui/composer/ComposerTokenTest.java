package org.qainsights.jmeter.ai.gui.composer;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ComposerTokenTest {

    @Test
    void elementTypesMapToMeaningfulVectorIcons() {
        assertEquals("globe", ComposerToken.iconForType("HTTP Request"));
        assertEquals("users", ComposerToken.iconForType("Thread Group"));
        assertEquals("circlecheck", ComposerToken.iconForType("Response Assertion"));
        assertEquals("code", ComposerToken.iconForType("JSR223 PostProcessor"));
        assertEquals("sheet", ComposerToken.iconForType("CSV Data Set"));
        assertEquals("timer", ComposerToken.iconForType("Constant Timer"));
        assertEquals("chartcolumn", ComposerToken.iconForType("Summary Report"));
        assertEquals("clipboardlist", ComposerToken.iconForType("Test Plan"));
        assertEquals("atsign", ComposerToken.iconForType("Custom Element"));
    }
}
