package com.sic.proto.domain.placement;

import java.util.Locale;
import java.util.Objects;

/**
 * Immutable quality metrics and weighted cost for a component placement state (ADR-004).
 */
public final class PlacementMetrics {
    public static final PlacementMetrics ZERO = new PlacementMetrics(0.0, 0, 0, 0.0, 0, 0.0);

    /** Sum of Manhattan MST wire lengths across all nets, in millimeters. */
    public final double totalWireLengthMm;
    /** Number of strict crossings between MST edges of distinct nets (estimated jumpers). */
    public final int estimatedJumpers;
    /** Number of non-overlapping component pairs whose body gap is below {@code minClearanceUnits}. */
    public final int tightClearancePairs;
    /** Sum of distances from unlocked connectors to their nearest board edge, in millimeters. */
    public final double connectorEdgeDistanceMm;
    /** Number of colliding/overlapping component pairs (must be 0 for a feasible layout). */
    public final int overlapCount;
    /** Weighted scalar objective value according to {@link PlacementConfig}. */
    public final double totalCost;
    /** Sum of weighted neatness-rule violations in mm (ADR-010); {@code 0} without rules. */
    public final double aestheticPenalty;

    public PlacementMetrics(
            double totalWireLengthMm,
            int estimatedJumpers,
            int tightClearancePairs,
            double connectorEdgeDistanceMm,
            int overlapCount,
            double totalCost) {
        this(totalWireLengthMm, estimatedJumpers, tightClearancePairs, connectorEdgeDistanceMm,
                overlapCount, totalCost, 0.0);
    }

    public PlacementMetrics(
            double totalWireLengthMm,
            int estimatedJumpers,
            int tightClearancePairs,
            double connectorEdgeDistanceMm,
            int overlapCount,
            double totalCost,
            double aestheticPenalty) {
        this.aestheticPenalty = aestheticPenalty;
        this.totalWireLengthMm = totalWireLengthMm;
        this.estimatedJumpers = estimatedJumpers;
        this.tightClearancePairs = tightClearancePairs;
        this.connectorEdgeDistanceMm = connectorEdgeDistanceMm;
        this.overlapCount = overlapCount;
        this.totalCost = totalCost;
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof PlacementMetrics)) {
            return false;
        }
        PlacementMetrics other = (PlacementMetrics) obj;
        return Double.compare(other.totalWireLengthMm, totalWireLengthMm) == 0
                && estimatedJumpers == other.estimatedJumpers
                && tightClearancePairs == other.tightClearancePairs
                && Double.compare(other.connectorEdgeDistanceMm, connectorEdgeDistanceMm) == 0
                && overlapCount == other.overlapCount
                && Double.compare(other.totalCost, totalCost) == 0
                && Double.compare(other.aestheticPenalty, aestheticPenalty) == 0;
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                totalWireLengthMm, estimatedJumpers, tightClearancePairs,
                connectorEdgeDistanceMm, overlapCount, totalCost, aestheticPenalty);
    }

    @Override
    public String toString() {
        String base = String.format(
                Locale.US,
                "PlacementMetrics{wire=%.2fmm, jumpers=%d, tight=%d, connEdge=%.2fmm, overlaps=%d, cost=%.2f}",
                totalWireLengthMm, estimatedJumpers, tightClearancePairs,
                connectorEdgeDistanceMm, overlapCount, totalCost);
        return aestheticPenalty == 0.0 ? base : base.substring(0, base.length() - 1)
                + String.format(Locale.US, ", aesthetic=%.2fmm}", aestheticPenalty);
    }
}
