package com.sic.proto.domain.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.sic.proto.data.model.ProjectWithDetails;
import com.sic.proto.domain.placement.AestheticRule;
import com.sic.proto.domain.placement.AnchorSpec;
import com.sic.proto.domain.placement.PlacementPreset;

import org.junit.Test;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Gemini advisor with a fake transport (no real network): request shape, answer parsing with
 * escapes and Cyrillic, invented designators, and every fallback path.
 */
public class GeminiLayoutAdvisorTest {

    private static final String KEY = "test-key-123";

    /** Records the call and answers with a fixed response or throws. */
    private static final class FakeTransport implements HttpTransport {
        int calls;
        String url;
        Map<String, String> headers;
        String body;
        int timeout;
        HttpTransport.Response response;
        IOException ioError;
        RuntimeException runtimeError;
        AtomicBoolean cancelOnCall;

        @Override
        public Response post(String url, Map<String, String> headers, String body,
                int timeoutMs) throws IOException {
            calls++;
            this.url = url;
            this.headers = headers;
            this.body = body;
            this.timeout = timeoutMs;
            if (cancelOnCall != null) {
                cancelOnCall.set(true);
            }
            if (ioError != null) {
                throw ioError;
            }
            if (runtimeError != null) {
                throw runtimeError;
            }
            return response;
        }
    }

    /** A {@code generateContent} response whose text is {@code planJson}. */
    private static String geminiResponse(String planJson) {
        return "{\"candidates\":[{\"content\":{\"role\":\"model\",\"parts\":[{\"text\":"
                + MiniJson.quote(planJson) + "}]},\"finishReason\":\"STOP\"}],"
                + "\"usageMetadata\":{\"totalTokenCount\":321}}";
    }

    private static final String PLAN = "{\n"
            + "  \"circuitName\": \"Бегущие огни \\\"Knight Rider\\\" на 4017\",\n"
            + "  \"explanation\": \"Светодиоды — в ряд\\nрезисторы рядом.\",\n"
            + "  \"recommendedPreset\": \"NEAT_AESTHETIC\",\n"
            + "  \"rules\": [\n"
            + "    {\"type\": \"ALIGN_ROW\", \"designators\": [\"LED1\", \"LED2\", \"LED3\","
            + " \"LED4\", \"LED5\", \"LED6\", \"LED99\"], \"edge\": \"TOP\", \"weight\": 2},\n"
            + "    {\"type\": \"KEEP_NEAR\", \"anchor\": \"U9\", \"designators\": [\"C1\"]},\n"
            + "    {\"type\": \"KEEP_NEAR\", \"anchor\": \"u1\", \"designators\": [\"c1\"],"
            + " \"maxDistanceMm\": 500},\n"
            + "    {\"type\": \"PARALLEL_GROUP\", \"designators\": [\"R1\", \"Q7\"]},\n"
            + "    {\"type\": \"TELEPORT\", \"designators\": [\"R1\"]},\n"
            + "    {\"type\": \"EDGE_PREFERENCE\", \"designators\": [\"J1\"], \"edge\": \"left\","
            + " \"weight\": 99}\n"
            + "  ]\n"
            + "}";

    private static FakeTransport ok(String plan) {
        FakeTransport t = new FakeTransport();
        t.response = new HttpTransport.Response(200, geminiResponse(plan));
        return t;
    }

    private static LayoutPlan advise(FakeTransport t, String key, AtomicBoolean cancelled) {
        return new GeminiLayoutAdvisor(t, key, null, 0)
                .advise(TestCircuits.ledChaser(true), "ru", cancelled);
    }

    @Test
    public void parsesAValidAnswerAndDropsInventedParts() throws Exception {
        FakeTransport t = ok(PLAN);
        LayoutPlan plan = advise(t, KEY, null);

        assertEquals(LayoutPlan.Source.GEMINI, plan.source);
        assertNull(plan.fallbackReason);
        assertEquals("Бегущие огни \"Knight Rider\" на 4017", plan.circuitName);
        assertEquals("Светодиоды — в ряд\nрезисторы рядом.", plan.explanation);
        assertEquals(PlacementPreset.NEAT_AESTHETIC, plan.recommendedPreset);

        // LED99, U9, Q7 and the TELEPORT rule are gone; spelling follows the netlist.
        assertEquals(3, plan.rules.size());
        AestheticRule row = plan.rules.get(0);
        assertEquals(AestheticRule.RuleType.ALIGN_ROW, row.type);
        assertEquals(Arrays.asList("LED1", "LED2", "LED3", "LED4", "LED5", "LED6"),
                row.designators);
        assertEquals(AestheticRule.BoardEdge.TOP, row.edge);
        assertEquals(2.0, row.weight, 0.0);
        AestheticRule near = plan.rules.get(1);
        assertEquals("U1", near.anchorDesignator);
        assertEquals(Arrays.asList("C1"), near.designators);
        assertEquals(LayoutPlanJsonParser.MAX_DISTANCE_MM, near.maxDistanceMm, 0.0);
        AestheticRule edge = plan.rules.get(2);
        assertEquals(AestheticRule.BoardEdge.LEFT, edge.edge);
        assertEquals(LayoutPlanJsonParser.MAX_WEIGHT, edge.weight, 0.0);
    }

    @Test
    public void sendsAJsonModeRequestWithTheKeyInAHeader() throws Exception {
        FakeTransport t = ok(PLAN);
        advise(t, "  " + KEY + " ", null);
        assertEquals(1, t.calls);
        assertEquals("gemini-flash-latest", GeminiLayoutAdvisor.DEFAULT_MODEL);
        assertEquals(25_000, GeminiLayoutAdvisor.DEFAULT_TIMEOUT_MS);
        assertEquals("https://generativelanguage.googleapis.com/v1beta/models/"
                + "gemini-flash-latest:generateContent", t.url);
        assertFalse("key not in the URL", t.url.contains(KEY));
        assertEquals(KEY, t.headers.get("x-goog-api-key"));
        assertEquals(25_000, t.timeout);

        Object body = MiniJson.parse(t.body);
        Object config = MiniJson.get(body, "generationConfig");
        assertEquals("application/json", MiniJson.get(config, "responseMimeType"));
        assertEquals(0.2, MiniJson.number(MiniJson.get(config, "temperature"), -1), 1e-9);
        String system = MiniJson.string(MiniJson.get(MiniJson.at(MiniJson.get(
                MiniJson.get(body, "systemInstruction"), "parts"), 0), "text"));
        assertTrue(system.contains("ONLY designators that exist"));
        String user = MiniJson.string(MiniJson.get(MiniJson.at(MiniJson.get(
                MiniJson.at(MiniJson.get(body, "contents"), 0), "parts"), 0), "text"));
        assertTrue(user.startsWith("languageCode: ru"));
        assertTrue(user.contains(NetlistSummaryBuilder.build(TestCircuits.ledChaser(true))));

        // Custom model names are used in the endpoint URL only if they are plain identifiers.
        FakeTransport customTransport = ok(PLAN);
        GeminiLayoutAdvisor customAdvisor = new GeminiLayoutAdvisor(
                customTransport, KEY, " gemini-2.5-pro ", 5000);
        assertEquals("gemini-2.5-pro", customAdvisor.model());
        customAdvisor.advise(TestCircuits.ledChaser(true), "en", null);
        assertEquals("https://generativelanguage.googleapis.com/v1beta/models/"
                + "gemini-2.5-pro:generateContent", customTransport.url);
        assertEquals(5000, customTransport.timeout);

        assertEquals(GeminiLayoutAdvisor.DEFAULT_MODEL,
                new GeminiLayoutAdvisor(t, KEY, "   ", 5000).model());
        assertEquals(GeminiLayoutAdvisor.DEFAULT_MODEL,
                new GeminiLayoutAdvisor(t, KEY, "x/../y?key=1", 5000).model());
    }

    @Test
    public void fallsBackOfflineWithAReasonAndNeverThrows() {
        // No key: the network is never touched.
        FakeTransport t = ok(PLAN);
        assertFallback(advise(t, "", null), GeminiLayoutAdvisor.REASON_NO_API_KEY);
        assertFallback(advise(t, null, null), GeminiLayoutAdvisor.REASON_NO_API_KEY);
        assertEquals(0, t.calls);

        FakeTransport http = new FakeTransport();
        http.response = new HttpTransport.Response(500, "{\"error\":{\"code\":500}}");
        assertFallback(advise(http, KEY, null), "HTTP_500");

        FakeTransport broken = new FakeTransport();
        broken.response = new HttpTransport.Response(200, "{\"candidates\":[{\"content\":");
        assertFallback(advise(broken, KEY, null), GeminiLayoutAdvisor.REASON_PARSE_ERROR);

        assertFallback(advise(ok("Sorry, I cannot help with that."), KEY, null),
                GeminiLayoutAdvisor.REASON_PARSE_ERROR);
        assertFallback(advise(ok("[1, 2, 3]"), KEY, null),
                GeminiLayoutAdvisor.REASON_PARSE_ERROR);

        FakeTransport noCandidates = new FakeTransport();
        noCandidates.response = new HttpTransport.Response(200,
                "{\"promptFeedback\":{\"blockReason\":\"SAFETY\"}}");
        assertFallback(advise(noCandidates, KEY, null), GeminiLayoutAdvisor.REASON_PARSE_ERROR);

        assertFallback(advise(ok("{\"circuitName\":\"X\",\"rules\":[{\"type\":\"ALIGN_ROW\","
                + "\"designators\":[\"LED77\",\"LED78\"]}]}"), KEY, null),
                GeminiLayoutAdvisor.REASON_NO_VALID_RULES);

        FakeTransport timeout = new FakeTransport();
        timeout.ioError = new SocketTimeoutException("Read timed out");
        assertFallback(advise(timeout, KEY, null), GeminiLayoutAdvisor.REASON_TIMEOUT);

        FakeTransport offline = new FakeTransport();
        offline.ioError = new java.net.UnknownHostException("generativelanguage.googleapis.com");
        assertFallback(advise(offline, KEY, null), GeminiLayoutAdvisor.REASON_NETWORK_ERROR);

        FakeTransport crash = new FakeTransport();
        crash.runtimeError = new IllegalStateException("boom");
        assertFallback(advise(crash, KEY, null), GeminiLayoutAdvisor.REASON_PARSE_ERROR);
    }

    @Test
    public void cancellationBeforeOrDuringTheCallFallsBack() {
        FakeTransport t = ok(PLAN);
        assertFallback(advise(t, KEY, new AtomicBoolean(true)),
                GeminiLayoutAdvisor.REASON_CANCELLED);
        assertEquals(0, t.calls);

        FakeTransport during = ok(PLAN);
        AtomicBoolean flag = new AtomicBoolean(false);
        during.cancelOnCall = flag;
        assertFallback(advise(during, KEY, flag), GeminiLayoutAdvisor.REASON_CANCELLED);
        assertEquals(1, during.calls);
    }

    @Test
    public void parserHandlesFencesThoughtsAndMissingFields() throws Exception {
        String response = "{\"candidates\":[{\"content\":{\"parts\":["
                + "{\"text\":\"thinking...\",\"thought\":true},"
                + "{\"text\":" + MiniJson.quote("```json\n{\"rules\":[{\"type\":\"center_zone\","
                + "\"designators\":[\"U1\"]}]}\n```") + "}]}}]}";
        String text = LayoutPlanJsonParser.extractModelText(response);
        assertFalse(text.contains("thinking"));
        LayoutPlanJsonParser.ParsedPlan plan = LayoutPlanJsonParser.parsePlan(text,
                new java.util.HashSet<>(Arrays.asList("U1", "R1")));
        assertEquals("", plan.circuitName);
        assertNull(plan.preset);
        assertEquals(1, plan.rules.size());
        assertEquals(AestheticRule.RuleType.CENTER_ZONE, plan.rules.get(0).type);

        // Missing name/explanation/preset are filled from the offline analyzer.
        FakeTransport t = ok("{\"rules\":[{\"type\":\"CENTER_ZONE\",\"designators\":[\"U1\"]}]}");
        ProjectWithDetails d = TestCircuits.ledChaser(true);
        LayoutPlan merged = new GeminiLayoutAdvisor(t, KEY, null, 0).advise(d, "en", null);
        LayoutPlan offline = LocalAestheticAnalyzer.analyze(d, "en");
        assertEquals(LayoutPlan.Source.GEMINI, merged.source);
        assertEquals(offline.circuitName, merged.circuitName);
        assertEquals(offline.recommendedPreset, merged.recommendedPreset);
        assertEquals(1, merged.rules.size());
    }

    @Test
    public void miniJsonReadsEscapesAndRejectsBrokenInput() throws Exception {
        Object v = MiniJson.parse(" {\"a\": [1, -2.5e2, true, false, null, \"\\u0416\\t\\\"x\\\"\"],"
                + " \"b\": {}} ");
        List<?> a = MiniJson.list(MiniJson.get(v, "a"));
        assertEquals(1.0, (Double) a.get(0), 0.0);
        assertEquals(-250.0, (Double) a.get(1), 0.0);
        assertEquals(Boolean.TRUE, a.get(2));
        assertNull(a.get(4));
        assertEquals("Ж\t\"x\"", a.get(5));

        String tricky = "Привет \"мир\"\n\\ \u0001 / ok";
        assertEquals(tricky, MiniJson.parse(MiniJson.quote(tricky)));

        String[] bad = {"", "{", "[1,]", "{\"a\" 1}", "{\"a\":1,}", "01", "1.", "\"\\x\"",
                "\"open", "tru", "{} {}", "[\"a\nb\"]"};
        for (String s : bad) {
            try {
                MiniJson.parse(s);
                fail("should reject: " + s);
            } catch (MiniJson.JsonException expected) {
                // ok
            }
        }
        StringBuilder deep = new StringBuilder();
        for (int i = 0; i < 200; i++) {
            deep.append('[');
        }
        try {
            MiniJson.parse(deep.toString());
            fail("should reject deep nesting");
        } catch (MiniJson.JsonException expected) {
            // ok
        }
    }

    @Test
    public void parsesAnchorsDroppingInventedPartsDuplicatesAndUnknownZones() throws Exception {
        String plan = "{\"circuitName\": \"Бегущие огни\", \"rules\": [],"
                + " \"anchors\": ["
                + "{\"designators\": [\"LED1\", \"led2\", \"LED3\", \"LED4\", \"LED42\"],"
                + " \"zone\": \"TOP_ROW\", \"uniformRotation\": true},"
                + "{\"designators\": [\"J1\", \"LED1\"], \"zone\": \"bottom_edge\"},"
                + "{\"designators\": [\"U1\"], \"zone\": \"MIDDLE\"},"
                + "{\"designators\": [\"Q7\"], \"zone\": \"CENTER\"},"
                + "{\"designators\": [\"U1\"], \"zone\": \"CENTER\","
                + " \"uniformRotation\": false}]}";
        LayoutPlan p = advise(ok(plan), KEY, null);
        // Anchors alone are a usable answer.
        assertEquals(LayoutPlan.Source.GEMINI, p.source);
        assertTrue(p.rules.isEmpty());
        assertEquals(Arrays.asList(
                new AnchorSpec(Arrays.asList("LED1", "LED2", "LED3", "LED4"),
                        AnchorSpec.AnchorZone.TOP_ROW, true),
                new AnchorSpec(Collections.singletonList("J1"),
                        AnchorSpec.AnchorZone.BOTTOM_EDGE, true),
                new AnchorSpec(Collections.singletonList("U1"),
                        AnchorSpec.AnchorZone.CENTER, false)), p.anchors);

        // At most 6 groups.
        StringBuilder many = new StringBuilder("{\"rules\": [], \"anchors\": [");
        for (int i = 1; i <= 6; i++) {
            many.append("{\"designators\": [\"LED").append(i)
                    .append("\"], \"zone\": \"CENTER\"},");
        }
        many.append("{\"designators\": [\"J1\"], \"zone\": \"LEFT_EDGE\"}]}");
        assertEquals(LayoutPlanJsonParser.MAX_ANCHOR_GROUPS, advise(ok(many.toString()), KEY,
                null).anchors.size());

        // Missing or broken "anchors" is fine; no rules and no anchors is still a fallback.
        assertTrue(advise(ok(PLAN), KEY, null).anchors.isEmpty());
        assertFallback(advise(ok("{\"rules\": [], \"anchors\": {\"x\": 1}}"), KEY, null),
                GeminiLayoutAdvisor.REASON_NO_VALID_RULES);
        // The offline fallback brings its own anchors.
        assertFalse(advise(ok(PLAN), "", null).anchors.isEmpty());
        assertTrue(GeminiLayoutAdvisor.SYSTEM_PROMPT.contains("NEVER anchor ordinary resistors"));
    }

    private static void assertFallback(LayoutPlan plan, String reason) {
        assertEquals(LayoutPlan.Source.OFFLINE_FALLBACK, plan.source);
        assertEquals(reason, plan.fallbackReason);
        assertFalse("offline rules", plan.rules.isEmpty());
        assertFalse(plan.circuitName.isEmpty());
    }
}
