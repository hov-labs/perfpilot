package com.sic.proto.domain.ai;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.sic.proto.data.model.NetType;
import com.sic.proto.data.seed.BuiltInTemplates;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Reads the schematic JSON returned by Gemini (TASK-013):
 * <pre>
 * {"circuitName": "...", "notes": ["..."],
 *  "components": [{"designator": "R1", "templateCode": "RES_AXIAL_400MIL", "value": "10k",
 *                  "ratedVoltageV": null, "ratedPowerW": 0.25, "expectedCurrentMa": null}],
 *  "nets": [{"name": "VCC", "type": "POWER", "pins": ["U1:8", "R1:1"]}]}
 * </pre>
 * and never trusts it: unknown templates become the closest valid one, repeated designators,
 * invented parts and pin numbers outside the package are dropped, a pin stays in one net only.
 * Everything changed is reported in {@link ImportedSchematic#notes}. Pure Java.
 */
public final class SchematicImportParser {

    static final int MAX_PARTS = 120;
    static final int MAX_NETS = 160;
    static final int MAX_PINS_PER_NET = 200;
    static final int MAX_AI_NOTES = 10;
    static final int MAX_NAME_CHARS = 120;
    static final int MAX_NOTE_CHARS = 400;
    static final int MAX_DESIGNATOR_CHARS = 12;
    static final int MAX_VALUE_CHARS = 40;
    static final int MAX_NET_NAME_CHARS = 24;
    static final double MAX_RATING = 1_000_000d;

    /** Cyrillic letters that look like Latin ones: "С1" and "R1" from a Russian schematic. */
    private static final String CYRILLIC = "АВЕКМНОРСТХУ";
    private static final String LATIN = "ABEKMHOPCTXY";

    private SchematicImportParser() {
    }

    /** Component object of the answer before its template is settled. */
    private static final class RawPart {
        final String designator;
        final Object json;
        int maxPin;

        RawPart(@NonNull String designator, @NonNull Object json) {
            this.designator = designator;
            this.json = json;
        }
    }

    /**
     * Parses and cleans the model text (a {@code ```json} fence is tolerated). The result may have
     * no parts; the caller decides what to do then.
     *
     * @throws MiniJson.JsonException if the text is not a JSON object with a component list
     */
    @NonNull
    public static ImportedSchematic parse(@NonNull String modelText)
            throws MiniJson.JsonException {
        Object root = MiniJson.parse(LayoutPlanJsonParser.stripFence(modelText));
        if (!(MiniJson.get(root, "components") instanceof List)) {
            throw new MiniJson.JsonException("no component list");
        }
        Notes notes = new Notes();
        addAiNotes(MiniJson.get(root, "notes"), notes);

        Map<String, Integer> index = new HashMap<>();
        List<RawPart> raw = rawParts(MiniJson.list(MiniJson.get(root, "components")), index, notes);
        List<?> rawNets = MiniJson.list(MiniJson.get(root, "nets"));
        findMaxPins(rawNets, index, raw);

        List<ImportedSchematic.Part> parts = new ArrayList<>(raw.size());
        for (RawPart p : raw) {
            parts.add(part(p, notes));
        }
        Set<Integer> twoPinButtons = new HashSet<>();
        for (int i = 0; i < raw.size(); i++) {
            if (raw.get(i).maxPin == 2 && BuiltInTemplates.CODE_SWITCH_TACTILE_6MM.equals(
                    parts.get(i).templateCode)) {
                twoPinButtons.add(i);
            }
        }
        List<ImportedSchematic.Net> nets = nets(rawNets, parts, index, twoPinButtons, notes);
        return new ImportedSchematic(
                clip(MiniJson.string(MiniJson.get(root, "circuitName")), MAX_NAME_CHARS),
                parts, nets, notes.build());
    }

    // ------------------------------------------------------------------ components

    @NonNull
    private static List<RawPart> rawParts(@NonNull List<?> components,
            @NonNull Map<String, Integer> index, @NonNull Notes notes) {
        List<RawPart> out = new ArrayList<>();
        for (Object c : components) {
            String designator = designator(text(MiniJson.get(c, "designator")));
            if (designator.isEmpty()) {
                continue;
            }
            if (out.size() >= MAX_PARTS) {
                notes.tooLarge = true;
                break;
            }
            if (index.containsKey(key(designator))) {
                notes.add(ImportNote.Code.DUPLICATE_DESIGNATOR, designator);
                continue;
            }
            index.put(key(designator), out.size());
            out.add(new RawPart(designator, c));
        }
        return out;
    }

    /** Highest pin number each part is used with, to pick a package that is big enough. */
    private static void findMaxPins(@NonNull List<?> nets, @NonNull Map<String, Integer> index,
            @NonNull List<RawPart> parts) {
        for (Object net : nets) {
            for (Object ref : MiniJson.list(MiniJson.get(net, "pins"))) {
                String[] split = splitPin(MiniJson.string(ref));
                Integer part = split == null ? null : index.get(key(designator(split[0])));
                if (part != null) {
                    RawPart p = parts.get(part);
                    p.maxPin = Math.max(p.maxPin, parsePinNumber(split[1]));
                }
            }
        }
    }

    @NonNull
    private static ImportedSchematic.Part part(@NonNull RawPart raw, @NonNull Notes notes) {
        String code = text(MiniJson.get(raw.json, "templateCode")).trim();
        ImportTemplates.Info template = ImportTemplates.find(code);
        boolean guessed = template == null;
        if (guessed) {
            template = ImportTemplates.nearest(code, raw.designator, raw.maxPin);
            notes.add(ImportNote.Code.TEMPLATE_REPLACED, raw.designator + " ("
                    + (code.isEmpty() ? "?" : clip(code, MAX_VALUE_CHARS)) + " → "
                    + template.code + ")");
        }
        return new ImportedSchematic.Part(raw.designator, template.code,
                clip(text(MiniJson.get(raw.json, "value")), MAX_VALUE_CHARS),
                rating(raw.json, "ratedVoltageV"), rating(raw.json, "ratedPowerW"),
                rating(raw.json, "expectedCurrentMa"), guessed);
    }

    /** A positive sane number or {@code null} ("not stated"). */
    @Nullable
    private static Double rating(@NonNull Object json, @NonNull String field) {
        double v = MiniJson.number(MiniJson.get(json, field), 0);
        return v > 0 && v <= MAX_RATING ? v : null;
    }

    // ------------------------------------------------------------------ nets

    @NonNull
    private static List<ImportedSchematic.Net> nets(@NonNull List<?> rawNets,
            @NonNull List<ImportedSchematic.Part> parts, @NonNull Map<String, Integer> index,
            @NonNull Set<Integer> twoPinButtons, @NonNull Notes notes) {
        // Net names are compared without case; the same name twice is one electrical net.
        Map<String, String> names = new LinkedHashMap<>();
        Map<String, NetType> types = new HashMap<>();
        Map<String, List<ImportedSchematic.Pin>> pins = new HashMap<>();
        Map<String, String> pinOwner = new HashMap<>();
        int unnamed = 0;
        for (Object net : rawNets) {
            if (!(net instanceof Map)) {
                continue;
            }
            String name = clip(text(MiniJson.get(net, "name")), MAX_NET_NAME_CHARS);
            if (name.isEmpty()) {
                do {
                    name = "NET" + ++unnamed;
                } while (names.containsKey(key(name)));
            }
            String k = key(name);
            if (!names.containsKey(k)) {
                if (names.size() >= MAX_NETS) {
                    notes.tooLarge = true;
                    break;
                }
                names.put(k, name);
                types.put(k, netType(MiniJson.string(MiniJson.get(net, "type")), name));
                pins.put(k, new ArrayList<>());
            }
            addPins(MiniJson.list(MiniJson.get(net, "pins")), k, parts, index,
                    twoPinButtons, pinOwner, pins.get(k), notes);
        }
        List<ImportedSchematic.Net> out = new ArrayList<>();
        for (Map.Entry<String, String> e : names.entrySet()) {
            List<ImportedSchematic.Pin> netPins = pins.get(e.getKey());
            if (netPins.isEmpty()) {
                notes.add(ImportNote.Code.EMPTY_NETS, e.getValue());
            } else {
                out.add(new ImportedSchematic.Net(e.getValue(), types.get(e.getKey()), netPins));
            }
        }
        return out;
    }

    private static void addPins(@NonNull List<?> refs, @NonNull String netKey,
            @NonNull List<ImportedSchematic.Part> parts, @NonNull Map<String, Integer> index,
            @NonNull Set<Integer> twoPinButtons, @NonNull Map<String, String> pinOwner,
            @NonNull List<ImportedSchematic.Pin> out,
            @NonNull Notes notes) {
        for (Object ref : refs) {
            if (out.size() >= MAX_PINS_PER_NET) {
                notes.tooLarge = true;
                return;
            }
            String text = clip(text(ref), MAX_VALUE_CHARS);
            String[] split = splitPin(text);
            Integer part = split == null ? null : index.get(key(designator(split[0])));
            int pin = part == null ? 0 : pinNumber(split[1], parts.get(part));
            if (pin == 0) {
                notes.add(ImportNote.Code.UNKNOWN_PINS, text.isEmpty() ? "?" : text);
                continue;
            }
            if (pin == 2 && twoPinButtons.contains(part)) {
                // Pins 1 and 2 of a tactile button are one contact; the other one is 3-4.
                pin = 3;
            }
            String pinKey = part + ":" + pin;
            String owner = pinOwner.get(pinKey);
            if (owner == null) {
                pinOwner.put(pinKey, netKey);
                out.add(new ImportedSchematic.Pin(part, pin));
            } else if (!owner.equals(netKey)) {
                notes.add(ImportNote.Code.PIN_IN_SEVERAL_NETS,
                        parts.get(part).designator + ":" + pin);
            }
        }
    }

    /** {@code "U1:8" -> {"U1", "8"}}, {@code null} if there is no part or no pin. */
    @Nullable
    private static String[] splitPin(@Nullable String ref) {
        if (ref == null) {
            return null;
        }
        int at = ref.lastIndexOf(':');
        if (at < 0) {
            at = ref.lastIndexOf('.');
        }
        if (at <= 0 || at == ref.length() - 1) {
            return null;
        }
        return new String[] {ref.substring(0, at).trim(), ref.substring(at + 1).trim()};
    }

    /** Valid pin number from a number or a pin name of the template ({@code A}, {@code +}). */
    private static int pinNumber(@NonNull String pin, @NonNull ImportedSchematic.Part part) {
        ImportTemplates.Info template = ImportTemplates.find(part.templateCode);
        if (template == null) {
            return 0;
        }
        int number = parsePinNumber(pin);
        if (number > 0) {
            return number <= template.pinCount() ? number : 0;
        }
        for (int i = 1; i <= template.pinCount(); i++) {
            if (!template.pinHint(i).isEmpty() && template.pinHint(i).equalsIgnoreCase(pin)) {
                return i;
            }
        }
        return 0;
    }

    /** Positive integer or 0. */
    private static int parsePinNumber(@NonNull String pin) {
        if (pin.isEmpty() || pin.length() > 4) {
            return 0;
        }
        for (int i = 0; i < pin.length(); i++) {
            if (pin.charAt(i) < '0' || pin.charAt(i) > '9') {
                return 0;
            }
        }
        return Integer.parseInt(pin);
    }

    @NonNull
    private static NetType netType(@Nullable String type, @NonNull String name) {
        if (type != null) {
            for (NetType t : NetType.values()) {
                if (t.name().equalsIgnoreCase(type.trim())) {
                    return t;
                }
            }
        }
        String n = key(name);
        if (n.equals("GND") || n.equals("VSS") || n.equals("0V")) {
            return NetType.GND;
        }
        return n.equals("VCC") || n.equals("VDD") || n.startsWith("+")
                ? NetType.POWER : NetType.SIGNAL;
    }

    // ------------------------------------------------------------------ text helpers

    private static void addAiNotes(@Nullable Object raw, @NonNull Notes notes) {
        List<Object> list = new ArrayList<>(MiniJson.list(raw));
        if (raw instanceof String) {
            list.add(raw);
        }
        for (Object n : list) {
            String text = clip(MiniJson.string(n), MAX_NOTE_CHARS);
            if (!text.isEmpty() && notes.ai.size() < MAX_AI_NOTES) {
                notes.ai.add(text);
            }
        }
    }

    /** Text of a string or number ({@code 330 -> "330"}), {@code ""} otherwise. */
    @NonNull
    private static String text(@Nullable Object value) {
        if (value instanceof Double) {
            return BigDecimal.valueOf((Double) value).stripTrailingZeros().toPlainString();
        }
        return value instanceof String ? (String) value : "";
    }

    /**
     * Trimmed designator without spaces; Cyrillic look-alikes become Latin, because technical
     * names are always Latin in the app (ADR-006) and the model may mix both alphabets.
     */
    @NonNull
    static String designator(@NonNull String raw) {
        StringBuilder sb = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length() && sb.length() < MAX_DESIGNATOR_CHARS; i++) {
            char c = raw.charAt(i);
            if (Character.isWhitespace(c) || Character.isISOControl(c)) {
                continue;
            }
            int at = CYRILLIC.indexOf(Character.toUpperCase(c));
            sb.append(at >= 0 ? LATIN.charAt(at) : c);
        }
        return sb.toString();
    }

    /** One line of at most {@code max} characters. */
    @NonNull
    private static String clip(@Nullable String s, int max) {
        if (s == null) {
            return "";
        }
        String t = s.replaceAll("\\s+", " ").trim();
        return t.length() <= max ? t : t.substring(0, max - 1).trim() + "…";
    }

    @NonNull
    private static String key(@NonNull String name) {
        return name.trim().toUpperCase(Locale.ROOT);
    }

    /** Collects remarks: the model's texts first, then one remark per kind with all its items. */
    private static final class Notes {
        final Set<String> ai = new LinkedHashSet<>();
        final Map<ImportNote.Code, Collection<String>> found = new LinkedHashMap<>();
        boolean tooLarge;

        void add(@NonNull ImportNote.Code code, @NonNull String item) {
            found.computeIfAbsent(code, c -> new LinkedHashSet<>()).add(item);
        }

        @NonNull
        List<ImportNote> build() {
            List<ImportNote> out = new ArrayList<>();
            for (String text : ai) {
                out.add(new ImportNote(ImportNote.Code.AI_TEXT,
                        Collections.singletonList(text)));
            }
            for (Map.Entry<ImportNote.Code, Collection<String>> e : found.entrySet()) {
                out.add(new ImportNote(e.getKey(), new ArrayList<>(e.getValue())));
            }
            if (tooLarge) {
                out.add(new ImportNote(ImportNote.Code.TOO_LARGE, Collections.emptyList()));
            }
            return out;
        }
    }
}
