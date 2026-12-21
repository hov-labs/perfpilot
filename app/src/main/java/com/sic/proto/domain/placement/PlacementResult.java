package com.sic.proto.domain.placement;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Immutable output of {@link SimulatedAnnealingPlacer}, containing final component poses,
 * before/after metrics, runtime statistics, and feasibility/cancellation flags.
 */
public final class PlacementResult {
    @NonNull
    public final List<ComponentPose> poses;
    @NonNull
    public final PlacementMetrics initialMetrics;
    @NonNull
    public final PlacementMetrics finalMetrics;
    public final int iterations;
    public final long elapsedMs;
    public final boolean cancelled;
    public final boolean feasible;
    @Nullable
    public final String failureReason;
    /** AI anchor parts that stayed fixed during the run (TASK-012), empty otherwise. */
    @NonNull
    public final List<String> anchoredDesignators;
    /**
     * {@code true} when anchors were asked for but left the other parts no room, so the result
     * comes from a plain run without fixed anchors.
     */
    public final boolean anchorsFallback;

    public PlacementResult(
            @NonNull List<ComponentPose> poses,
            @NonNull PlacementMetrics initialMetrics,
            @NonNull PlacementMetrics finalMetrics,
            int iterations,
            long elapsedMs,
            boolean cancelled,
            boolean feasible,
            @Nullable String failureReason) {
        this(poses, initialMetrics, finalMetrics, iterations, elapsedMs, cancelled, feasible,
                failureReason, Collections.<String>emptyList(), false);
    }

    public PlacementResult(
            @NonNull List<ComponentPose> poses,
            @NonNull PlacementMetrics initialMetrics,
            @NonNull PlacementMetrics finalMetrics,
            int iterations,
            long elapsedMs,
            boolean cancelled,
            boolean feasible,
            @Nullable String failureReason,
            @NonNull List<String> anchoredDesignators,
            boolean anchorsFallback) {
        this.anchoredDesignators =
                Collections.unmodifiableList(new ArrayList<>(anchoredDesignators));
        this.anchorsFallback = anchorsFallback;
        this.poses = Collections.unmodifiableList(new ArrayList<>(poses));
        this.initialMetrics = initialMetrics;
        this.finalMetrics = finalMetrics;
        this.iterations = iterations;
        this.elapsedMs = elapsedMs;
        this.cancelled = cancelled;
        this.feasible = feasible;
        this.failureReason = failureReason;
    }

    /** The same result with anchor information attached. */
    @NonNull
    public PlacementResult withAnchors(@NonNull List<String> anchored, boolean fallback) {
        return new PlacementResult(poses, initialMetrics, finalMetrics, iterations, elapsedMs,
                cancelled, feasible, failureReason, anchored, fallback);
    }

    /** Finds the resulting pose for {@code componentId}, or {@code null} if absent. */
    @Nullable
    public ComponentPose findPose(long componentId) {
        for (ComponentPose pose : poses) {
            if (pose.componentId == componentId) {
                return pose;
            }
        }
        return null;
    }
}
