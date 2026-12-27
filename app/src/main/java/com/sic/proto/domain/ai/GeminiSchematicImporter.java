package com.sic.proto.domain.ai;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.SocketTimeoutException;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Recognizes a schematic on a JPEG with Gemini Vision (TASK-013, ADR-010): {@code inlineData}
 * image plus the list of the app's part templates, JSON response mode, key in the
 * {@code x-goog-api-key} header. {@link #recognize} never throws: a problem comes back as
 * {@link Outcome#failure}. The result is only a proposal for the review screen. Pure Java.
 */
public final class GeminiSchematicImporter {

    /** Reading a picture can take a thinking model over two minutes; the user can cancel. */
    public static final int DEFAULT_TIMEOUT_MS = 240_000;

    /** The answer was readable, but no part was found. Other reasons: {@code REASON_*} of
     * {@link GeminiLayoutAdvisor}. */
    public static final String REASON_EMPTY_SCHEMATIC = "EMPTY_SCHEMATIC";

    /** A recognized schematic or the reason why there is none (exactly one is set). */
    public static final class Outcome {
        @Nullable
        public final ImportedSchematic schematic;
        @Nullable
        public final String failure;

        private Outcome(@Nullable ImportedSchematic schematic, @Nullable String failure) {
            this.schematic = schematic;
            this.failure = failure;
        }
    }

    @NonNull
    private final HttpTransport transport;
    @NonNull
    private final String apiKey;
    @NonNull
    private final String model;
    private final int timeoutMs;

    public GeminiSchematicImporter(@NonNull HttpTransport transport, @Nullable String apiKey,
            @Nullable String model, int timeoutMs) {
        this.transport = transport;
        this.apiKey = apiKey != null ? apiKey.trim() : "";
        this.model = GeminiLayoutAdvisor.resolveModel(model);
        this.timeoutMs = timeoutMs > 0 ? timeoutMs : DEFAULT_TIMEOUT_MS;
    }

    /**
     * Sends the image and reads the answer.
     *
     * @param jpeg         the prepared picture
     * @param languageCode interface language for the circuit name and the model's remarks
     * @param cancelled    set to {@code true} from another thread to drop the result
     */
    @NonNull
    public Outcome recognize(@NonNull byte[] jpeg, @Nullable String languageCode,
            @Nullable AtomicBoolean cancelled) {
        if (apiKey.isEmpty()) {
            return failed(GeminiLayoutAdvisor.REASON_NO_API_KEY);
        }
        if (isCancelled(cancelled)) {
            return failed(GeminiLayoutAdvisor.REASON_CANCELLED);
        }
        String reason;
        try {
            Map<String, String> headers = new LinkedHashMap<>();
            headers.put("Content-Type", "application/json; charset=utf-8");
            headers.put("Accept", "application/json");
            headers.put("x-goog-api-key", apiKey);
            HttpTransport.Response response = transport.post(
                    GeminiLayoutAdvisor.ENDPOINT + model + ":generateContent", headers,
                    requestBody(jpeg, languageCode), timeoutMs);
            if (isCancelled(cancelled)) {
                return failed(GeminiLayoutAdvisor.REASON_CANCELLED);
            }
            if (response.code != 200) {
                return failed(GeminiLayoutAdvisor.REASON_HTTP_PREFIX + response.code);
            }
            ImportedSchematic schematic = SchematicImportParser.parse(
                    LayoutPlanJsonParser.extractModelText(response.body));
            return schematic.parts.isEmpty() ? failed(REASON_EMPTY_SCHEMATIC)
                    : new Outcome(schematic, null);
        } catch (SocketTimeoutException e) {
            reason = GeminiLayoutAdvisor.REASON_TIMEOUT;
        } catch (InterruptedIOException e) {
            reason = GeminiLayoutAdvisor.REASON_TIMEOUT;
        } catch (IOException e) {
            reason = GeminiLayoutAdvisor.REASON_NETWORK_ERROR;
        } catch (MiniJson.JsonException | RuntimeException e) {
            // An unexpected answer shape must end in a message, never in a crash.
            reason = GeminiLayoutAdvisor.REASON_PARSE_ERROR;
        }
        return failed(isCancelled(cancelled) ? GeminiLayoutAdvisor.REASON_CANCELLED : reason);
    }

    /** {@code generateContent} request: instructions, the JPEG, JSON response mode. */
    @NonNull
    static String requestBody(@NonNull byte[] jpeg, @Nullable String languageCode) {
        String image = Base64.getEncoder().encodeToString(jpeg);
        String lang = LocalAestheticAnalyzer.isRussian(languageCode) ? "ru" : "en";
        StringBuilder sb = new StringBuilder(image.length() + 6000);
        sb.append("{\"systemInstruction\":{\"parts\":[{\"text\":");
        MiniJson.quote(systemPrompt(), sb);
        sb.append("}]},\"contents\":[{\"role\":\"user\",\"parts\":[{\"inlineData\":"
                + "{\"mimeType\":\"image/jpeg\",\"data\":\"").append(image).append("\"}},{\"text\":");
        MiniJson.quote("languageCode: " + lang + "\nRead the schematic in the picture.", sb);
        sb.append("}]}],\"generationConfig\":{\"responseMimeType\":\"application/json\","
                + "\"temperature\":0.1}}");
        return sb.toString();
    }

    @NonNull
    static String systemPrompt() {
        StringBuilder sb = new StringBuilder(4000);
        sb.append("You read electronic schematics from photos and PDF pages and turn them into a "
                + "netlist for a through-hole perfboard app. The user checks your answer by "
                + "hand, so be exact and say what you are not sure about.\n"
                + "Available part templates (templateCode: name, pins as number=name):\n");
        for (ImportTemplates.Info t : ImportTemplates.all()) {
            sb.append("- ").append(t.code).append(": ").append(t.name).append(", ");
            boolean named = false;
            for (int i = 1; i <= t.pinCount(); i++) {
                named |= !t.pinHint(i).isEmpty();
            }
            if (!named) {
                sb.append("pins 1..").append(t.pinCount());
            } else {
                for (int i = 1; i <= t.pinCount(); i++) {
                    sb.append(i == 1 ? "" : ", ").append(i);
                    if (!t.pinHint(i).isEmpty()) {
                        sb.append('=').append(t.pinHint(i));
                    }
                }
            }
            sb.append('\n');
        }
        sb.append("Rules:\n"
                + "1. List every part drawn in the schematic exactly once, with the designator "
                + "printed next to it. If a part has none, give it the next free one (R1, C1, D1, "
                + "LED1, Q1, U1, J1, SW1, K1). Never invent parts that are not drawn.\n"
                + "2. templateCode must be one of the codes above. If nothing fits, take the "
                + "closest one by function and number of pins and say so in notes. A battery, "
                + "supply input, motor or speaker that is wired from outside the board is a 2-pin "
                + "connector. Buttons, slide switches, buzzers, relays, 7-segment displays and "
                + "crystals have their own templates.\n"
                + "3. value is the printed value or part number (\"10k\", \"100nF\", \"NE555\"), "
                + "\"\" if there is none. ratedVoltageV, ratedPowerW and expectedCurrentMa are "
                + "numbers only if the schematic states them, otherwise null.\n"
                + "4. Pins are written as \"DESIGNATOR:NUMBER\", for example \"R1:1\". Use the "
                + "package pin numbers of ICs. If an IC symbol shows only pin names, use the "
                + "datasheet pinout. Diodes and LEDs: 1 = anode, 2 = cathode, also for Zener "
                + "diodes and photodiodes, whose cathode normally goes to plus. Potentiometers: "
                + "2 = wiper (the arrow), 1 and 3 = ends of the track. Electrolytic "
                + "capacitors: 1 = plus, 2 = minus. Transistors and regulators: the datasheet "
                + "pin order of that part (name the assumed pinout in notes). Tactile "
                + "button: 1 and 2 are the same contact, 3 and 4 the other one, so wire it "
                + "between 1 and 3. Slide switch: 2 = common. Buzzer: 1 = plus, 2 = minus. "
                + "Relay: 1 and 2 = coil, 3 = common, 4 = normally open, 5 = normally closed. "
                + "7-segment display: 1=e, 2=d, 3=common, 4=c, 5=dp, 6=b, 7=a, 8=common, 9=f, "
                + "10=g.\n"
                + "5. A net is a set of pins joined by wires, junction dots, the same net label or "
                + "the same power symbol. Crossing wires without a dot are not connected. Put each "
                + "pin into one net only. All ground symbols are one net \"GND\".\n"
                + "6. Net type: POWER (supply rail), GND, HIGH_CURRENT (motor, load over 0.5 A), "
                + "SENSITIVE (sensor, audio input, feedback), otherwise SIGNAL. Keep printed net "
                + "names; otherwise use short Latin names like VCC, OUT, N1.\n"
                + "7. If the picture is not a schematic, return empty components and nets.\n"
                + "Answer with JSON only, exactly this shape:\n"
                + "{\"circuitName\": string, \"notes\": [string], \"components\": "
                + "[{\"designator\": string, \"templateCode\": string, \"value\": string, "
                + "\"ratedVoltageV\": number or null, \"ratedPowerW\": number or null, "
                + "\"expectedCurrentMa\": number or null}], \"nets\": [{\"name\": string, "
                + "\"type\": \"POWER\" | \"GND\" | \"SIGNAL\" | \"HIGH_CURRENT\" | \"SENSITIVE\", "
                + "\"pins\": [string]}]}\n"
                + "circuitName is a short name of the circuit. notes are at most 5 short remarks "
                + "about unreadable or doubtful places. Write circuitName and notes in the "
                + "language given by languageCode; designators, values and net names stay Latin.");
        return sb.toString();
    }

    @NonNull
    private static Outcome failed(@NonNull String reason) {
        return new Outcome(null, reason);
    }

    private static boolean isCancelled(@Nullable AtomicBoolean cancelled) {
        return cancelled != null && cancelled.get();
    }
}
