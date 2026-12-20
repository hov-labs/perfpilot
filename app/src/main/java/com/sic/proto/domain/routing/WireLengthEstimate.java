package com.sic.proto.domain.routing;

import androidx.annotation.NonNull;

import java.util.Locale;
import java.util.Objects;

/**
 * Per-net wire length breakdown computed from actual routed segments, jumper body clearances,
 * routing slack, and solder lead stripping margins.
 */
public final class WireLengthEstimate {
    public final long netId;
    @NonNull
    public final String netName;
    /** Actual routed path length (including detours and bends), in mm. */
    public final double routeLengthMm;
    /** Vertical rise/drop allowance for jumpers clearing board / component heights, in mm. */
    public final double heightAllowanceMm;
    /** Total stripping/soldering allowance across wire ends, in mm. */
    public final double solderMarginMm;
    /** Recommended cut wire length: {@code routeLengthMm * slack + heightAllowanceMm + solderMarginMm}. */
    public final double totalCutLengthMm;
    public final int jumperCount;
    public final int bendCount;

    public WireLengthEstimate(
            long netId,
            @NonNull String netName,
            double routeLengthMm,
            double heightAllowanceMm,
            double solderMarginMm,
            double totalCutLengthMm,
            int jumperCount,
            int bendCount) {
        this.netId = netId;
        this.netName = netName;
        this.routeLengthMm = routeLengthMm;
        this.heightAllowanceMm = heightAllowanceMm;
        this.solderMarginMm = solderMarginMm;
        this.totalCutLengthMm = totalCutLengthMm;
        this.jumperCount = jumperCount;
        this.bendCount = bendCount;
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof WireLengthEstimate)) {
            return false;
        }
        WireLengthEstimate other = (WireLengthEstimate) obj;
        return netId == other.netId
                && netName.equals(other.netName)
                && Double.compare(other.routeLengthMm, routeLengthMm) == 0
                && Double.compare(other.heightAllowanceMm, heightAllowanceMm) == 0
                && Double.compare(other.solderMarginMm, solderMarginMm) == 0
                && Double.compare(other.totalCutLengthMm, totalCutLengthMm) == 0
                && jumperCount == other.jumperCount
                && bendCount == other.bendCount;
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                netId, netName, routeLengthMm, heightAllowanceMm,
                solderMarginMm, totalCutLengthMm, jumperCount, bendCount);
    }

    @Override
    public String toString() {
        return String.format(
                Locale.US,
                "WireLengthEstimate{%s: route=%.2fmm, height=%.2fmm, solder=%.2fmm, cut=%.2fmm, jumpers=%d, bends=%d}",
                netName, routeLengthMm, heightAllowanceMm, solderMarginMm,
                totalCutLengthMm, jumperCount, bendCount);
    }
}
