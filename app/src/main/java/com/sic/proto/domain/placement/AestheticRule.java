package com.sic.proto.domain.placement;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Immutable soft "neatness" rule for the placement cost (ADR-010). Rules never move parts by
 * themselves: {@link PlacementCostEvaluator} turns them into a penalty in millimeters that the
 * annealer weighs with {@link PlacementConfig#weightAesthetics}, so the grid, the board bounds and
 * the no-overlap guarantee of ADR-004 stay in charge. Designators are matched case-insensitively;
 * unknown ones are ignored.
 */
public final class AestheticRule {

    /** What the rule asks for. */
    public enum RuleType {
        /** Parts on one horizontal line, in the given order left to right, evenly spaced. */
        ALIGN_ROW,
        /** Parts on one vertical line, in the given order top to bottom, evenly spaced. */
        ALIGN_COLUMN,
        /** Parts with the same orientation, lined up along one axis. */
        PARALLEL_GROUP,
        /** Parts pulled towards a board edge. */
        EDGE_PREFERENCE,
        /** Targets kept within {@code maxDistanceMm} of the anchor part. */
        KEEP_NEAR,
        /** Parts kept inside the central half of the board. */
        CENTER_ZONE
    }

    /** Board edge a rule refers to ({@link #ANY} = no particular edge / nearest edge). */
    public enum BoardEdge {
        TOP, BOTTOM, LEFT, RIGHT, ANY;

        /** Parses a name case-insensitively; unknown or {@code null} → {@link #ANY}. */
        @NonNull
        public static BoardEdge parse(@Nullable String name) {
            if (name != null) {
                String k = name.trim().toUpperCase(Locale.ROOT);
                for (BoardEdge e : values()) {
                    if (e.name().equals(k)) {
                        return e;
                    }
                }
            }
            return ANY;
        }
    }

    public static final double DEFAULT_WEIGHT = 1.0;
    public static final double DEFAULT_MAX_DISTANCE_MM = 12.0;

    @NonNull
    public final RuleType type;
    /** Parts of the rule; for {@link RuleType#KEEP_NEAR} the targets. Never contains nulls. */
    @NonNull
    public final List<String> designators;
    /** Anchor part of {@link RuleType#KEEP_NEAR}, else {@code null}. */
    @Nullable
    public final String anchorDesignator;
    @NonNull
    public final BoardEdge edge;
    public final double maxDistanceMm;
    public final double weight;

    public AestheticRule(@NonNull RuleType type, @NonNull List<String> designators,
            @Nullable String anchorDesignator, @NonNull BoardEdge edge, double maxDistanceMm,
            double weight) {
        if (!(weight >= 0.0) || Double.isInfinite(weight)) {
            throw new IllegalArgumentException("weight must be finite and >= 0");
        }
        if (!(maxDistanceMm >= 0.0) || Double.isInfinite(maxDistanceMm)) {
            throw new IllegalArgumentException("maxDistanceMm must be finite and >= 0");
        }
        List<String> clean = new ArrayList<>(designators.size());
        for (String d : designators) {
            if (d != null && !d.trim().isEmpty()) {
                clean.add(d.trim());
            }
        }
        this.type = Objects.requireNonNull(type, "type");
        this.designators = Collections.unmodifiableList(clean);
        this.anchorDesignator = anchorDesignator != null && !anchorDesignator.trim().isEmpty()
                ? anchorDesignator.trim() : null;
        this.edge = Objects.requireNonNull(edge, "edge");
        this.maxDistanceMm = maxDistanceMm;
        this.weight = weight;
    }

    @NonNull
    public static AestheticRule alignRow(@NonNull BoardEdge edge, @NonNull String... designators) {
        return new AestheticRule(RuleType.ALIGN_ROW, Arrays.asList(designators), null, edge,
                DEFAULT_MAX_DISTANCE_MM, DEFAULT_WEIGHT);
    }

    @NonNull
    public static AestheticRule alignColumn(@NonNull BoardEdge edge,
            @NonNull String... designators) {
        return new AestheticRule(RuleType.ALIGN_COLUMN, Arrays.asList(designators), null, edge,
                DEFAULT_MAX_DISTANCE_MM, DEFAULT_WEIGHT);
    }

    @NonNull
    public static AestheticRule parallelGroup(@NonNull String... designators) {
        return new AestheticRule(RuleType.PARALLEL_GROUP, Arrays.asList(designators), null,
                BoardEdge.ANY, DEFAULT_MAX_DISTANCE_MM, DEFAULT_WEIGHT);
    }

    @NonNull
    public static AestheticRule edgePreference(@NonNull BoardEdge edge,
            @NonNull String... designators) {
        return new AestheticRule(RuleType.EDGE_PREFERENCE, Arrays.asList(designators), null, edge,
                DEFAULT_MAX_DISTANCE_MM, DEFAULT_WEIGHT);
    }

    @NonNull
    public static AestheticRule keepNear(@NonNull String anchor, double maxDistanceMm,
            @NonNull String... targets) {
        return new AestheticRule(RuleType.KEEP_NEAR, Arrays.asList(targets), anchor,
                BoardEdge.ANY, maxDistanceMm, DEFAULT_WEIGHT);
    }

    @NonNull
    public static AestheticRule centerZone(@NonNull String... designators) {
        return new AestheticRule(RuleType.CENTER_ZONE, Arrays.asList(designators), null,
                BoardEdge.ANY, DEFAULT_MAX_DISTANCE_MM, DEFAULT_WEIGHT);
    }

    /** Same rule with another weight. */
    @NonNull
    public AestheticRule withWeight(double newWeight) {
        return new AestheticRule(type, designators, anchorDesignator, edge, maxDistanceMm,
                newWeight);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof AestheticRule)) {
            return false;
        }
        AestheticRule r = (AestheticRule) o;
        return type == r.type && designators.equals(r.designators)
                && Objects.equals(anchorDesignator, r.anchorDesignator) && edge == r.edge
                && Double.compare(maxDistanceMm, r.maxDistanceMm) == 0
                && Double.compare(weight, r.weight) == 0;
    }

    @Override
    public int hashCode() {
        return Objects.hash(type, designators, anchorDesignator, edge, maxDistanceMm, weight);
    }

    @NonNull
    @Override
    public String toString() {
        return type + (anchorDesignator != null ? "(" + anchorDesignator + " ← " : "(")
                + String.join(", ", designators) + ")"
                + (edge != BoardEdge.ANY ? " @" + edge : "")
                + (weight != DEFAULT_WEIGHT ? String.format(Locale.US, " ×%.2f", weight) : "");
    }
}
