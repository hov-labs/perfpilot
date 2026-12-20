package com.sic.proto.domain.routing;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.sic.proto.data.entity.RouteSegmentEntity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Immutable result produced by {@link GridRouter}, including merged orthogonal segments,
 * per-net wire cut-length estimates, jumper counts, and completion status.
 */
public final class RoutingResult {
    @NonNull
    public final List<RoutedSegment> segments;
    @NonNull
    public final List<WireLengthEstimate> wireEstimates;
    public final int unroutedPairs;
    public final double totalRouteLengthMm;
    public final double totalCutLengthMm;
    public final int totalJumpers;
    public final boolean complete;

    public RoutingResult(
            @NonNull List<RoutedSegment> segments,
            @NonNull List<WireLengthEstimate> wireEstimates,
            int unroutedPairs,
            double totalRouteLengthMm,
            double totalCutLengthMm,
            int totalJumpers,
            boolean complete) {
        this.segments = Collections.unmodifiableList(new ArrayList<>(segments));
        this.wireEstimates = Collections.unmodifiableList(new ArrayList<>(wireEstimates));
        this.unroutedPairs = unroutedPairs;
        this.totalRouteLengthMm = totalRouteLengthMm;
        this.totalCutLengthMm = totalCutLengthMm;
        this.totalJumpers = totalJumpers;
        this.complete = complete;
    }

    /** Converts all routed segments into Room {@link RouteSegmentEntity} rows for persistence. */
    @NonNull
    public List<RouteSegmentEntity> toRouteSegmentEntities(long projectId) {
        List<RouteSegmentEntity> entities = new ArrayList<>(segments.size());
        for (RoutedSegment seg : segments) {
            entities.add(seg.toEntity(projectId));
        }
        return entities;
    }

    /** Looks up the {@link WireLengthEstimate} for a specific net, or {@code null} if absent. */
    @Nullable
    public WireLengthEstimate findWireEstimate(long netId) {
        for (WireLengthEstimate est : wireEstimates) {
            if (est.netId == netId) {
                return est;
            }
        }
        return null;
    }
}
