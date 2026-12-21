package com.sic.proto.domain.ai;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.sic.proto.domain.placement.AestheticRule;
import com.sic.proto.domain.placement.AnchorSpec;
import com.sic.proto.domain.placement.PlacementConfig;
import com.sic.proto.domain.placement.PlacementPreset;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * What the layout advisor decided for a circuit (ADR-010): what the circuit is, why, the weight
 * preset and the soft neatness rules for the annealer. Never raw coordinates. Immutable.
 */
public final class LayoutPlan {

    /** Where the plan came from. */
    public enum Source {
        /** Gemini understood the circuit. */
        GEMINI,
        /** The deterministic on-device analyzer (no key, no network or a bad answer). */
        OFFLINE_FALLBACK
    }

    @NonNull
    public final Source source;
    @NonNull
    public final String circuitName;
    @NonNull
    public final String explanation;
    @NonNull
    public final List<AestheticRule> rules;
    @NonNull
    public final PlacementPreset recommendedPreset;
    /** Why the offline analyzer was used ({@code NO_API_KEY}, {@code NETWORK_ERROR}, ...). */
    @Nullable
    public final String fallbackReason;
    /**
     * Key parts to pin before annealing (TASK-012): LED bars, connectors, edge regulators, the
     * main IC. Empty when the plan has none.
     */
    @NonNull
    public final List<AnchorSpec> anchors;

    public LayoutPlan(@NonNull Source source, @NonNull String circuitName,
            @NonNull String explanation, @NonNull List<AestheticRule> rules,
            @NonNull PlacementPreset recommendedPreset, @Nullable String fallbackReason) {
        this(source, circuitName, explanation, rules, recommendedPreset, fallbackReason,
                Collections.<AnchorSpec>emptyList());
    }

    public LayoutPlan(@NonNull Source source, @NonNull String circuitName,
            @NonNull String explanation, @NonNull List<AestheticRule> rules,
            @NonNull PlacementPreset recommendedPreset, @Nullable String fallbackReason,
            @NonNull List<AnchorSpec> anchors) {
        this.anchors = Collections.unmodifiableList(new ArrayList<>(anchors));
        this.source = Objects.requireNonNull(source, "source");
        this.circuitName = Objects.requireNonNull(circuitName, "circuitName");
        this.explanation = Objects.requireNonNull(explanation, "explanation");
        this.rules = Collections.unmodifiableList(new ArrayList<>(rules));
        this.recommendedPreset = Objects.requireNonNull(recommendedPreset, "recommendedPreset");
        this.fallbackReason = fallbackReason;
    }

    /** Same plan marked as an offline fallback for {@code reason}. */
    @NonNull
    public LayoutPlan asFallback(@NonNull String reason) {
        return new LayoutPlan(Source.OFFLINE_FALLBACK, circuitName, explanation, rules,
                recommendedPreset, reason, anchors);
    }

    /** Annealer config: the recommended preset's weights with this plan's rules. */
    @NonNull
    public PlacementConfig toConfig() {
        return recommendedPreset.toConfig(rules);
    }

    /** Builder of {@link #toConfig()} (to add a seed, a time budget, ...). */
    @NonNull
    public PlacementConfig.Builder configBuilder() {
        return recommendedPreset.builder().aestheticRules(rules);
    }

    @NonNull
    @Override
    public String toString() {
        return "LayoutPlan{" + source + (fallbackReason != null ? "/" + fallbackReason : "")
                + ", '" + circuitName + "', " + recommendedPreset + ", " + rules
                + (anchors.isEmpty() ? "" : ", anchors=" + anchors) + "}";
    }
}
