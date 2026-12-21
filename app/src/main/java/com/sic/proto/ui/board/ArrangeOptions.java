package com.sic.proto.ui.board;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.sic.proto.domain.placement.PlacementPreset;

import java.util.Locale;
import java.util.Objects;

/**
 * What the user chose in the "Arrange options" panel (Screen 5): a preset or custom weights of
 * the placement cost (ADR-004 + ADR-010 neatness) and whether the AI layout advisor runs first.
 * Every weight is clamped to its slider range and snapped to the slider step, so the values can
 * always be shown on the sliders. Immutable, pure Java.
 */
public final class ArrangeOptions {

    /** Slider range of one weight. */
    public static final class Range {
        public final double min;
        public final double max;
        public final double step;

        Range(double min, double max, double step) {
            this.min = min;
            this.max = max;
            this.step = step;
        }

        /** Clamps to {@code [min, max]} and rounds to the nearest step; not finite → min. */
        public double snap(double value) {
            if (!Double.isFinite(value)) {
                return min;
            }
            double clamped = Math.max(min, Math.min(max, value));
            double snapped = min + Math.round((clamped - min) / step) * step;
            return Math.max(min, Math.min(max, snapped));
        }

        /** {@code true} when the step is whole, i.e. values show without decimals. */
        public boolean isIntegral() {
            return step == Math.rint(step);
        }
    }

    public static final Range CROSSINGS = new Range(0.0, 60.0, 1.0);
    public static final Range WIRE_LENGTH = new Range(0.0, 4.0, 0.5);
    public static final Range CLEARANCE = new Range(0.0, 25.0, 1.0);
    public static final Range CONNECTOR_EDGE = new Range(0.0, 6.0, 0.5);
    public static final Range AESTHETICS = new Range(0.0, 5.0, 0.5);

    /** The preset the weights come from, {@code null} for custom weights. */
    @Nullable
    public final PlacementPreset preset;
    public final double weightCrossings;
    public final double weightWireLength;
    public final double weightClearance;
    public final double weightConnectorEdge;
    public final double weightAesthetics;
    /** Ask the layout advisor (Gemini, offline fallback) for neatness rules before placing. */
    public final boolean useAiAdvisor;
    /**
     * Pin the advisor's anchor parts first and anneal the rest around them (TASK-012); only
     * used with {@link #useAiAdvisor}.
     */
    public final boolean pinAiAnchors;

    /** Options with AI anchors pinned (the default). */
    public ArrangeOptions(@Nullable PlacementPreset preset, double weightCrossings,
            double weightWireLength, double weightClearance, double weightConnectorEdge,
            double weightAesthetics, boolean useAiAdvisor) {
        this(preset, weightCrossings, weightWireLength, weightClearance, weightConnectorEdge,
                weightAesthetics, useAiAdvisor, true);
    }

    public ArrangeOptions(@Nullable PlacementPreset preset, double weightCrossings,
            double weightWireLength, double weightClearance, double weightConnectorEdge,
            double weightAesthetics, boolean useAiAdvisor, boolean pinAiAnchors) {
        this.pinAiAnchors = pinAiAnchors;
        this.preset = preset;
        this.weightCrossings = CROSSINGS.snap(weightCrossings);
        this.weightWireLength = WIRE_LENGTH.snap(weightWireLength);
        this.weightClearance = CLEARANCE.snap(weightClearance);
        this.weightConnectorEdge = CONNECTOR_EDGE.snap(weightConnectorEdge);
        this.weightAesthetics = AESTHETICS.snap(weightAesthetics);
        this.useAiAdvisor = useAiAdvisor;
    }

    /** First start: the balanced ADR-004 weights, AI off. */
    @NonNull
    public static ArrangeOptions defaults() {
        return ofPreset(PlacementPreset.BALANCED, false);
    }

    /**
     * The preset's weights. {@link PlacementPreset#NEAT_AESTHETIC} always turns the AI advisor
     * on (neatness needs rules to work with).
     */
    @NonNull
    public static ArrangeOptions ofPreset(@NonNull PlacementPreset preset, boolean useAiAdvisor) {
        return new ArrangeOptions(preset, preset.crossings, preset.wireLength, preset.clearance,
                preset.connectorEdge, preset.aesthetics,
                useAiAdvisor || preset == PlacementPreset.NEAT_AESTHETIC, true);
    }

    /** Switches to a preset, keeping the AI choices (or turning AI on for the neat preset). */
    @NonNull
    public ArrangeOptions withPreset(@NonNull PlacementPreset newPreset) {
        return ofPreset(newPreset, useAiAdvisor).withPinAiAnchors(pinAiAnchors);
    }

    /** Custom weights: the preset is dropped. */
    @NonNull
    public ArrangeOptions withWeights(double crossings, double wireLength, double clearance,
            double connectorEdge, double aesthetics) {
        return new ArrangeOptions(null, crossings, wireLength, clearance, connectorEdge,
                aesthetics, useAiAdvisor, pinAiAnchors);
    }

    @NonNull
    public ArrangeOptions withUseAiAdvisor(boolean value) {
        return new ArrangeOptions(preset, weightCrossings, weightWireLength, weightClearance,
                weightConnectorEdge, weightAesthetics, value, pinAiAnchors);
    }

    @NonNull
    public ArrangeOptions withPinAiAnchors(boolean value) {
        return new ArrangeOptions(preset, weightCrossings, weightWireLength, weightClearance,
                weightConnectorEdge, weightAesthetics, useAiAdvisor, value);
    }

    public boolean isCustom() {
        return preset == null;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof ArrangeOptions)) {
            return false;
        }
        ArrangeOptions that = (ArrangeOptions) o;
        return preset == that.preset
                && Double.compare(weightCrossings, that.weightCrossings) == 0
                && Double.compare(weightWireLength, that.weightWireLength) == 0
                && Double.compare(weightClearance, that.weightClearance) == 0
                && Double.compare(weightConnectorEdge, that.weightConnectorEdge) == 0
                && Double.compare(weightAesthetics, that.weightAesthetics) == 0
                && useAiAdvisor == that.useAiAdvisor
                && pinAiAnchors == that.pinAiAnchors;
    }

    @Override
    public int hashCode() {
        return Objects.hash(preset, weightCrossings, weightWireLength, weightClearance,
                weightConnectorEdge, weightAesthetics, useAiAdvisor, pinAiAnchors);
    }

    @NonNull
    @Override
    public String toString() {
        return String.format(Locale.ROOT,
                "ArrangeOptions{%s, cross=%.1f, wire=%.1f, clear=%.1f, edge=%.1f, aesth=%.1f, ai=%b,"
                        + " anchors=%b}",
                preset != null ? preset.name() : "CUSTOM", weightCrossings, weightWireLength,
                weightClearance, weightConnectorEdge, weightAesthetics, useAiAdvisor,
                pinAiAnchors);
    }
}
