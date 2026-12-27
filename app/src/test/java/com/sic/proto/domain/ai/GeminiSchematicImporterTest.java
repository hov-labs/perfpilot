package com.sic.proto.domain.ai;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.sic.proto.data.seed.BuiltInTemplates;

import org.junit.Test;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/** Schematic recognition with a fake transport: the request, a good answer, every failure. */
public class GeminiSchematicImporterTest {

    private static final String KEY = "test-key-123";
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, 0, 1, 2, (byte) 0xFF, (byte) 0xD9};

    private static final class FakeTransport implements HttpTransport {
        int calls;
        String url;
        Map<String, String> headers;
        String body;
        int timeout;
        Response response;
        IOException ioError;
        RuntimeException runtimeError;
        AtomicBoolean cancelOnCall;

        @Override
        public Response post(String url, Map<String, String> headers, String body, int timeoutMs)
                throws IOException {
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

    private static FakeTransport http(int code, String body) {
        FakeTransport t = new FakeTransport();
        t.response = new HttpTransport.Response(code, body);
        return t;
    }

    /** A {@code generateContent} response with a thought part before the answer. */
    private static FakeTransport answer(String modelText) {
        return http(200, "{\"candidates\":[{\"content\":{\"parts\":[{\"thought\":true,"
                + "\"text\":\"hmm\"},{\"text\":" + MiniJson.quote(modelText) + "}]}}]}");
    }

    private static GeminiSchematicImporter.Outcome run(FakeTransport t, String key,
            AtomicBoolean cancelled) {
        return new GeminiSchematicImporter(t, key, null, 0).recognize(JPEG, "ru", cancelled);
    }

    private static void assertFails(String reason, FakeTransport t) {
        GeminiSchematicImporter.Outcome o = run(t, KEY, new AtomicBoolean());
        assertEquals(reason, o.failure);
        assertNull(o.schematic);
    }

    @Test
    public void sendsTheImageAndAllTemplates() throws Exception {
        FakeTransport t = answer(SchematicImportParserTest.NE555);
        GeminiSchematicImporter.Outcome o = run(t, " " + KEY + " ", null);

        assertNull(o.failure);
        assertNotNull(o.schematic);
        assertEquals("Мигалка \"555\"", o.schematic.circuitName);
        assertEquals(4, o.schematic.parts.size());

        assertEquals(1, t.calls);
        assertEquals("https://generativelanguage.googleapis.com/v1beta/models/"
                + "gemini-flash-latest:generateContent", t.url);
        assertFalse(t.url.contains(KEY));
        assertFalse(t.body.contains(KEY));
        assertEquals(KEY, t.headers.get("x-goog-api-key"));
        assertEquals(240_000, t.timeout);

        Object root = MiniJson.parse(t.body);
        assertEquals("application/json", MiniJson.get(
                MiniJson.get(root, "generationConfig"), "responseMimeType"));
        Object parts = MiniJson.get(MiniJson.at(MiniJson.get(root, "contents"), 0), "parts");
        Object inline = MiniJson.get(MiniJson.at(parts, 0), "inlineData");
        assertEquals("image/jpeg", MiniJson.get(inline, "mimeType"));
        assertArrayEquals(JPEG, Base64.getDecoder().decode(
                MiniJson.string(MiniJson.get(inline, "data"))));
        assertTrue(MiniJson.string(MiniJson.get(MiniJson.at(parts, 1), "text"))
                .contains("languageCode: ru"));
        String system = MiniJson.string(MiniJson.get(MiniJson.at(MiniJson.get(
                MiniJson.get(root, "systemInstruction"), "parts"), 0), "text"));
        for (BuiltInTemplates.TemplateSpec s : BuiltInTemplates.createAll()) {
            assertTrue(s.template.code, system.contains("- " + s.template.code + ":"));
        }
    }

    @Test
    public void withoutAKeyNothingIsSent() {
        for (String key : new String[] {null, "", "  "}) {
            FakeTransport t = answer(SchematicImportParserTest.NE555);
            assertEquals(GeminiLayoutAdvisor.REASON_NO_API_KEY, run(t, key, null).failure);
            assertEquals(0, t.calls);
        }
    }

    @Test
    public void reportsNetworkProblems() {
        FakeTransport t = new FakeTransport();
        t.ioError = new SocketTimeoutException("read timed out");
        assertFails(GeminiLayoutAdvisor.REASON_TIMEOUT, t);
        t.ioError = new UnknownHostException("no dns");
        assertFails(GeminiLayoutAdvisor.REASON_NETWORK_ERROR, t);
        t.ioError = null;
        t.runtimeError = new IllegalStateException("boom");
        assertFails(GeminiLayoutAdvisor.REASON_PARSE_ERROR, t);
        assertFails("HTTP_400", http(400, "{\"error\":{\"code\":400}}"));
        assertFails("HTTP_503", http(503, "overloaded"));
        assertFails("HTTP_429", http(429, ""));
    }

    @Test
    public void cancelWins() {
        FakeTransport before = answer(SchematicImportParserTest.NE555);
        assertEquals(GeminiLayoutAdvisor.REASON_CANCELLED,
                run(before, KEY, new AtomicBoolean(true)).failure);
        assertEquals(0, before.calls);

        FakeTransport during = answer(SchematicImportParserTest.NE555);
        during.cancelOnCall = new AtomicBoolean();
        assertEquals(GeminiLayoutAdvisor.REASON_CANCELLED,
                run(during, KEY, during.cancelOnCall).failure);

        FakeTransport aborted = new FakeTransport();
        aborted.cancelOnCall = new AtomicBoolean();
        aborted.ioError = new InterruptedIOException("cancelled");
        assertEquals(GeminiLayoutAdvisor.REASON_CANCELLED,
                run(aborted, KEY, aborted.cancelOnCall).failure);
    }

    @Test
    public void reportsBrokenAndEmptyAnswers() {
        assertFails(GeminiLayoutAdvisor.REASON_PARSE_ERROR, http(200, "<html>"));
        assertFails(GeminiLayoutAdvisor.REASON_PARSE_ERROR, http(200, "{\"candidates\":[]}"));
        assertFails(GeminiLayoutAdvisor.REASON_PARSE_ERROR, answer("{\"components\":[{\"desi"));
        assertFails(GeminiLayoutAdvisor.REASON_PARSE_ERROR, answer("I see a cat."));
        assertFails(GeminiSchematicImporter.REASON_EMPTY_SCHEMATIC,
                answer("{\"components\":[],\"nets\":[]}"));
        assertFails(GeminiSchematicImporter.REASON_EMPTY_SCHEMATIC,
                answer("{\"components\":[{\"designator\":\"\"}],\"nets\":[]}"));
    }
}
