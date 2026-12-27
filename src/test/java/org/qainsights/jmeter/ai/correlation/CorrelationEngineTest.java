package org.qainsights.jmeter.ai.correlation;

import org.apache.jmeter.protocol.http.sampler.HTTPSamplerProxy;
import org.apache.jmeter.protocol.http.util.HTTPArgument;
import org.apache.jmeter.samplers.AbstractSampler;
import org.apache.jmeter.samplers.SampleResult;
import org.apache.jmeter.util.JMeterUtils;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for the GUI-free parts of {@link CorrelationEngine}: JTL parsing,
 * candidate detection, cross-referencing against later samplers, and regex/variable
 * generation. No embedded engine run or {@code GuiPackage} is required.
 */
class CorrelationEngineTest {

    private final CorrelationEngine engine = new CorrelationEngine();

    @Test
    void cancelBeforeRunPreventsSetupAndJtlReads() {
        engine.cancel();
        assertThrows(CancellationException.class, engine::runAndCorrelate);
        assertThrows(CancellationException.class, () -> engine.parseJtl(Path.of("missing.jtl")));
    }

    @BeforeAll
    static void initJMeterProperties() {
        if (JMeterUtils.getJMeterProperties() == null) {
            JMeterUtils.loadJMeterProperties("nonexistent.properties");
        }
    }

    // ---------------------------------------------------------------- helpers

    private static HTTPSamplerProxy http(String name, String path, String... nameValuePairs) {
        HTTPSamplerProxy s = new HTTPSamplerProxy();
        s.setName(name);
        s.setPath(path);
        for (int i = 0; i + 1 < nameValuePairs.length; i += 2) {
            s.getArguments().addArgument(new HTTPArgument(nameValuePairs[i], nameValuePairs[i + 1]));
        }
        return s;
    }

    private static SampleResult result(String label, String body, String responseHeaders) {
        SampleResult r = new SampleResult();
        r.setSampleLabel(label);
        r.setResponseData(body, StandardCharsets.UTF_8.name());
        r.setResponseHeaders(responseHeaders);
        return r;
    }

    private static CorrelationCandidate candidate(String param, String value, int sourceIndex, String location) {
        CorrelationCandidate c = new CorrelationCandidate();
        c.setParameterName(param);
        c.setSampleValue(value);
        c.setSourceSamplerName("src");
        c.setSourceSamplerIndex(sourceIndex);
        c.setSourceLocation(location);
        return c;
    }

    private static CorrelationCandidate single(List<CorrelationCandidate> list) {
        assertEquals(1, list.size(), () -> "expected exactly one candidate, got " + list.size());
        return list.get(0);
    }

    // ---------------------------------------------------------------- parseJtl

    @Nested
    class ParseJtl {

        @TempDir
        Path tmp;

        private Path write(String name, String content) throws IOException {
            Path p = tmp.resolve(name);
            Files.write(p, content.getBytes(StandardCharsets.UTF_8));
            return p;
        }

        @Test
        void emptyFileThrows() throws IOException {
            Path p = write("empty.jtl", "   \n");
            IOException ex = assertThrows(IOException.class, () -> engine.parseJtl(p));
            assertEquals("JTL file is empty", ex.getMessage());
        }

        @Test
        void csvFileThrows() throws IOException {
            Path p = write("results.jtl", "timeStamp,elapsed,label,responseCode\n1,2,Login,200\n");
            IOException ex = assertThrows(IOException.class, () -> engine.parseJtl(p));
            assertEquals("JTL file is not XML. CSV JTL files are not supported.", ex.getMessage());
        }

        @Test
        void mapsElementsToSampleResultFieldsAndSortsByTimestamp() throws Exception {
            String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                    + "<testResults version=\"1.2\">\n"
                    + "<httpSample ts=\"2000\" lb=\"Second\">\n"
                    + "  <responseHeader>HTTP/1.1 200 OK\nContent-Type: text/html</responseHeader>\n"
                    + "  <requestHeader>Cookie: a=b</requestHeader>\n"
                    + "  <responseData>second-body</responseData>\n"
                    + "  <samplerData>POST data: x=y</samplerData>\n"
                    + "  <java.net.URL>http://example.com/second</java.net.URL>\n"
                    + "</httpSample>\n"
                    + "<httpSample ts=\"1000\" lb=\"First\" url=\"http://example.com/first\">\n"
                    + "  <responseHeader>Set-Cookie: JSESSIONID=abc123</responseHeader>\n"
                    + "  <responseData>first-body</responseData>\n"
                    + "  <queryString>q=1</queryString>\n"
                    + "</httpSample>\n"
                    + "</testResults>\n";
            List<SampleResult> results = engine.parseJtl(write("ok.jtl", xml));

            assertEquals(2, results.size());
            SampleResult first = results.get(0);
            SampleResult second = results.get(1);

            assertEquals("First", first.getSampleLabel());
            assertEquals(1000L, first.getTimeStamp());
            assertEquals("first-body", first.getResponseDataAsString());
            assertEquals("Set-Cookie: JSESSIONID=abc123", first.getResponseHeaders());
            assertEquals("q=1", first.getSamplerData());
            assertEquals("http://example.com/first", first.getUrlAsString());
            assertTrue(first.isSuccessful());

            assertEquals("Second", second.getSampleLabel());
            assertEquals(2000L, second.getTimeStamp());
            assertEquals("second-body", second.getResponseDataAsString());
            assertEquals("HTTP/1.1 200 OK\nContent-Type: text/html", second.getResponseHeaders());
            assertEquals("Cookie: a=b", second.getRequestHeaders());
            assertEquals("POST data: x=y", second.getSamplerData());
            assertEquals("http://example.com/second", second.getUrlAsString());
        }

        @Test
        void nestedSubSamplesAreFoldedIntoParent() throws Exception {
            String xml = "<testResults version=\"1.2\">\n"
                    + "<httpSample ts=\"1\" lb=\"Parent\">\n"
                    + "  <httpSample ts=\"2\" lb=\"Child\">\n"
                    + "    <responseData>child-body</responseData>\n"
                    + "  </httpSample>\n"
                    + "  <responseData>parent-body</responseData>\n"
                    + "</httpSample>\n"
                    + "</testResults>";
            List<SampleResult> results = engine.parseJtl(write("nested.jtl", xml));

            assertEquals(1, results.size());
            assertEquals("Parent", results.get(0).getSampleLabel());
            assertEquals("parent-body", results.get(0).getResponseDataAsString());
        }

        @Test
        void nonNumericTimestampFallsBackToZero() throws Exception {
            String xml = "<testResults version=\"1.2\">\n"
                    + "<sample ts=\"later\" lb=\"Bad\"><responseData>b</responseData></sample>\n"
                    + "<sample ts=\"5\" lb=\"Good\"><responseData>g</responseData></sample>\n"
                    + "</testResults>";
            List<SampleResult> results = engine.parseJtl(write("ts.jtl", xml));

            assertEquals(2, results.size());
            assertEquals("Bad", results.get(0).getSampleLabel());
            assertEquals(0L, results.get(0).getTimeStamp());
            assertEquals("Good", results.get(1).getSampleLabel());
        }

        @Test
        void externalEntityIsNotResolved() throws Exception {
            Path secret = write("secret.txt", "TOP-SECRET");
            String xml = "<?xml version=\"1.0\"?>\n"
                    + "<!DOCTYPE testResults [<!ENTITY xxe SYSTEM \"" + secret.toUri() + "\">]>\n"
                    + "<testResults version=\"1.2\">\n"
                    + "<httpSample ts=\"1\" lb=\"X\"><responseData>&xxe;</responseData></httpSample>\n"
                    + "</testResults>";
            Path p = write("xxe.jtl", xml);

            try {
                List<SampleResult> results = engine.parseJtl(p);
                for (SampleResult r : results) {
                    assertFalse(r.getResponseDataAsString().contains("TOP-SECRET"),
                            "external entity must not be expanded");
                }
            } catch (Exception rejected) {
                assertFalse(String.valueOf(rejected.getMessage()).contains("TOP-SECRET"));
            }
        }
    }

    // --------------------------------------------------------- detectCandidates

    @Nested
    class DetectCandidates {

        @Test
        void setCookieHeaderWithKnownTokenIsDetected() {
            List<AbstractSampler> samplers = Collections.singletonList(http("Login", "/login"));
            SampleResult r = result("Login", "", "HTTP/1.1 200 OK\nSet-Cookie: JSESSIONID=A1B2C3D4; Path=/\nContent-Type: text/html");

            CorrelationCandidate c = single(engine.detectCandidates(samplers, Collections.singletonList(r)));
            assertEquals("JSESSIONID", c.getParameterName());
            assertEquals("A1B2C3D4", c.getSampleValue());
            assertEquals("Login", c.getSourceSamplerName());
            assertEquals(0, c.getSourceSamplerIndex());
            assertEquals("Response Header: Set-Cookie", c.getSourceLocation());
        }

        @Test
        void setCookieWithUnknownTokenIsIgnored() {
            List<AbstractSampler> samplers = Collections.singletonList(http("Login", "/login"));
            SampleResult r = result("Login", "", "Set-Cookie: tracking_pref=abcdef; Path=/");

            assertTrue(engine.detectCandidates(samplers, Collections.singletonList(r)).isEmpty());
        }

        @Test
        void jsonBodyTokenIsDetected() {
            List<AbstractSampler> samplers = Collections.singletonList(http("Auth", "/auth"));
            SampleResult r = result("Auth", "{\"access_token\": \"tok-9f8e7d\", \"expires\": 3600}", null);

            CorrelationCandidate c = single(engine.detectCandidates(samplers, Collections.singletonList(r)));
            assertEquals("access_token", c.getParameterName());
            assertEquals("tok-9f8e7d", c.getSampleValue());
            assertEquals("Response Body (JSON)", c.getSourceLocation());
        }

        @Test
        void hiddenInputIsDetectedOnceEvenIfTokenMatchesMultiplePatterns() {
            List<AbstractSampler> samplers = Collections.singletonList(http("Form", "/form"));
            String body = "<form><input type=\"hidden\" name=\"_token\" value=\"xyz789\"/>"
                    + "<input type=\"hidden\" name=\"_token\" value=\"xyz789\"/></form>";
            SampleResult r = result("Form", body, null);

            List<CorrelationCandidate> found = engine.detectCandidates(samplers, Collections.singletonList(r));
            assertEquals(1, found.size(), "same token+location on same sampler must be deduplicated");
            CorrelationCandidate c = found.get(0);
            assertEquals("_token", c.getParameterName());
            assertEquals("xyz789", c.getSampleValue());
            assertEquals("Response Body (hidden input)", c.getSourceLocation());
        }

        @Test
        void urlPathAndFormValuesAreDetectedWithDistinctLocations() {
            List<AbstractSampler> samplers = Collections.singletonList(http("Home", "/"));
            String body = "<a href=\"/cart;jsessionid=PATHVAL1\">cart</a><a href=\"/next?state=FORMVAL2&amp;next=1\">";
            SampleResult r = result("Home", body, null);

            List<CorrelationCandidate> found = engine.detectCandidates(samplers, Collections.singletonList(r));
            CorrelationCandidate path = found.stream()
                    .filter(c -> "jsessionid".equals(c.getParameterName()) && c.getSourceLocation().contains("URL path"))
                    .findFirst().orElseThrow();
            CorrelationCandidate form = found.stream()
                    .filter(c -> "state".equals(c.getParameterName()) && c.getSourceLocation().contains("form"))
                    .findFirst().orElseThrow();
            assertEquals("PATHVAL1", path.getSampleValue());
            assertEquals("jsessionid", path.getParameterName());
            assertEquals("FORMVAL2", form.getSampleValue());
            assertEquals("state", form.getParameterName());
        }

        @Test
        void acceptsNumericDynamicIdsAndCodesWhileRejectingShortExcludedAndStaticNumbers() {
            List<AbstractSampler> samplers = Collections.singletonList(http("Api", "/api"));
            String body = "{\"id\": 42, \"cartId\": 987654, \"code\": \"123456\", "
                    + "\"statusCode\": 200, \"price\": 19.99, \"count\": 5, \"zeroId\": 0, "
                    + "\"state\": \"ab\", \"nonce\": \"null\", \"csrf\": \"ok-value\"}";
            SampleResult r = result("Api", body, null);

            List<CorrelationCandidate> found = engine.detectCandidates(samplers, Collections.singletonList(r));
            assertEquals(4, found.size(), "expected id, cartId, code, and csrf");
            assertEquals("id", found.get(0).getParameterName());
            assertEquals("42", found.get(0).getSampleValue());
            assertEquals("json", found.get(0).getExtractorType());
            assertEquals("$.id", found.get(0).getExtractionPattern());

            assertEquals("cartId", found.get(1).getParameterName());
            assertEquals("987654", found.get(1).getSampleValue());
            assertEquals("$.cartId", found.get(1).getExtractionPattern());

            assertEquals("code", found.get(2).getParameterName());
            assertEquals("123456", found.get(2).getSampleValue());
            assertEquals("$.code", found.get(2).getExtractionPattern());

            assertEquals("csrf", found.get(3).getParameterName());
            assertEquals("ok-value", found.get(3).getSampleValue());
            assertEquals("$.csrf", found.get(3).getExtractionPattern());
        }

        @Test
        void detectsBuiltInUuidJwtHexPatternsAndDynamicResponseHeadersWithoutConfig() {
            List<AbstractSampler> samplers = Collections.singletonList(http("Checkout", "/checkout"));
            String uuid = "550e8400-e29b-41d4-a716-446655440000";
            String jwt = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJ1c2VyMSJ9.abcDEF123456";
            String hex = "a1b2c3d4e5f60718293a";
            String body = "order=" + uuid + " payload=" + jwt + " digest=" + hex;
            String headers = "HTTP/1.1 200 OK\nX-Checkout-Ticket: tkt_live_987\nContent-Type: text/plain";
            SampleResult r = result("Checkout", body, headers);

            List<CorrelationCandidate> found = engine.detectCandidates(samplers, Collections.singletonList(r));
            assertTrue(found.stream().anyMatch(c -> "X-Checkout-Ticket".equals(c.getParameterName())
                    && "tkt_live_987".equals(c.getSampleValue())
                    && "Response Header: X-Checkout-Ticket".equals(c.getSourceLocation())));
            assertTrue(found.stream().anyMatch(c -> "uuid".equals(c.getParameterName())
                    && uuid.equals(c.getSampleValue())));
            assertTrue(found.stream().anyMatch(c -> "jwt".equals(c.getParameterName())
                    && jwt.equals(c.getSampleValue())));
            assertTrue(found.stream().anyMatch(c -> "hex".equals(c.getParameterName())
                    && hex.equals(c.getSampleValue())));
        }

        @Test
        void rejectsNegativeNumericIdsAndHandlesEdgeCasesFromReview() {
            List<AbstractSampler> samplers = Collections.singletonList(http("Edge", "/edge"));
            String jwtEndingInDash = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJ1c2VyMSJ9.abcDEF12345-";
            StringBuilder arr = new StringBuilder("[");
            for (int i = 0; i < 25; i++) {
                if (i > 0) arr.append(',');
                arr.append(i == 24 ? "{\"orderId\": 99924}" : "{\"name\": \"item" + i + "\"}");
            }
            arr.append("]");
            String jsonBody = "{\"id\": -123, \"redirect\": \"/cart;jsessionid=PATHVAL9?state=FORMVAL9\", "
                    + "\"note\": \"tok=" + jwtEndingInDash + "\", \"items\": " + arr + "}";

            List<CorrelationCandidate> found = engine.detectCandidates(samplers,
                    Collections.singletonList(result("Edge", jsonBody, null)));

            assertFalse(found.stream().anyMatch(c -> "id".equals(c.getParameterName())),
                    "negative numeric id must be rejected");
            assertTrue(found.stream().anyMatch(c -> "orderId".equals(c.getParameterName())
                    && "99924".equals(c.getSampleValue())
                    && "$.items[24].orderId".equals(c.getExtractionPattern())),
                    "array items beyond index 20 must be detected");
            assertTrue(found.stream().anyMatch(c -> "jsessionid".equals(c.getParameterName())
                    && "PATHVAL9".equals(c.getSampleValue())),
                    "URL path token inside JSON string must be detected");
            assertTrue(found.stream().anyMatch(c -> "jwt".equals(c.getParameterName())
                    && jwtEndingInDash.equals(c.getSampleValue())),
                    "JWT ending in '-' must be matched intact");

            // Value-before-name hidden input must generate a working extractor pattern
            String html = "<input type=\"hidden\" value=\"VAL_FIRST_99\" name=\"_token\" />";
            List<CorrelationCandidate> htmlFound = engine.detectCandidates(samplers,
                    Collections.singletonList(result("Edge", html, null)));
            CorrelationCandidate hidden = single(htmlFound);
            engine.generatePattern(hidden);
            Matcher m = Pattern.compile(hidden.getExtractionPattern()).matcher(html);
            assertTrue(m.find(), "value-first hidden input pattern must match its source HTML");
            assertEquals("VAL_FIRST_99", m.group(1));
        }

        @Test
        void resultMatchedToSamplerByLabelNotPosition() {
            List<AbstractSampler> samplers = Arrays.asList(http("First", "/1"), http("Second", "/2"));
            SampleResult r = result("Second", "{\"csrf\": \"abcdef\"}", null);

            CorrelationCandidate c = single(engine.detectCandidates(samplers, Collections.singletonList(r)));
            assertEquals("Second", c.getSourceSamplerName());
            assertEquals(1, c.getSourceSamplerIndex());
        }

        @Test
        void unknownLabelFallsBackToResultIndexAndOutOfRangeIsSkipped() {
            List<AbstractSampler> samplers = Collections.singletonList(http("Only", "/only"));
            SampleResult inRange = result("does-not-exist", "{\"csrf\": \"abcdef\"}", null);
            SampleResult outOfRange = result("also-missing", "{\"csrf\": \"ghijkl\"}", null);

            List<CorrelationCandidate> found = engine.detectCandidates(samplers, Arrays.asList(inRange, outOfRange));
            CorrelationCandidate c = single(found);
            assertEquals("Only", c.getSourceSamplerName());
            assertEquals("abcdef", c.getSampleValue());
        }
    }

    // ----------------------------------------------------------- crossReference

    @Nested
    class CrossReference {

        @Test
        void matchesLaterSamplerByArgumentName() {
            List<AbstractSampler> samplers = Arrays.asList(
                    http("Login", "/login"),
                    http("Submit", "/submit", "CSRF", "placeholder"));
            CorrelationCandidate c = candidate("csrf", "abc", 0, "Response Body (JSON)");

            engine.crossReference(Collections.singletonList(c), samplers);

            assertEquals(Collections.singletonList("Submit"), c.getTargetSamplerNames());
            assertEquals(Collections.singletonList(1), c.getTargetSamplerIndices());
        }

        @Test
        void matchesArgumentValueContainingSampleValueOnlyWhenLongerThanFive() {
            List<AbstractSampler> samplers = Arrays.asList(
                    http("Src", "/src"),
                    http("Long", "/x", "other", "prefix-ABCDEF-suffix"),
                    http("Short", "/y", "other", "prefix-ABCDE-suffix"));
            CorrelationCandidate longValue = candidate("tok", "ABCDEF", 0, "Response Body (form)");
            CorrelationCandidate shortValue = candidate("tok", "ABCDE", 0, "Response Body (form)");

            engine.crossReference(Arrays.asList(longValue, shortValue), samplers);

            assertEquals(Collections.singletonList("Long"), longValue.getTargetSamplerNames());
            assertTrue(shortValue.getTargetSamplerNames().isEmpty(), "5-char values must not match by substring");
        }

        @Test
        void matchesSampleValueInPath() {
            List<AbstractSampler> samplers = Arrays.asList(
                    http("Src", "/src"),
                    http("Detail", "/items;jsessionid=SESS-42-XYZ/detail"));
            CorrelationCandidate c = candidate("jsessionid", "SESS-42-XYZ", 0, "Response Body (URL path)");

            engine.crossReference(Collections.singletonList(c), samplers);

            assertEquals(Collections.singletonList("Detail"), c.getTargetSamplerNames());
        }

        @Test
        void ignoresSamplersAtOrBeforeSourceAndUnrelatedSamplers() {
            List<AbstractSampler> samplers = Arrays.asList(
                    http("Earlier", "/e", "csrf", "abcdef"),
                    http("Source", "/s", "csrf", "abcdef"),
                    http("Unrelated", "/u", "foo", "bar"));
            CorrelationCandidate c = candidate("csrf", "abcdef", 1, "Response Body (JSON)");

            engine.crossReference(Collections.singletonList(c), samplers);

            assertTrue(c.getTargetSamplerNames().isEmpty());
            assertEquals(0, c.getUsageCount());
        }
    }

    // ---------------------------------------------------------- generatePattern

    @Nested
    class GeneratePattern {

        private String patternFor(String param, String location) {
            CorrelationCandidate c = candidate(param, "v", 0, location);
            engine.generatePattern(c);
            assertEquals("regex", c.getExtractorType());
            return c.getExtractionPattern();
        }

        private String firstGroup(String regex, String body) {
            Matcher m = Pattern.compile(regex).matcher(body);
            assertTrue(m.find(), () -> "pattern " + regex + " did not match " + body);
            return m.group(1);
        }

        @Test
        void setCookiePattern() {
            String p = patternFor("JSESSIONID", "Response Header: Set-Cookie");
            assertEquals("(?i)Set-Cookie:\\s*_*JSESSIONID=([^;\\r\\n]+)", p);
            assertEquals("A1B2", firstGroup(p, "HTTP/1.1 200\nSet-Cookie: jsessionid=A1B2; Path=/"));
            assertEquals("A1B2", firstGroup(p, "HTTP/1.1 200\nSet-Cookie: jsessionid=A1B2\nContent-Type: text/html"));
        }

        @Test
        void hiddenInputPatternToleratesNewlinesAndLeadingUnderscores() {
            String p = patternFor("__token", "Response Body (hidden input)");
            assertEquals("(?is)<input[^>]*?name=[\"']_*token[\"'][^>]*?value=[\"']([^\"']+)[\"']", p);
            assertEquals("xyz789", firstGroup(p, "<input type='hidden'\n name=\"_TOKEN\"\n value=\"xyz789\">"));
        }

        @Test
        void jsonPattern() {
            String p = patternFor("access_token", "Response Body (JSON)");
            assertEquals("(?i)\"_*access_token\"\\s*:\\s*\"([^\"]+)\"", p);
            assertEquals("tok-1", firstGroup(p, "{\"Access_Token\" : \"tok-1\"}"));
        }

        @Test
        void urlPathPattern() {
            String p = patternFor("jsessionid", "Response Body (URL path)");
            assertEquals("(?i);_*jsessionid=([^;/?#\"'<>\\s]+)", p);
            assertEquals("S1", firstGroup(p, "<a href=\"/a;JSESSIONID=S1?x=1\">"));
        }

        @Test
        void defaultFormPatternAndNullLocation() {
            String form = patternFor("state", "Response Body (form)");
            assertEquals("(?i)_*state=([^&;\"'<>\\s]+)", form);
            assertEquals("FORMVAL2", firstGroup(form, "next=1&state=FORMVAL2&z=3"));

            assertEquals("(?i)_*state=([^&;\"'<>\\s]+)", patternFor("state", null));
        }

        @Test
        void regexMetacharactersInNameAreEscaped() {
            String p = patternFor("a.b[c]", "Response Body (JSON)");
            assertEquals("(?i)\"_*a\\.b\\[c\\]\"\\s*:\\s*\"([^\"]+)\"", p);
            assertEquals("val", firstGroup(p, "{\"a.b[c]\":\"val\"}"));
            assertFalse(Pattern.compile(p).matcher("{\"aXbc\":\"val\"}").find(), "dot must be literal");
        }

        @Test
        void variableNameIsDerivedFromParameterName() {
            CorrelationCandidate c = candidate("__Source.Page-ID__", "v", 0, "Response Body (form)");
            engine.generatePattern(c);
            assertEquals("source_page_id", c.getVariableName());
        }
    }

    // ------------------------------------------------ escapeRegex / toVarName

    @Test
    void escapeRegexEscapesMetacharactersOnly() {
        assertEquals("plain_name-1", CorrelationEngine.escapeRegex("plain_name-1"));
        assertEquals("\\\\\\[\\]\\(\\)\\{\\}\\.\\*\\+\\?\\^\\$\\|", CorrelationEngine.escapeRegex("\\[](){}.*+?^$|"));
    }

    @Test
    void toVarNameNormalisesToLowercaseSnakeCase() {
        assertEquals("jsessionid", CorrelationEngine.toVarName("JSESSIONID"));
        assertEquals("sourcepage", CorrelationEngine.toVarName("_sourcePage"));
        assertEquals("fp", CorrelationEngine.toVarName("__fp"));
        assertEquals("a_b_c", CorrelationEngine.toVarName("a.b-c"));
        assertEquals("x_9", CorrelationEngine.toVarName("  X 9  "));
    }

    // --------------------------------------------------------------- correlate

    @Test
    void correlateEndToEndReturnsOnlyReusedCandidatesWithPatterns() {
        List<AbstractSampler> samplers = Arrays.asList(
                http("Login", "/login"),
                http("Dashboard", "/dashboard", "csrf", "stale-token"),
                http("Logout", "/logout"));
        SampleResult login = result("Login",
                "{\"csrf\": \"fresh-token-1\", \"nonce\": \"unused-nonce\"}",
                "Set-Cookie: JSESSIONID=SESSION9; Path=/");

        List<CorrelationCandidate> reused = engine.correlate(samplers, Collections.singletonList(login));

        assertEquals(3, engine.getCandidatesFound());
        assertEquals(1, engine.getReusedFound());
        CorrelationCandidate c = single(reused);
        assertEquals("csrf", c.getParameterName());
        assertEquals("fresh-token-1", c.getSampleValue());
        assertEquals("csrf", c.getVariableName());
        assertEquals("json", c.getExtractorType());
        assertEquals("$.csrf", c.getExtractionPattern());
        assertEquals(Collections.singletonList("Dashboard"), c.getTargetSamplerNames());
    }

    @Test
    void crossReferenceMatchesRawJsonBodyByFieldNameAndExactPathSegments() {
        HTTPSamplerProxy src = http("Create Cart", "/carts");
        HTTPSamplerProxy rawJson = http("Redeem", "/redeem");
        rawJson.setPostBodyRaw(true);
        HTTPArgument bodyArg = new HTTPArgument("", "{\"code\": \"OLD_RECORDED\"}", "=", false);
        bodyArg.setAlwaysEncoded(false);
        rawJson.getArguments().addArgument(bodyArg);
        HTTPSamplerProxy cartById = http("Get Cart", "/carts/42/items");
        HTTPSamplerProxy versionedApi = http("Versioned", "/api/v1/items");

        List<AbstractSampler> samplers = Arrays.asList(src, rawJson, cartById, versionedApi);
        CorrelationCandidate offerCode = candidate("code", "NEW_DYNAMIC_99", 0, "Response Body (JSON)");
        CorrelationCandidate cartId = candidate("id", "42", 0, "Response Body (JSON)");
        CorrelationCandidate oneId = candidate("id", "1", 0, "Response Body (JSON)");

        engine.crossReference(Arrays.asList(offerCode, cartId, oneId), samplers);

        assertEquals(Collections.singletonList("Redeem"), offerCode.getTargetSamplerNames());
        assertEquals(Collections.singletonList("Get Cart"), cartId.getTargetSamplerNames());
        assertTrue(oneId.getTargetSamplerNames().isEmpty(),
                "numeric id '1' must not falsely match versioned path '/api/v1/items'");
    }

    @Test
    void crossReferenceHandlesPartiallyCorrelatedJsonAndLongNumericPathBoundaries() {
        assertTrue(CorrelationEngine.jsonBodyHasField("{\"cartId\": ${cartid}, \"code\": \"OLD_CODE\"}", "code"),
                "partially correlated JSON template with unquoted ${var} must still expose remaining fields");
        assertTrue(CorrelationEngine.jsonBodyHasField("{\"msg\": \"hello ${user}\", \"code\": \"OLD_CODE\"}", "code"),
                "valid JSON containing ${var} inside a string value must remain parseable");
        assertFalse(CorrelationEngine.jsonBodyHasField("{\"cartId\": ${cartid}, \"code\": \"OLD_CODE\"}", "cartId"));

        assertFalse(CorrelationEngine.matchesValueInPath("/orders/91234567", "123456"),
                "long numeric value must not match as a substring of another numeric path segment");
        assertTrue(CorrelationEngine.matchesValueInPath("/users/${userId}/orders/123456", "123456"),
                "exact numeric path segment after an already-correlated variable segment must still match");
        assertFalse(CorrelationEngine.matchesValueInPath("/users/${__V(a/42/b)}/orders", "42"),
                "slashes inside ${...} expressions must not be treated as path segment boundaries");
    }

    @Test
    void correlatesLaterJsonArrayIdsDisambiguatesDuplicateVarNamesAndBlocksCrossOriginBearer() {
        // Later JSON array item ID must survive detection until crossReference
        List<AbstractSampler> listPlan = Arrays.asList(
                http("List Carts", "/carts"),
                http("Get Cart", "/carts/42"));
        SampleResult listResult = result("List Carts", "[{\"id\": 41}, {\"id\": 42}]", null);
        CorrelationCandidate picked = single(engine.correlate(listPlan, Collections.singletonList(listResult)));
        assertEquals("42", picked.getSampleValue());
        assertEquals("$[1].id", picked.getExtractionPattern());

        // Independent IDs from two create requests must get distinct variable names
        List<AbstractSampler> twoCreates = Arrays.asList(
                http("Create A", "/carts"),
                http("Create B", "/carts"),
                http("Get A", "/carts/41"),
                http("Get B", "/carts/42"));
        List<SampleResult> twoResults = Arrays.asList(
                result("Create A", "{\"id\": 41}", null),
                result("Create B", "{\"id\": 42}", null));
        List<CorrelationCandidate> both = engine.correlate(twoCreates, twoResults);
        assertEquals(2, both.size());
        assertEquals("id", both.get(0).getVariableName());
        assertEquals("id_2", both.get(1).getVariableName());

        // Cross-origin check
        HTTPSamplerProxy trusted = http("Auth", "/login");
        trusted.setProtocol("https"); trusted.setDomain("auth.example.com"); trusted.setPort(443);
        HTTPSamplerProxy same = http("Api", "/api");
        same.setProtocol("https"); same.setDomain("auth.example.com"); same.setPort(443);
        HTTPSamplerProxy other = http("ThirdParty", "/ext");
        other.setProtocol("https"); other.setDomain("evil.other.com"); other.setPort(443);
        assertTrue(CorrelationEngine.sameOrigin(trusted, same));
        assertFalse(CorrelationEngine.sameOrigin(trusted, other));
    }

    @Test
    void bearerHeaderDisambiguatesAccessTokenOverIdToken() throws Exception {
        com.sun.net.httpserver.HttpServer server = com.sun.net.httpserver.HttpServer.create(
                new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        int port = server.getAddress().getPort();
        server.createContext("/oauth", ex -> {
            byte[] bytes = "{\"access_token\": \"ACC_LIVE_1\", \"id_token\": \"ID_LIVE_1\"}".getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(200, bytes.length);
            try (java.io.OutputStream os = ex.getResponseBody()) { os.write(bytes); }
        });
        server.createContext("/me", ex -> {
            byte[] bytes = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, bytes.length);
            try (java.io.OutputStream os = ex.getResponseBody()) { os.write(bytes); }
        });
        server.start();
        try {
            org.apache.jmeter.gui.tree.JMeterTreeModel model = new org.apache.jmeter.gui.tree.JMeterTreeModel();
            org.apache.jmeter.gui.tree.JMeterTreeNode root = (org.apache.jmeter.gui.tree.JMeterTreeNode) model.getRoot();
            org.apache.jmeter.gui.tree.JMeterTreeNode tpNode = (org.apache.jmeter.gui.tree.JMeterTreeNode) root.getChildAt(0);
            ((org.apache.jmeter.testelement.TestPlan) tpNode.getTestElement())
                    .setUserDefinedVariables(new org.apache.jmeter.config.Arguments());
            org.apache.jmeter.control.LoopController loop = new org.apache.jmeter.control.LoopController();
            loop.setLoops(1); loop.setFirst(true); loop.initialize();
            org.apache.jmeter.threads.ThreadGroup tg = new org.apache.jmeter.threads.ThreadGroup();
            tg.setName("TG"); tg.setNumThreads(1); tg.setRampUp(0); tg.setSamplerController(loop);
            org.apache.jmeter.gui.tree.JMeterTreeNode tgNode = new org.apache.jmeter.gui.tree.JMeterTreeNode(tg, model);
            model.insertNodeInto(tgNode, tpNode, tpNode.getChildCount());

            HTTPSamplerProxy s1 = new HTTPSamplerProxy();
            s1.setName("Auth");
            s1.setProperty(org.apache.jmeter.testelement.TestElement.TEST_CLASS, HTTPSamplerProxy.class.getName());
            s1.setProperty(org.apache.jmeter.testelement.TestElement.GUI_CLASS,
                    org.apache.jmeter.protocol.http.control.gui.HttpTestSampleGui.class.getName());
            s1.setDomain("127.0.0.1"); s1.setPort(port); s1.setProtocol("http"); s1.setMethod("GET"); s1.setPath("/oauth");
            model.insertNodeInto(new org.apache.jmeter.gui.tree.JMeterTreeNode(s1, model), tgNode, tgNode.getChildCount());

            HTTPSamplerProxy s2 = new HTTPSamplerProxy();
            s2.setName("Me");
            s2.setProperty(org.apache.jmeter.testelement.TestElement.TEST_CLASS, HTTPSamplerProxy.class.getName());
            s2.setProperty(org.apache.jmeter.testelement.TestElement.GUI_CLASS,
                    org.apache.jmeter.protocol.http.control.gui.HttpTestSampleGui.class.getName());
            s2.setDomain("127.0.0.1"); s2.setPort(port); s2.setProtocol("http"); s2.setMethod("GET"); s2.setPath("/me");
            org.apache.jmeter.gui.tree.JMeterTreeNode s2Node = new org.apache.jmeter.gui.tree.JMeterTreeNode(s2, model);
            model.insertNodeInto(s2Node, tgNode, tgNode.getChildCount());

            org.apache.jmeter.protocol.http.control.HeaderManager hm = new org.apache.jmeter.protocol.http.control.HeaderManager();
            hm.setName("Headers");
            hm.setProperty(org.apache.jmeter.testelement.TestElement.TEST_CLASS,
                    org.apache.jmeter.protocol.http.control.HeaderManager.class.getName());
            hm.setProperty(org.apache.jmeter.testelement.TestElement.GUI_CLASS,
                    org.apache.jmeter.protocol.http.gui.HeaderPanel.class.getName());
            hm.add(new org.apache.jmeter.protocol.http.control.Header("Authorization", "Bearer STALE_TOK"));
            model.insertNodeInto(new org.apache.jmeter.gui.tree.JMeterTreeNode(hm, model), s2Node, s2Node.getChildCount());

            List<CorrelationCandidate> reused = new CorrelationEngine().runAndCorrelate(model);
            CorrelationCandidate winner = single(reused);
            assertEquals("access_token", winner.getParameterName(),
                    "access_token should win over id_token for a single Authorization: Bearer header");
        } finally {
            server.stop(0);
        }
    }

    @Nested
    class LiveEndToEndReplay {

        @Test
        void correlatesNumericJsonIdDynamicRawJsonCodeSetCookieAndBearerHeader() throws Exception {
            java.util.concurrent.atomic.AtomicInteger seq = new java.util.concurrent.atomic.AtomicInteger(1000);
            java.util.concurrent.atomic.AtomicReference<String> lastCartPath = new java.util.concurrent.atomic.AtomicReference<>("");
            java.util.concurrent.atomic.AtomicReference<String> lastRedeemBody = new java.util.concurrent.atomic.AtomicReference<>("");
            java.util.concurrent.atomic.AtomicReference<String> lastCookieQuery = new java.util.concurrent.atomic.AtomicReference<>("");
            java.util.concurrent.atomic.AtomicReference<String> lastAuthHeader = new java.util.concurrent.atomic.AtomicReference<>("");

            com.sun.net.httpserver.HttpServer server = com.sun.net.httpserver.HttpServer.create(
                    new java.net.InetSocketAddress("127.0.0.1", 0), 0);
            int port = server.getAddress().getPort();
            server.createContext("/step1", ex -> {
                int n = seq.incrementAndGet();
                String json = "{\"id\": " + n + ", \"code\": \"OFFER_" + n + "\", \"access_token\": \"TOK_" + n + "\"}";
                byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
                ex.getResponseHeaders().add("Content-Type", "application/json");
                ex.getResponseHeaders().add("Set-Cookie", "JSESSIONID=SESS_" + n + "; Path=/");
                ex.sendResponseHeaders(200, bytes.length);
                try (java.io.OutputStream os = ex.getResponseBody()) {
                    os.write(bytes);
                }
            });
            server.createContext("/carts/", ex -> {
                lastCartPath.set(ex.getRequestURI().getPath());
                byte[] bytes = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
                ex.sendResponseHeaders(200, bytes.length);
                try (java.io.OutputStream os = ex.getResponseBody()) { os.write(bytes); }
            });
            server.createContext("/redeem", ex -> {
                lastRedeemBody.set(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                byte[] bytes = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
                ex.sendResponseHeaders(200, bytes.length);
                try (java.io.OutputStream os = ex.getResponseBody()) { os.write(bytes); }
            });
            server.createContext("/next", ex -> {
                lastCookieQuery.set(String.valueOf(ex.getRequestURI().getQuery()));
                lastAuthHeader.set(String.valueOf(ex.getRequestHeaders().getFirst("Authorization")));
                byte[] bytes = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
                ex.sendResponseHeaders(200, bytes.length);
                try (java.io.OutputStream os = ex.getResponseBody()) { os.write(bytes); }
            });
            server.start();

            try {
                org.apache.jmeter.gui.tree.JMeterTreeModel model = new org.apache.jmeter.gui.tree.JMeterTreeModel();
                org.apache.jmeter.gui.tree.JMeterTreeNode root = (org.apache.jmeter.gui.tree.JMeterTreeNode) model.getRoot();
                org.apache.jmeter.gui.tree.JMeterTreeNode tpNode = (org.apache.jmeter.gui.tree.JMeterTreeNode) root.getChildAt(0);
                ((org.apache.jmeter.testelement.TestPlan) tpNode.getTestElement())
                        .setUserDefinedVariables(new org.apache.jmeter.config.Arguments());

                org.apache.jmeter.control.LoopController loop = new org.apache.jmeter.control.LoopController();
                loop.setLoops(1);
                loop.setFirst(true);
                loop.initialize();

                org.apache.jmeter.threads.ThreadGroup tg = new org.apache.jmeter.threads.ThreadGroup();
                tg.setName("Users");
                tg.setNumThreads(1);
                tg.setRampUp(0);
                tg.setSamplerController(loop);
                org.apache.jmeter.gui.tree.JMeterTreeNode tgNode = new org.apache.jmeter.gui.tree.JMeterTreeNode(tg, model);
                model.insertNodeInto(tgNode, tpNode, tpNode.getChildCount());

                HTTPSamplerProxy s1 = liveHttp("Create Cart", port, "GET", "/step1");
                model.insertNodeInto(new org.apache.jmeter.gui.tree.JMeterTreeNode(s1, model), tgNode, tgNode.getChildCount());

                // Recorded with the first probe's numeric ID (1001) in path
                HTTPSamplerProxy s2 = liveHttp("Fetch Cart", port, "GET", "/carts/1001");
                model.insertNodeInto(new org.apache.jmeter.gui.tree.JMeterTreeNode(s2, model), tgNode, tgNode.getChildCount());

                // Recorded with stale offer code in raw JSON body
                HTTPSamplerProxy s3 = liveHttp("Redeem Offer", port, "POST", "/redeem");
                s3.setPostBodyRaw(true);
                HTTPArgument bodyArg = new HTTPArgument("", "{\"code\": \"OFFER_RECORDED\"}", "=", false);
                bodyArg.setAlwaysEncoded(false);
                s3.getArguments().addArgument(bodyArg);
                model.insertNodeInto(new org.apache.jmeter.gui.tree.JMeterTreeNode(s3, model), tgNode, tgNode.getChildCount());

                // Recorded with stale JSESSIONID query param and stale Bearer token in child HeaderManager
                HTTPSamplerProxy s4 = liveHttp("Checkout", port, "GET", "/next");
                s4.getArguments().addArgument(new HTTPArgument("jsessionid", "SESS_RECORDED"));
                org.apache.jmeter.gui.tree.JMeterTreeNode s4Node = new org.apache.jmeter.gui.tree.JMeterTreeNode(s4, model);
                model.insertNodeInto(s4Node, tgNode, tgNode.getChildCount());

                org.apache.jmeter.protocol.http.control.HeaderManager hm = new org.apache.jmeter.protocol.http.control.HeaderManager();
                hm.setName("Auth Headers");
                hm.setProperty(org.apache.jmeter.testelement.TestElement.TEST_CLASS,
                        org.apache.jmeter.protocol.http.control.HeaderManager.class.getName());
                hm.setProperty(org.apache.jmeter.testelement.TestElement.GUI_CLASS,
                        org.apache.jmeter.protocol.http.gui.HeaderPanel.class.getName());
                hm.add(new org.apache.jmeter.protocol.http.control.Header("Authorization", "Bearer TOK_RECORDED"));
                model.insertNodeInto(new org.apache.jmeter.gui.tree.JMeterTreeNode(hm, model), s4Node, s4Node.getChildCount());

                CorrelationEngine liveEngine = new CorrelationEngine();
                List<CorrelationCandidate> candidates = liveEngine.runAndCorrelate(model);
                assertEquals(4, candidates.size(), "expected id, code, access_token, and JSESSIONID candidates");

                for (CorrelationCandidate c : candidates) {
                    c.setStatus(CorrelationCandidate.Status.APPROVED);
                }
                int applied = new CorrelationInjector().apply(candidates, model);
                assertEquals(4, applied);

                // Replay the correlated plan: /step1 now returns 1002 / OFFER_1002 / TOK_1002 / SESS_1002
                org.apache.jorphan.collections.ListedHashTree cloned =
                        (org.apache.jorphan.collections.ListedHashTree) model.getTestPlan().clone();
                org.apache.jorphan.collections.HashTree execTree = org.apache.jmeter.JMeter.convertSubTree(cloned, true);
                org.apache.jmeter.engine.StandardJMeterEngine runner = new org.apache.jmeter.engine.StandardJMeterEngine();
                runner.configure(execTree);
                runner.runTest();
                runner.awaitTermination(java.time.Duration.ofSeconds(10));

                assertEquals("/carts/1002", lastCartPath.get());
                assertEquals("{\"code\": \"OFFER_1002\"}", lastRedeemBody.get());
                assertEquals("jsessionid=SESS_1002", lastCookieQuery.get());
                assertEquals("Bearer TOK_1002", lastAuthHeader.get());
            } finally {
                server.stop(0);
            }
        }

        private HTTPSamplerProxy liveHttp(String name, int port, String method, String path) {
            HTTPSamplerProxy s = new HTTPSamplerProxy();
            s.setName(name);
            s.setProperty(org.apache.jmeter.testelement.TestElement.TEST_CLASS, HTTPSamplerProxy.class.getName());
            s.setProperty(org.apache.jmeter.testelement.TestElement.GUI_CLASS,
                    org.apache.jmeter.protocol.http.control.gui.HttpTestSampleGui.class.getName());
            s.setDomain("127.0.0.1");
            s.setPort(port);
            s.setProtocol("http");
            s.setMethod(method);
            s.setPath(path);
            return s;
        }
    }
}
