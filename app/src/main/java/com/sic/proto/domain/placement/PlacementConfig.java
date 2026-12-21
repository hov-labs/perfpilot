package com.sic.proto.domain.placement;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.sic.proto.data.model.BoardGeometry;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Immutable configuration of cost weights and Simulated Annealing parameters (ADR-004), plus the
 * optional neatness rules of ADR-010 ({@link #weightAesthetics} is {@code 0} by default, so the
 * default cost is exactly the ADR-004 one).
 */
public final class PlacementConfig {
    public static final double DEFAULT_WEIGHT_WIRE_LENGTH = 1.0;
    public static final double DEFAULT_WEIGHT_CROSSINGS = 25.0;
    public static final double DEFAULT_WEIGHT_CLEARANCE = 10.0;
    public static final double DEFAULT_WEIGHT_CONNECTOR_EDGE = 2.0;
    /** Neatness rules are off unless a preset or caller turns them on (ADR-010). */
    public static final double DEFAULT_WEIGHT_AESTHETICS = 0.0;
    public static final int DEFAULT_MIN_CLEARANCE_UNITS = BoardGeometry.DEFAULT_GRID_STEP_UNITS;

    public static final double DEFAULT_INITIAL_TEMP = 200.0;
    public static final double DEFAULT_MIN_TEMP = 0.5;
    public static final double DEFAULT_COOLING_ALPHA = 0.995;
    public static final int DEFAULT_RESTARTS = 3;
    public static final int DEFAULT_MAX_ITERATIONS_PER_RESTART = 8000;
    public static final long DEFAULT_TIME_BUDGET_MS = 1500L;

    public final double weightWireLength;
    public final double weightCrossings;
    public final double weightClearance;
    public final double weightConnectorEdge;
    /** Weight of {@link PlacementMetrics#aestheticPenalty} (mm of rule violation). */
    public final double weightAesthetics;
    /** Soft neatness rules (ADR-010); empty by default. */
    @NonNull
    public final List<AestheticRule> aestheticRules;
    public final int minClearanceUnits;

    public final double initialTemp;
    public final double minTemp;
    public final double coolingAlpha;
    public final int restarts;
    public final int maxIterationsPerRestart;
    public final long timeBudgetMs;
    @Nullable
    public final Long seed;

    private PlacementConfig(@NonNull Builder builder) {
        this.weightWireLength = builder.weightWireLength;
        this.weightCrossings = builder.weightCrossings;
        this.weightClearance = builder.weightClearance;
        this.weightConnectorEdge = builder.weightConnectorEdge;
        this.weightAesthetics = builder.weightAesthetics;
        this.aestheticRules = Collections.unmodifiableList(
                new ArrayList<>(builder.aestheticRules));
        this.minClearanceUnits = builder.minClearanceUnits;
        this.initialTemp = builder.initialTemp;
        this.minTemp = builder.minTemp;
        this.coolingAlpha = builder.coolingAlpha;
        this.restarts = builder.restarts;
        this.maxIterationsPerRestart = builder.maxIterationsPerRestart;
        this.timeBudgetMs = builder.timeBudgetMs;
        this.seed = builder.seed;
    }

    /** Returns the default ADR-004 configuration. */
    @NonNull
    public static PlacementConfig defaults() {
        return new Builder().build();
    }

    /** Returns a new {@link Builder} initialized with ADR-004 default values. */
    @NonNull
    public static Builder builder() {
        return new Builder();
    }

    /** Returns a {@link Builder} pre-populated with this configuration's values. */
    @NonNull
    public Builder toBuilder() {
        return new Builder()
                .weightWireLength(weightWireLength)
                .weightCrossings(weightCrossings)
                .weightClearance(weightClearance)
                .weightConnectorEdge(weightConnectorEdge)
                .weightAesthetics(weightAesthetics)
                .aestheticRules(aestheticRules)
                .minClearanceUnits(minClearanceUnits)
                .initialTemp(initialTemp)
                .minTemp(minTemp)
                .coolingAlpha(coolingAlpha)
                .restarts(restarts)
                .maxIterationsPerRestart(maxIterationsPerRestart)
                .timeBudgetMs(timeBudgetMs)
                .seed(seed);
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof PlacementConfig)) {
            return false;
        }
        PlacementConfig other = (PlacementConfig) obj;
        return Double.compare(other.weightWireLength, weightWireLength) == 0
                && Double.compare(other.weightCrossings, weightCrossings) == 0
                && Double.compare(other.weightClearance, weightClearance) == 0
                && Double.compare(other.weightConnectorEdge, weightConnectorEdge) == 0
                && Double.compare(other.weightAesthetics, weightAesthetics) == 0
                && aestheticRules.equals(other.aestheticRules)
                && minClearanceUnits == other.minClearanceUnits
                && Double.compare(other.initialTemp, initialTemp) == 0
                && Double.compare(other.minTemp, minTemp) == 0
                && Double.compare(other.coolingAlpha, coolingAlpha) == 0
                && restarts == other.restarts
                && maxIterationsPerRestart == other.maxIterationsPerRestart
                && timeBudgetMs == other.timeBudgetMs
                && Objects.equals(seed, other.seed);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                weightWireLength, weightCrossings, weightClearance, weightConnectorEdge,
                weightAesthetics, aestheticRules, minClearanceUnits, initialTemp, minTemp, coolingAlpha,
                restarts, maxIterationsPerRestart, timeBudgetMs, seed);
    }

    /** Mutable builder for {@link PlacementConfig}. */
    public static final class Builder {
        private double weightWireLength = DEFAULT_WEIGHT_WIRE_LENGTH;
        private double weightCrossings = DEFAULT_WEIGHT_CROSSINGS;
        private double weightClearance = DEFAULT_WEIGHT_CLEARANCE;
        private double weightConnectorEdge = DEFAULT_WEIGHT_CONNECTOR_EDGE;
        private double weightAesthetics = DEFAULT_WEIGHT_AESTHETICS;
        @NonNull
        private List<AestheticRule> aestheticRules = Collections.emptyList();
        private int minClearanceUnits = DEFAULT_MIN_CLEARANCE_UNITS;

        private double initialTemp = DEFAULT_INITIAL_TEMP;
        private double minTemp = DEFAULT_MIN_TEMP;
        private double coolingAlpha = DEFAULT_COOLING_ALPHA;
        private int restarts = DEFAULT_RESTARTS;
        private int maxIterationsPerRestart = DEFAULT_MAX_ITERATIONS_PER_RESTART;
        private long timeBudgetMs = DEFAULT_TIME_BUDGET_MS;
        @Nullable
        private Long seed = null;

        @NonNull
        public Builder weightWireLength(double value) {
            this.weightWireLength = value;
            return this;
        }

        @NonNull
        public Builder weightCrossings(double value) {
            this.weightCrossings = value;
            return this;
        }

        @NonNull
        public Builder weightClearance(double value) {
            this.weightClearance = value;
            return this;
        }

        @NonNull
        public Builder weightConnectorEdge(double value) {
            this.weightConnectorEdge = value;
            return this;
        }

        @NonNull
        public Builder weightAesthetics(double value) {
            this.weightAesthetics = value;
            return this;
        }

        @NonNull
        public Builder aestheticRules(@NonNull List<AestheticRule> value) {
            for (AestheticRule r : value) {
                Objects.requireNonNull(r, "aesthetic rule");
            }
            this.aestheticRules = new ArrayList<>(value);
            return this;
        }

        @NonNull
        public Builder minClearanceUnits(int value) {
            this.minClearanceUnits = value;
            return this;
        }

        @NonNull
        public Builder initialTemp(double value) {
            this.initialTemp = value;
            return this;
        }

        @NonNull
        public Builder minTemp(double value) {
            this.minTemp = value;
            return this;
        }

        @NonNull
        public Builder coolingAlpha(double value) {
            this.coolingAlpha = value;
            return this;
        }

        @NonNull
        public Builder restarts(int value) {
            this.restarts = value;
            return this;
        }

        @NonNull
        public Builder maxIterationsPerRestart(int value) {
            this.maxIterationsPerRestart = value;
            return this;
        }

        @NonNull
        public Builder timeBudgetMs(long value) {
            this.timeBudgetMs = value;
            return this;
        }

        @NonNull
        public Builder seed(@Nullable Long value) {
            this.seed = value;
            return this;
        }

        @NonNull
        public PlacementConfig build() {
            if (weightWireLength < 0.0 || weightCrossings < 0.0
                    || weightClearance < 0.0 || weightConnectorEdge < 0.0
                    || !(weightAesthetics >= 0.0) || Double.isInfinite(weightAesthetics)) {
                throw new IllegalArgumentException("Cost weights must be non-negative");
            }
            if (minClearanceUnits < 0) {
                throw new IllegalArgumentException("minClearanceUnits must be non-negative");
            }
            if (!(initialTemp > 0.0) || !(minTemp > 0.0) || minTemp > initialTemp) {
                throw new IllegalArgumentException(
                        "Temperatures must satisfy 0 < minTemp <= initialTemp");
            }
            if (!(coolingAlpha > 0.0 && coolingAlpha < 1.0)) {
                throw new IllegalArgumentException("coolingAlpha must be in (0, 1)");
            }
            if (restarts < 1) {
                throw new IllegalArgumentException("restarts must be >= 1");
            }
            if (maxIterationsPerRestart < 0) {
                throw new IllegalArgumentException("maxIterationsPerRestart must be >= 0");
            }
            if (timeBudgetMs < 0L) {
                throw new IllegalArgumentException("timeBudgetMs must be >= 0");
            }
            return new PlacementConfig(this);
        }
    }
}
