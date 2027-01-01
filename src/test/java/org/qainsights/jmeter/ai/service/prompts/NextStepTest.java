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
    void takesOneTagForEachSuggestionOffTheEndOfTheReply() {
        for (String tags : List.of("<next>Run it with 5 users</next>\n<next>Add an assertion</next>",
                "<next>Run it with 5 users</next>\r\n\r\n  <NEXT>Add an assertion</NEXT>\n",
                "<next>Run it with 5 users</next>\n<next>Add an assertion</next")) {
            assertEquals(new NextStep.Reply("Done.", List.of("Run it with 5 users", "Add an assertion")),
                    NextStep.parse("Done.\n\n" + tags), tags);
        }
    }

    @Test
    void keepsTheFirstThreeSuggestionsAcrossTagsWithoutDuplicates() {
        NextStep.Reply reply = NextStep.parse("<next>One\nTwo</next>\n<next>One</next>\n"
                + "<next>Three</next>\n<next>Four</next>");
        assertEquals(new NextStep.Reply("", List.of("One", "Two", "Three")), reply);
    }

    @Test
    void keepsEarlierTagsThatBelongToTheAnswer() {
        for (String answer : List.of("Use <next>x</next>", "<next>x</next> is the element.",
                "<next>x</next>\nThat is the element.", "XML:\n<next><id>5</id></next>",
                "```xml\n<next>5</next>\n```")) {
            assertEquals(new NextStep.Reply(answer, List.of("Run it")),
                    NextStep.parse(answer + "\n<next>Run it</next>"), answer);
        }
        assertEquals(new NextStep.Reply("<next>A</next>", List.of("B")),
                NextStep.parse("<next>A</next> <next>B</next>"));
    }

    @Test
    void keepsTextWhenTheAnswerMentionsAClosingTag() {
        String answer = "<next>value</next>\nClose it with </next>";
        assertEquals(new NextStep.Reply(answer, List.of("Run it")),
                NextStep.parse(answer + "\n<next>Run it</next>"));
    }

    @Test
    void keepsTagsInsideCodeBlocks() {
        for (String answer : List.of("XML example:\n\n    <next>5</next>", "Example:\n```xml\n<next>5</next>",
                "1. Example\n\n   ~~~\n   <next>5</next>")) {
            assertEquals(new NextStep.Reply(answer, List.of("Run it")),
                    NextStep.parse(answer + "\n\n<next>Run it</next>"), answer);
        }
    }

    @Test
    void readsTagsSeparatedByAnyLineBreak() {
        assertEquals(new NextStep.Reply("Done.", List.of("Run it", "Save")),
                NextStep.parse("Done.\u2028<next>Run it</next>\u2028<next>Save</next>"));
        assertStreams("Done.\u2028", "Done.\u2028<next>Run it</next>\u2028<next>Save</next>");
    }

    @Test
    void streamPairsAClosingTagWithTheNearestOpeningTag() {
        String code = "Example:\n```xml\n<next>\n```\n";
        assertStreams(code, code + "<next>Run it</next>\n<next>Save</next>");
        assertStreams("Type <next> here.\n", "Type <next> here.\n<next>A</next>\n<next>B</next>");
    }

    @Test
    void streamShowsTagsInsideCodeBlocksAsParseDoes() {
        for (String answer : List.of("XML example:\n\n    <next>5</next>", "Example:\n```xml\n<next>5</next>",
                "1. Example\n\n   ~~~\n   <next>5</next>")) {
            String reply = answer + "\n\n<next>Run it</next>";
            assertEquals(answer, NextStep.parse(reply).text());
            assertStreams(answer + "\n\n", reply);
        }
    }

    @Test
    void tagsMayBeIndentedWithSpacesOrTabs() {
        for (String indent : List.of("  ", "\t")) {
            String reply = "Done.\n" + indent + "<next>Run it</next>\n" + indent + "<next>Save</next>";
            assertEquals(new NextStep.Reply("Done.", List.of("Run it", "Save")), NextStep.parse(reply));
            assertStreams("Done.\n" + indent, reply);
        }
    }

    @Test
    void streamExtendsARunOnlyToATagThatStartsItsLine() {
        String answer = "<next>x</next>\n\u3000";
        assertEquals(new NextStep.Reply("<next>x</next>", List.of("Run it")),
                NextStep.parse(answer + "<next>Run it</next>"));
        assertStreams(answer, answer + "<next>Run it</next>");
    }

    @Test
    void hidesEveryTagWhenSwitchedOff() {
        JMeterUtils.setProperty(NextStep.ENABLED_KEY, "false");
        assertEquals(new NextStep.Reply("Done.", List.of()),
                NextStep.parse("Done.\n<next>Run it</next>\n<next>Save</next>"));
    }

    @Test
    void streamNeverShowsConsecutiveTagsHoweverTheyAreSplit() {
        assertStreams("Done.\n", "Done.\n<next>Run it</next>\n<next>Add an assertion</next>\n\n<next>Save</next>\n");
        assertStreams("", "<next>Run it</next>\r\n  <next>Save</next>");
    }

    @Test
    void streamShowsTagsThatBelongToTheAnswerHoweverTheyAreSplit() {
        for (String answer : List.of("<next>x</next>\n<next>y</next>\nThose are the elements.\n",
                "Use <next>x</next>\n", "XML:\n<next><id>5</id></next>\n",
                "<next>x</next>\n<nextItem/>\n", "<next>x</next> ")) {
            assertStreams(answer, answer + "<next>Run it</next>");
        }
    }

    private static void assertStreams(String expected, String reply) {
        for (int size = 1; size <= reply.length(); size++) {
            NextStep.StreamFilter filter = new NextStep.StreamFilter();
            StringBuilder shown = new StringBuilder();
            for (int i = 0; i < reply.length(); i += size) {
                shown.append(filter.accept(reply.substring(i, Math.min(reply.length(), i + size))));
            }
            assertEquals(expected, shown.toString(), "chunk size " + size + " of " + reply);
        }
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
