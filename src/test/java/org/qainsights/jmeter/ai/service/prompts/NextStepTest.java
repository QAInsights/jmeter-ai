package org.qainsights.jmeter.ai.service.prompts;

import java.util.List;
import org.apache.jmeter.util.JMeterUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NextStepTest {

    @BeforeEach
    @AfterEach
    void reset() throws java.io.IOException {
        if (JMeterUtils.getJMeterProperties() == null) {
            java.nio.file.Path props = java.nio.file.Files.createTempFile("jmeter", ".properties");
            JMeterUtils.loadJMeterProperties(props.toString());
            java.nio.file.Files.delete(props);
        }
        JMeterUtils.getJMeterProperties().remove(NextStep.ENABLED_KEY);
    }

    @Test
    void takesTheTagOffTheEndOfTheReply() {
        NextStep.Reply reply = NextStep.parse("Added the sampler.\n\n<next>Run it with 5 users</next>\n");
        assertEquals("Added the sampler.", reply.text());
        assertEquals(List.of("Run it with 5 users"), reply.suggestions());
    }

    @Test
    void hidesASuggestionMissingOnlyTheLastClosingBracket() {
        String answer = "• Use Thread Group with Ramp-Up and Constant Throughput Timer for 100 RPS over 10 mins  \n"
                + "• Add Constant Throughput Timer to manage load during ramp-up phase  \n"
                + "• Ensure HTTP Request Defaults set for consistent headers and timeouts";
        String suggestion = "Run it with 5 users and show me the failed samples";
        String response = answer + "  \n\n<next>" + suggestion + "</next  \n";
        assertEquals(new NextStep.Reply(answer, List.of(suggestion)), NextStep.parse(response));
        JMeterUtils.setProperty(NextStep.ENABLED_KEY, "false");
        assertEquals(new NextStep.Reply(answer, List.of()), NextStep.parse(response));
    }

    @Test
    void recoversTruncatedSuggestionsWithPerformanceThresholds() {
        for (String suggestion : List.of("Check p95 < 200 ms and errors <1%", "Use (?<!test) in the extractor")) {
            assertEquals(new NextStep.Reply("Done.", List.of(suggestion)),
                    NextStep.parse("Done.\n<next>" + suggestion + "</next"));
        }
    }

    @Test
    void recoversSuggestionAfterCodeNestedInAList() {
        String answer = "1. Example\n\n   ```xml\n    <sample/>\n    ```";
        assertEquals(new NextStep.Reply(answer, List.of("Run it")),
                NextStep.parse(answer + "\n\n<next>Run it</next"));
    }

    @Test
    void closingFenceMustMatchTheOpeningMarkerAndBeAtLeastAsLong() {
        String tag = "\n<next>Run it</next";
        for (String marker : List.of("````", "~~~~")) {
            String code = "Example:\n" + marker + "xml\n" + marker.substring(1);
            assertEquals(code + tag, NextStep.parse(code + tag).text());
            for (String closing : List.of(marker, marker + marker)) {
                String answer = code + "\n" + closing;
                assertEquals(new NextStep.Reply(answer, List.of("Run it")), NextStep.parse(answer + tag));
            }
        }
    }

    @Test
    void preservesTruncatedXmlExamples() {
        for (String xml : List.of("<next>value</next", "Use <next>value</next", "XML:\n<next><id>5</id></next",
                "XML:\n<next><!-- sample --></next", "XML:\n<next><![CDATA[value]]></next",
                "Example:\n```xml\n<next>value\n```\nClose it with </next",
                "Example:\n```xml\n<next>value</next", "Use <next>value</nextItem> in XML.")) {
            assertEquals(new NextStep.Reply(xml, List.of()), NextStep.parse(xml));
        }
    }

    @Test
    void readsUpToThreeAlternativesAndDropsListMarkersAndDuplicates() {
        NextStep.Reply reply = NextStep.parse("Done.\n<NEXT>\n- Run it\n2. Add  an assertion\nRun it\n* Save\nFourth\n</NEXT>");
        assertEquals(List.of("Run it", "Add an assertion", "Save"), reply.suggestions());
        assertEquals("Done.", reply.text());
    }

    @Test
    void leavesAReplyAloneWhenTheTagIsNotAtTheEnd() {
        String text = "Use <next>x</next> in XML like this.";
        assertEquals(text, NextStep.parse(text).text());
        assertTrue(NextStep.parse(text).suggestions().isEmpty());
        assertEquals("No tag", NextStep.parse("No tag").text());
    }

    @Test
    void leavesAnUnclosedTagAloneSoAnAnswerAboutXmlIsNotCutOff() {
        String text = "Wrap it in <next> and then close the element.";
        assertEquals(text, NextStep.parse(text).text());
        assertTrue(NextStep.parse(text).suggestions().isEmpty());
    }

    @Test
    void handlesCharactersWhoseLowerCaseIsLonger() {
        NextStep.Reply reply = NextStep.parse("\u0130stanbul \u0130\u0130\u0130 done.\n<NEXT>Run it</Next>\n");
        assertEquals("\u0130stanbul \u0130\u0130\u0130 done.", reply.text());
        assertEquals(List.of("Run it"), reply.suggestions());
        NextStep.StreamFilter filter = new NextStep.StreamFilter();
        assertEquals("\u0130\u0130 ok", filter.accept("\u0130\u0130 ok<NE") + filter.accept("XT>Run"));
    }

    @Test
    void streamShowsATagThatTurnsOutToBePartOfTheAnswer() {
        NextStep.StreamFilter filter = new NextStep.StreamFilter();
        StringBuilder shown = new StringBuilder();
        for (String token : List.of("Use <ne", "xt>x</ne", "xt>", " in XML.\n<next>Run", " it</next>\n")) {
            shown.append(filter.accept(token));
        }
        assertEquals("Use <next>x</next> in XML.\n", shown.toString());
    }

    @Test
    void dropsSuggestionsThatStartWithMarkup() {
        NextStep.Reply reply = NextStep.parse("Done.\n<next><html><img src=x>\nRun it</next>");
        assertEquals(List.of("Run it"), reply.suggestions());
    }

    @Test
    void stillHidesTheTagWhenSwitchedOffButOffersNothing() {
        JMeterUtils.setProperty(NextStep.ENABLED_KEY, "false");
        NextStep.Reply reply = NextStep.parse("Done.\n<next>Run it</next>");
        assertEquals("Done.", reply.text());
        assertTrue(reply.suggestions().isEmpty());
        List<String> history = List.of("hello");
        assertSame(history, NextStep.withInstructions(history));
    }

    @Test
    void addsTheInstructionsOnlyToAHistoryEndingWithTheUser() {
        assertTrue(NextStep.withInstructions(List.of("a", "b", "question")).get(2)
                .startsWith("question\n\n[Reply format:"));
        List<String> answered = List.of("a", "b");
        assertSame(answered, NextStep.withInstructions(answered));
    }

    @Test
    void streamNeverShowsTheTagHoweverItIsSplit() {
        String reply = "Use a < b and <b>bold</b>.\n\n<next>Run it with 5 users</next>";
        for (int size = 1; size <= reply.length(); size++) {
            NextStep.StreamFilter filter = new NextStep.StreamFilter();
            StringBuilder shown = new StringBuilder();
            for (int i = 0; i < reply.length(); i += size) {
                shown.append(filter.accept(reply.substring(i, Math.min(reply.length(), i + size))));
            }
            assertEquals("Use a < b and <b>bold</b>.\n\n", shown.toString(), "chunk size " + size);
        }
    }
}
