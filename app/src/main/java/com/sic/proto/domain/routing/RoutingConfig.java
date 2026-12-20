package com.sic.proto.domain.routing;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.sic.proto.data.entity.ProjectEntity;

/**
 * Immutable configuration for orthogonal grid routing and wire cut-length estimation.
 */
public final class RoutingConfig {
    public static final double DEFAULT_BEND_PENALTY = 1.5;
    public static final double DEFAULT_JUMPER_PENALTY = 20.0;
    /** Solder/stripping allowance per wire end, in millimeters. */
    public static final double DEFAULT_SOLDER_LEAD_MARGIN_MM = 6.0;
    /** Routing slack multiplier for wire bending and dressing (+10%). */
    public static final double DEFAULT_ROUTING_SLACK_FACTOR = 1.10;
    /** Default clearance height above board for a jumper wire (3.0 mm = 300 units). */
    public static final int DEFAULT_JUMPER_HEIGHT_UNITS = 300;
    /** Extra vertical margin above a crossed component body (1.5 mm = 150 units). */
    public static final int DEFAULT_BODY_CLEARANCE_UNITS = 150;
    /** Safety cap on A* node expansions per pin pair. */
    public static final int DEFAULT_MAX_SEARCH_EXPANSIONS = 120_000;

    /** Routing grid step in {@code 0.01 mm} units; {@code 0} means use {@code ProjectEntity.gridStepUnits}. */
    public final int gridStepUnits;
    public final double bendPenalty;
    public final double jumperPenalty;
    public final double solderLeadMarginMm;
    public final double routingSlackFactor;
    public final int defaultJumperHeightUnits;
    public final int bodyClearanceUnits;
    public final int maxSearchExpansions;

    private RoutingConfig(@NonNull Builder builder) {
        this.gridStepUnits = builder.gridStepUnits;
        this.bendPenalty = builder.bendPenalty;
        this.jumperPenalty = builder.jumperPenalty;
        this.solderLeadMarginMm = builder.solderLeadMarginMm;
        this.routingSlackFactor = builder.routingSlackFactor;
        this.defaultJumperHeightUnits = builder.defaultJumperHeightUnits;
        this.bodyClearanceUnits = builder.bodyClearanceUnits;
        this.maxSearchExpansions = builder.maxSearchExpansions;
    }

    @NonNull
    public static RoutingConfig defaults() {
        return new Builder().build();
    }

    /** Creates a default config explicitly bound to {@code project.gridStepUnits}. */
    @NonNull
    public static RoutingConfig forProject(@Nullable ProjectEntity project) {
        Builder b = new Builder();
        if (project != null && project.gridStepUnits > 0) {
            b.gridStepUnits(project.gridStepUnits);
        }
        return b.build();
    }

    @NonNull
    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private int gridStepUnits = 0;
        private double bendPenalty = DEFAULT_BEND_PENALTY;
        private double jumperPenalty = DEFAULT_JUMPER_PENALTY;
        private double solderLeadMarginMm = DEFAULT_SOLDER_LEAD_MARGIN_MM;
        private double routingSlackFactor = DEFAULT_ROUTING_SLACK_FACTOR;
        private int defaultJumperHeightUnits = DEFAULT_JUMPER_HEIGHT_UNITS;
        private int bodyClearanceUnits = DEFAULT_BODY_CLEARANCE_UNITS;
        private int maxSearchExpansions = DEFAULT_MAX_SEARCH_EXPANSIONS;

        @NonNull
        public Builder gridStepUnits(int value) {
            this.gridStepUnits = value;
            return this;
        }

        @NonNull
        public Builder bendPenalty(double value) {
            this.bendPenalty = value;
            return this;
        }

        @NonNull
        public Builder jumperPenalty(double value) {
            this.jumperPenalty = value;
            return this;
        }

        @NonNull
        public Builder solderLeadMarginMm(double value) {
            this.solderLeadMarginMm = value;
            return this;
        }

        @NonNull
        public Builder routingSlackFactor(double value) {
            this.routingSlackFactor = value;
            return this;
        }

        @NonNull
        public Builder defaultJumperHeightUnits(int value) {
            this.defaultJumperHeightUnits = value;
            return this;
        }

        @NonNull
        public Builder bodyClearanceUnits(int value) {
            this.bodyClearanceUnits = value;
            return this;
        }

        @NonNull
        public Builder maxSearchExpansions(int value) {
            this.maxSearchExpansions = value;
            return this;
        }

        @NonNull
        public RoutingConfig build() {
            if (gridStepUnits < 0) {
                throw new IllegalArgumentException("gridStepUnits must be >= 0");
            }
            if (bendPenalty < 0.0 || jumperPenalty < 0.0) {
                throw new IllegalArgumentException("Penalties must be non-negative");
            }
            if (solderLeadMarginMm < 0.0) {
                throw new IllegalArgumentException("solderLeadMarginMm must be >= 0");
            }
            if (routingSlackFactor < 1.0) {
                throw new IllegalArgumentException("routingSlackFactor must be >= 1.0");
            }
            if (defaultJumperHeightUnits < 0 || bodyClearanceUnits < 0) {
                throw new IllegalArgumentException("Height allowances must be >= 0");
            }
            if (maxSearchExpansions < 1) {
                throw new IllegalArgumentException("maxSearchExpansions must be >= 1");
            }
            return new RoutingConfig(this);
        }
    }
}
