package com.sic.proto.domain.ai;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.sic.proto.domain.placement.AestheticRule;
import com.sic.proto.domain.placement.AnchorSpec;
import com.sic.proto.domain.placement.PlacementPreset;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Strict reader of the layout advisor's answer (ADR-010). Takes the Gemini
 * {@code generateContent} response, pulls the model text out of
 * {@code candidates[0].content.parts[*].text} and reads
 * <pre>
 * {"circuitName": "...", "explanation": "...", "recommendedPreset": "NEAT_AESTHETIC",
 *  "rules": [{"type": "ALIGN_ROW", "designators": ["LED1", "LED2"], "edge": "TOP",
 *             "anchor": null, "maxDistanceMm": 12, "weight": 1.0}, ...]}
 * </pre>
 * Rules are cleaned against the real designators: invented ones are dropped, as are rules left
 * without enough parts; weights and distances are clamped. Pure Java on {@link MiniJson}.
 */
public final class LayoutPlanJsonParser {

    static final int MAX_NAME_CHARS = 120;
    static final int MAX_EXPLANATION_CHARS = 1500;
    static final int MAX_RULES = 24;
    static final int MAX_ANCHOR_GROUPS = 6;
    static final double MIN_WEIGHT = 0.1;
    static final double MAX_WEIGHT = 5.0;
    static final double MIN_DISTANCE_MM = 2.0;
    static final double MAX_DISTANCE_MM = 100.0;

    /** What the model said, after cleaning. */
    public static final class ParsedPlan {
        @NonNull
        public final String circuitName;
        @NonNull
        public final String explanation;
        /** {@code null} if missing or unknown. */
        @Nullable
        public final PlacementPreset preset;
        @NonNull
        public final List<AestheticRule> rules;
        /** Rules dropped as invalid or referring only to unknown parts. */
        public final int droppedRules;
        /** Valid anchor groups: real parts only, each part in one group, at most 6 groups. */
        @NonNull
        public final List<AnchorSpec> anchors;

        ParsedPlan(@NonNull String circuitName, @NonNull String explanation,
                @Nullable PlacementPreset preset, @NonNull List<AestheticRule> rules,
                int droppedRules, @NonNull List<AnchorSpec> anchors) {
            this.anchors = anchors;
            this.circuitName = circuitName;
            this.explanation = explanation;
            this.preset = preset;
            this.rules = rules;
            this.droppedRules = droppedRules;
        }
    }

    private LayoutPlanJsonParser() {
    }

    /**
     * The model's text from a {@code generateContent} response: all non-thought parts of the
     * first candidate, joined.
     */
    @NonNull
    public static String extractModelText(@NonNull String responseBody)
            throws MiniJson.JsonException {
        Object root = MiniJson.parse(responseBody);
        Object parts = MiniJson.get(MiniJson.get(
                MiniJson.at(MiniJson.get(root, "candidates"), 0), "content"), "parts");
        StringBuilder sb = new StringBuilder();
        for (Object part : MiniJson.list(parts)) {
            if (Boolean.TRUE.equals(MiniJson.get(part, "thought"))) {
                continue;
            }
            String text = MiniJson.string(MiniJson.get(part, "text"));
            if (text != null) {
                sb.append(text);
            }
        }
        if (sb.length() == 0) {
            throw new MiniJson.JsonException("no candidate text");
        }
        return sb.toString();
    }

    /**
     * Reads the plan JSON (also tolerates a {@code ```json} fence around it) and keeps only rules
     * whose parts exist in {@code knownDesignators} (case-insensitive; the netlist's spelling is
     * used).
     */
    @NonNull
    public static ParsedPlan parsePlan(@NonNull String modelText,
            @NonNull Set<String> knownDesignators) throws MiniJson.JsonException {
        Object root = MiniJson.parse(stripFence(modelText));
        if (!(root instanceof Map)) {
            throw new MiniJson.JsonException("plan is not an object");
        }
        Map<String, String> known = new HashMap<>();
        for (String d : knownDesignators) {
            if (d != null) {
                known.put(key(d), d.trim());
            }
        }
        String name = clip(MiniJson.string(MiniJson.get(root, "circuitName")), MAX_NAME_CHARS);
        String explanation = clip(MiniJson.string(MiniJson.get(root, "explanation")),
                MAX_EXPLANATION_CHARS);
        String presetName = MiniJson.string(MiniJson.get(root, "recommendedPreset"));
        PlacementPreset preset = presetName == null ? null : parsePreset(presetName);

        List<AestheticRule> rules = new ArrayList<>();
        int dropped = 0;
        for (Object raw : MiniJson.list(MiniJson.get(root, "rules"))) {
            AestheticRule rule = rule(raw, known);
            if (rule == null || rules.size() >= MAX_RULES) {
                dropped++;
            } else if (!rules.contains(rule)) {
                rules.add(rule);
            }
        }
        return new ParsedPlan(name, explanation, preset, rules, dropped,
                anchors(MiniJson.get(root, "anchors"), known));
    }

    /**
     * Optional {@code "anchors": [{"designators": [...], "zone": "TOP_ROW", "uniformRotation":
     * true}]}: unknown zones and parts are dropped, a part already used by an earlier group is
     * dropped, empty groups are dropped, at most {@link #MAX_ANCHOR_GROUPS} groups.
     */
    @NonNull
    private static List<AnchorSpec> anchors(@Nullable Object raw,
            @NonNull Map<String, String> known) {
        List<AnchorSpec> out = new ArrayList<>();
        Set<String> used = new HashSet<>();
        for (Object group : MiniJson.list(raw)) {
            if (out.size() >= MAX_ANCHOR_GROUPS) {
                break;
            }
            if (!(group instanceof Map)) {
                continue;
            }
            AnchorSpec.AnchorZone zone = AnchorSpec.AnchorZone.parse(
                    MiniJson.string(MiniJson.get(group, "zone")));
            if (zone == null) {
                continue;
            }
            List<String> parts = new ArrayList<>();
            for (Object d : MiniJson.list(MiniJson.get(group, "designators"))) {
                String real = known.get(key(MiniJson.string(d)));
                if (real != null && used.add(real)) {
                    parts.add(real);
                }
            }
            if (parts.isEmpty()) {
                continue;
            }
            Object uniform = MiniJson.get(group, "uniformRotation");
            out.add(new AnchorSpec(parts, zone, !Boolean.FALSE.equals(uniform)));
        }
        return out;
    }

    @Nullable
    private static PlacementPreset parsePreset(@NonNull String name) {
        PlacementPreset p = PlacementPreset.parse(name, PlacementPreset.BALANCED);
        return p.name().equals(name.trim().toUpperCase(Locale.ROOT).replace('-', '_')
                .replace(' ', '_')) ? p : null;
    }

    @Nullable
    private static AestheticRule rule(@Nullable Object raw, @NonNull Map<String, String> known) {
        if (!(raw instanceof Map)) {
            return null;
        }
        String typeName = MiniJson.string(MiniJson.get(raw, "type"));
        AestheticRule.RuleType type = null;
        if (typeName != null) {
            String k = typeName.trim().toUpperCase(Locale.ROOT);
            for (AestheticRule.RuleType t : AestheticRule.RuleType.values()) {
                if (t.name().equals(k)) {
                    type = t;
                }
            }
        }
        if (type == null) {
            return null;
        }
        String anchor = null;
        if (type == AestheticRule.RuleType.KEEP_NEAR) {
            Object a = MiniJson.get(raw, "anchor");
            if (a == null) {
                a = MiniJson.get(raw, "anchorDesignator");
            }
            anchor = known.get(key(MiniJson.string(a)));
            if (anchor == null) {
                return null;
            }
        }
        Set<String> parts = new LinkedHashSet<>();
        Object list = MiniJson.get(raw, "designators");
        if (list == null && type == AestheticRule.RuleType.KEEP_NEAR) {
            list = MiniJson.get(raw, "targets");
        }
        for (Object d : MiniJson.list(list)) {
            String real = known.get(key(MiniJson.string(d)));
            if (real != null && !real.equals(anchor)) {
                parts.add(real);
            }
        }
        int needed = type == AestheticRule.RuleType.ALIGN_ROW
                || type == AestheticRule.RuleType.ALIGN_COLUMN
                || type == AestheticRule.RuleType.PARALLEL_GROUP ? 2 : 1;
        if (parts.size() < needed) {
            return null;
        }
        AestheticRule.BoardEdge edge = AestheticRule.BoardEdge.parse(
                MiniJson.string(MiniJson.get(raw, "edge")));
        double distance = clamp(MiniJson.number(MiniJson.get(raw, "maxDistanceMm"),
                AestheticRule.DEFAULT_MAX_DISTANCE_MM), MIN_DISTANCE_MM, MAX_DISTANCE_MM);
        double weight = clamp(MiniJson.number(MiniJson.get(raw, "weight"),
                AestheticRule.DEFAULT_WEIGHT), MIN_WEIGHT, MAX_WEIGHT);
        return new AestheticRule(type, new ArrayList<>(parts), anchor, edge, distance, weight);
    }

    /** Removes a Markdown code fence the model may wrap the JSON in. */
    @NonNull
    static String stripFence(@NonNull String text) {
        String t = text.trim();
        if (t.startsWith("```")) {
            int firstLine = t.indexOf('\n');
            int end = t.lastIndexOf("```");
            if (firstLine > 0 && end > firstLine) {
                return t.substring(firstLine + 1, end).trim();
            }
        }
        return t;
    }

    @NonNull
    private static String clip(@Nullable String s, int max) {
        if (s == null) {
            return "";
        }
        String t = s.trim();
        return t.length() <= max ? t : t.substring(0, max - 1).trim() + "…";
    }

    @NonNull
    private static String key(@Nullable String designator) {
        return designator == null ? "" : designator.trim().toUpperCase(Locale.ROOT);
    }

    private static double clamp(double v, double min, double max) {
        return Math.max(min, Math.min(max, v));
    }
}
