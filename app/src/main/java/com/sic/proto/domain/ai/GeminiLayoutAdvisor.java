package com.sic.proto.domain.ai;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.sic.proto.data.model.ProjectWithDetails;
import com.sic.proto.domain.placement.PlacementPreset;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.SocketTimeoutException;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

/**
 * Hybrid layout advisor (ADR-010): asks Gemini ({@code gemini-flash-latest} over plain HTTPS, JSON
 * response mode) to recognize the circuit from its netlist and return neatness rules; any problem
 * — no key, no network, timeout, HTTP error, cancellation, broken JSON or no usable rule — falls
 * back to {@link LocalAestheticAnalyzer}. {@link #advise} never throws for those cases.
 *
 * <p>The API key travels in the {@code x-goog-api-key} header, not in the URL, so it does not end
 * up in URL logs. Pure Java; the network goes through {@link HttpTransport}.
 */
public final class GeminiLayoutAdvisor {

    public static final String DEFAULT_MODEL = "gemini-flash-latest";
    /** Thinking models may need more than half a minute; the user can cancel at any time. */
    public static final int DEFAULT_TIMEOUT_MS = 90_000;
    static final String ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/models/";

    public static final String REASON_NO_API_KEY = "NO_API_KEY";
    public static final String REASON_CANCELLED = "CANCELLED";
    public static final String REASON_TIMEOUT = "TIMEOUT";
    public static final String REASON_NETWORK_ERROR = "NETWORK_ERROR";
    public static final String REASON_HTTP_PREFIX = "HTTP_";
    public static final String REASON_PARSE_ERROR = "PARSE_ERROR";
    public static final String REASON_NO_VALID_RULES = "NO_VALID_RULES";

    private static final Pattern SAFE_MODEL = Pattern.compile("[A-Za-z0-9._\\-]{1,64}");

    static final String SYSTEM_PROMPT = ""
            + "You are an expert electronics engineer who lays out through-hole parts on "
            + "perfboards and single-sided PCBs.\n"
            + "You get a JSON netlist: board size, parts (designator, code, category, value, "
            + "size) and nets (name, type, pins like \"U1:8\").\n"
            + "1. Work out from the netlist itself what this circuit is (LED chaser, NE555 "
            + "blinker, voltage regulator, amplifier, sensor board, ...).\n"
            + "2. Suggest how a neat, readable board should look. You never give coordinates: "
            + "a placement optimizer keeps the 2.54 mm grid, avoids overlaps and minimizes "
            + "jumpers; you give soft rules and, optionally, anchors.\n"
            + "3. Anchors are pinned first, then the optimizer arranges everything else around "
            + "them. Put in \"anchors\" ONLY parts that must sit exactly in a fixed place: "
            + "indicator LEDs (a bar or row), connectors and terminal blocks at an edge, a "
            + "TO-220 power regulator at an edge, the main IC in the centre if useful. NEVER "
            + "anchor ordinary resistors, capacitors, diodes or other small support parts - the "
            + "optimizer places them around the anchors. At most 6 anchor groups, each part in "
            + "one group only.\n"
            + "Answer with JSON only, exactly this shape:\n"
            + "{\"circuitName\": string, \"explanation\": string, \"recommendedPreset\": "
            + "\"BALANCED\" | \"MIN_JUMPERS\" | \"COMPACT\" | \"NEAT_AESTHETIC\", \"rules\": "
            + "[{\"type\": \"ALIGN_ROW\" | \"ALIGN_COLUMN\" | \"PARALLEL_GROUP\" | "
            + "\"EDGE_PREFERENCE\" | \"KEEP_NEAR\" | \"CENTER_ZONE\", \"designators\": [string], "
            + "\"anchor\": string or null, \"edge\": \"TOP\" | \"BOTTOM\" | \"LEFT\" | \"RIGHT\" "
            + "| \"ANY\", \"maxDistanceMm\": number, \"weight\": number}]}\n"
            + "Rule meaning: ALIGN_ROW = designators on one horizontal line in the given order "
            + "left to right (edge TOP/BOTTOM/ANY); ALIGN_COLUMN = one vertical line top to "
            + "bottom (edge LEFT/RIGHT/ANY); PARALLEL_GROUP = same orientation, lined up; "
            + "EDGE_PREFERENCE = towards an edge; KEEP_NEAR = designators within maxDistanceMm "
            + "of anchor; CENTER_ZONE = central half of the board. weight 0.1..5 (1 = normal).\n"
            + "Optional extra field \"anchors\": [{\"designators\": [string], \"zone\": "
            + "\"TOP_ROW\" | \"BOTTOM_ROW\" | \"LEFT_COLUMN\" | \"RIGHT_COLUMN\" | "
            + "\"TOP_EDGE\" | \"BOTTOM_EDGE\" | \"LEFT_EDGE\" | \"RIGHT_EDGE\" | \"CENTER\", "
            + "\"uniformRotation\": true}]. *_ROW / *_COLUMN = the parts in one line along "
            + "that edge in the given order; *_EDGE = each part at the middle of that edge; "
            + "CENTER = near the board centre.\n"
            + "Use ONLY designators that exist in the netlist. At most 12 rules. Write "
            + "circuitName (short) and explanation (2-4 plain sentences for a beginner) in the "
            + "language given by languageCode.";

    @NonNull
    private final HttpTransport transport;
    @Nullable
    private final String apiKey;
    @NonNull
    private final String model;
    private final int timeoutMs;

    public GeminiLayoutAdvisor(@Nullable String apiKey) {
        this(HttpTransport.DEFAULT, apiKey, DEFAULT_MODEL, DEFAULT_TIMEOUT_MS);
    }

    public GeminiLayoutAdvisor(@NonNull HttpTransport transport, @Nullable String apiKey,
            @Nullable String model, int timeoutMs) {
        this.transport = transport;
        this.apiKey = apiKey != null ? apiKey.trim() : null;
        this.model = resolveModel(model);
        this.timeoutMs = timeoutMs > 0 ? timeoutMs : DEFAULT_TIMEOUT_MS;
    }

    /** Returns {@code model} trimmed if it is a safe model identifier, else {@link #DEFAULT_MODEL}. */
    @NonNull
    public static String resolveModel(@Nullable String model) {
        if (model == null) {
            return DEFAULT_MODEL;
        }
        String trimmed = model.trim();
        return SAFE_MODEL.matcher(trimmed).matches() ? trimmed : DEFAULT_MODEL;
    }

    @NonNull
    public String model() {
        return model;
    }

    /**
     * The layout plan for {@code details}: Gemini's when it answers with at least one usable rule,
     * otherwise the offline analyzer's with {@link LayoutPlan#fallbackReason} set.
     */
    @NonNull
    public LayoutPlan advise(@NonNull ProjectWithDetails details, @Nullable String languageCode,
            @Nullable AtomicBoolean cancelled) {
        if (apiKey == null || apiKey.isEmpty()) {
            return fallback(details, languageCode, REASON_NO_API_KEY);
        }
        if (isCancelled(cancelled)) {
            return fallback(details, languageCode, REASON_CANCELLED);
        }
        String reason;
        try {
            String netlist = NetlistSummaryBuilder.build(details);
            String lang = LocalAestheticAnalyzer.isRussian(languageCode) ? "ru" : "en";
            Map<String, String> headers = new LinkedHashMap<>();
            headers.put("Content-Type", "application/json; charset=utf-8");
            headers.put("Accept", "application/json");
            headers.put("x-goog-api-key", apiKey);
            HttpTransport.Response response = transport.post(
                    ENDPOINT + model + ":generateContent", headers, requestBody(netlist, lang),
                    timeoutMs);
            if (isCancelled(cancelled)) {
                return fallback(details, languageCode, REASON_CANCELLED);
            }
            if (response.code != 200) {
                return fallback(details, languageCode, REASON_HTTP_PREFIX + response.code);
            }
            LayoutPlanJsonParser.ParsedPlan parsed = LayoutPlanJsonParser.parsePlan(
                    LayoutPlanJsonParser.extractModelText(response.body), designators(details));
            if (parsed.rules.isEmpty() && parsed.anchors.isEmpty()) {
                return fallback(details, languageCode, REASON_NO_VALID_RULES);
            }
            LayoutPlan offline = LocalAestheticAnalyzer.analyze(details, languageCode);
            String name = parsed.circuitName.isEmpty() ? offline.circuitName : parsed.circuitName;
            String why = parsed.explanation.isEmpty() ? offline.explanation : parsed.explanation;
            PlacementPreset preset = parsed.preset != null
                    ? parsed.preset : offline.recommendedPreset;
            return new LayoutPlan(LayoutPlan.Source.GEMINI, name, why, parsed.rules, preset,
                    null, parsed.anchors);
        } catch (SocketTimeoutException e) {
            reason = REASON_TIMEOUT;
        } catch (InterruptedIOException e) {
            reason = isCancelled(cancelled) ? REASON_CANCELLED : REASON_TIMEOUT;
        } catch (IOException e) {
            reason = REASON_NETWORK_ERROR;
        } catch (MiniJson.JsonException e) {
            reason = REASON_PARSE_ERROR;
        } catch (RuntimeException e) {
            // A misbehaving transport or an unexpected answer shape must never break placement.
            reason = REASON_PARSE_ERROR;
        }
        return fallback(details, languageCode, reason);
    }

    /** {@code generateContent} request: system prompt, the netlist, JSON response mode. */
    @NonNull
    static String requestBody(@NonNull String netlistJson, @NonNull String languageCode) {
        StringBuilder sb = new StringBuilder(netlistJson.length() + SYSTEM_PROMPT.length() + 256);
        sb.append("{\"systemInstruction\":{\"parts\":[{\"text\":");
        MiniJson.quote(SYSTEM_PROMPT, sb);
        sb.append("}]},\"contents\":[{\"role\":\"user\",\"parts\":[{\"text\":");
        MiniJson.quote("languageCode: " + languageCode + "\nnetlist: " + netlistJson, sb);
        sb.append("}]}],\"generationConfig\":{\"responseMimeType\":\"application/json\","
                + "\"temperature\":0.2}}");
        return sb.toString();
    }

    @NonNull
    private static LayoutPlan fallback(@NonNull ProjectWithDetails details,
            @Nullable String languageCode, @NonNull String reason) {
        return LocalAestheticAnalyzer.analyze(details, languageCode).asFallback(reason);
    }

    @NonNull
    private static Set<String> designators(@NonNull ProjectWithDetails details) {
        Set<String> out = new HashSet<>();
        for (CircuitFacts.Part p : CircuitFacts.of(details).parts) {
            out.add(p.designator);
        }
        return out;
    }

    private static boolean isCancelled(@Nullable AtomicBoolean cancelled) {
        return cancelled != null && cancelled.get();
    }
}
