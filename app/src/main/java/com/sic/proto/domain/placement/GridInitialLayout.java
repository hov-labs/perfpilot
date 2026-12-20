package com.sic.proto.domain.placement;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.sic.proto.data.model.ComponentCategory;
import com.sic.proto.data.model.IntRect;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Constructs a valid, overlap-free initial layout on the board grid.
 *
 * <p>Locked placed components ({@code isLocked && isPlaced}) are preserved verbatim. Remaining
 * components are sorted largest-first (ICs before passives), with {@link ComponentCategory#CONNECTOR}
 * candidates scored to prefer positions near the board perimeter. Returns {@code feasible = false}
 * cleanly if the board is too small or locked components conflict.
 */
public final class GridInitialLayout {
    private static final int[] DEFAULT_ROTATIONS = {0, 1, 2, 3};
    private static final int MAX_RANDOM_TRIES = 250;
    private static final long COARSE_CELL_THRESHOLD = 4000L;

    private GridInitialLayout() {
    }

    /** Result of an initial layout attempt. */
    public static final class LayoutResult {
        public final boolean feasible;
        public final boolean cancelled;
        @NonNull
        public final int[] xs;
        @NonNull
        public final int[] ys;
        @NonNull
        public final int[] rotIdx;
        @Nullable
        public final String failureReason;

        LayoutResult(
                boolean feasible,
                boolean cancelled,
                @NonNull int[] xs,
                @NonNull int[] ys,
                @NonNull int[] rotIdx,
                @Nullable String failureReason) {
            this.feasible = feasible;
            this.cancelled = cancelled;
            this.xs = xs;
            this.ys = ys;
            this.rotIdx = rotIdx;
            this.failureReason = failureReason;
        }

        /** Converts raw arrays into an immutable list of {@link ComponentPose}s. */
        @NonNull
        public List<ComponentPose> toPoses(@NonNull PlacementProblem problem) {
            int n = problem.components.size();
            List<ComponentPose> poses = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                poses.add(new ComponentPose(
                        problem.components.get(i).componentId,
                        xs[i],
                        ys[i],
                        rotIdx[i] * 90));
            }
            return Collections.unmodifiableList(poses);
        }
    }

    /**
     * Deterministically computes a feasible overlap-free initial grid layout.
     */
    @NonNull
    public static LayoutResult layout(
            @NonNull PlacementProblem problem,
            @NonNull PlacementConfig config) {
        return layout(problem, config, null, null);
    }

    /**
     * Computes a feasible overlap-free initial grid layout.
     *
     * @param problem   board and component definitions
     * @param config    placement config (used for preferred initial clearance)
     * @param random    optional RNG for randomized multi-start layouts; {@code null} for
     *                  deterministic scan order
     * @param cancelled optional cooperative cancellation flag
     * @return layout result indicating feasibility and component coordinates
     */
    @NonNull
    public static LayoutResult layout(
            @NonNull PlacementProblem problem,
            @NonNull PlacementConfig config,
            @Nullable Random random,
            @Nullable AtomicBoolean cancelled) {
        int n = problem.components.size();
        int[] xs = new int[n];
        int[] ys = new int[n];
        int[] rotIdx = new int[n];
        boolean[] assigned = new boolean[n];

        int boardW = problem.boardWidthUnits;
        int boardH = problem.boardHeightUnits;
        int step = problem.gridStepUnits;

        // 1. Validate and lock fixed components first.
        for (int i = 0; i < n; i++) {
            PlacementProblem.ComponentSpec spec = problem.components.get(i);
            if (!spec.isFixedOnBoard()) {
                continue;
            }
            int r = spec.initialRotationDeg / 90;
            if (!spec.fitsInBoard(spec.initialXUnits, spec.initialYUnits, r, boardW, boardH)) {
                return new LayoutResult(
                        false, false, xs, ys, rotIdx,
                        "Locked component " + spec.designator + " is outside board bounds");
            }
            for (int j = 0; j < i; j++) {
                if (!assigned[j]) {
                    continue;
                }
                if (PlacementCostEvaluator.componentsCollide(
                        spec, spec.initialXUnits, spec.initialYUnits, r,
                        problem.components.get(j), xs[j], ys[j], rotIdx[j])) {
                    return new LayoutResult(
                            false, false, xs, ys, rotIdx,
                            "Locked components " + spec.designator + " and "
                                    + problem.components.get(j).designator + " overlap");
                }
            }
            xs[i] = spec.initialXUnits;
            ys[i] = spec.initialYUnits;
            rotIdx[i] = r;
            assigned[i] = true;
        }

        // 2. Order movable components largest-first (tie-break by pin count, then componentId).
        List<Integer> movableOrder = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            if (!assigned[i]) {
                movableOrder.add(i);
            }
        }
        movableOrder.sort((ia, ib) -> {
            PlacementProblem.ComponentSpec a = problem.components.get(ia);
            PlacementProblem.ComponentSpec b = problem.components.get(ib);
            int cmpArea = Long.compare(b.areaSqUnits(), a.areaSqUnits());
            if (cmpArea != 0) {
                return cmpArea;
            }
            int cmpPins = Integer.compare(b.localPinOffsets.size(), a.localPinOffsets.size());
            if (cmpPins != 0) {
                return cmpPins;
            }
            return Long.compare(a.componentId, b.componentId);
        });

        int numCols = boardW / step + 1;
        int numRows = boardH / step + 1;
        int coarseStride = 1;
        long totalCells = (long) numCols * numRows;
        if (totalCells > COARSE_CELL_THRESHOLD) {
            coarseStride = Math.max(1, (int) Math.ceil(Math.sqrt(totalCells / 2500.0)));
        }

        // 3. Greedily place each movable component without overlaps.
        for (int idx : movableOrder) {
            if (cancelled != null && cancelled.get()) {
                return new LayoutResult(false, true, xs, ys, rotIdx, "Cancelled");
            }
            PlacementProblem.ComponentSpec spec = problem.components.get(idx);
            boolean placed = placeSingle(
                    problem, spec, idx, xs, ys, rotIdx, assigned,
                    config.minClearanceUnits, coarseStride, random, cancelled);
            if (!placed) {
                if (cancelled != null && cancelled.get()) {
                    return new LayoutResult(false, true, xs, ys, rotIdx, "Cancelled");
                }
                return new LayoutResult(
                        false, false, xs, ys, rotIdx,
                        "No non-overlapping grid position available for " + spec.designator);
            }
            assigned[idx] = true;
        }

        return new LayoutResult(true, false, xs, ys, rotIdx, null);
    }

    private static boolean placeSingle(
            @NonNull PlacementProblem problem,
            @NonNull PlacementProblem.ComponentSpec spec,
            int idx,
            @NonNull int[] xs,
            @NonNull int[] ys,
            @NonNull int[] rotIdx,
            @NonNull boolean[] assigned,
            int preferredClearance,
            int coarseStride,
            @Nullable Random random,
            @Nullable AtomicBoolean cancelled) {
        int boardW = problem.boardWidthUnits;
        int boardH = problem.boardHeightUnits;
        int step = problem.gridStepUnits;

        int[] rotations = DEFAULT_ROTATIONS;
        if (random != null) {
            rotations = new int[]{0, 1, 2, 3};
            for (int i = 3; i > 0; i--) {
                int swapIdx = random.nextInt(i + 1);
                int tmp = rotations[i];
                rotations[i] = rotations[swapIdx];
                rotations[swapIdx] = tmp;
            }
        }

        // Pass 1: try to preserve preferred clearance; Pass 2: allow tight (0-gap) non-overlap.
        int[] margins = preferredClearance > 0
                ? new int[]{preferredClearance, 0}
                : new int[]{0};

        boolean preferEdge = spec.category == ComponentCategory.CONNECTOR;

        for (int margin : margins) {
            if (cancelled != null && cancelled.get()) {
                return false;
            }
            if (random != null && tryRandomPlacement(
                    problem, spec, idx, xs, ys, rotIdx, assigned,
                    margin, preferEdge, rotations, random)) {
                return true;
            }
            if (preferEdge) {
                if (tryEdgePriorityScan(
                        problem, spec, idx, xs, ys, rotIdx, assigned,
                        margin, coarseStride, rotations, cancelled)) {
                    return true;
                }
                if (coarseStride > 1 && tryEdgePriorityScan(
                        problem, spec, idx, xs, ys, rotIdx, assigned,
                        margin, 1, rotations, cancelled)) {
                    return true;
                }
            } else {
                int startColOffset = random != null ? random.nextInt(Math.max(1, boardW / step + 1)) : 0;
                int startRowOffset = random != null ? random.nextInt(Math.max(1, boardH / step + 1)) : 0;
                if (tryGridSweep(
                        problem, spec, idx, xs, ys, rotIdx, assigned,
                        margin, coarseStride, startColOffset, startRowOffset, rotations, cancelled)) {
                    return true;
                }
                if (coarseStride > 1 && tryGridSweep(
                        problem, spec, idx, xs, ys, rotIdx, assigned,
                        margin, 1, startColOffset, startRowOffset, rotations, cancelled)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean tryRandomPlacement(
            @NonNull PlacementProblem problem,
            @NonNull PlacementProblem.ComponentSpec spec,
            int idx,
            @NonNull int[] xs,
            @NonNull int[] ys,
            @NonNull int[] rotIdx,
            @NonNull boolean[] assigned,
            int margin,
            boolean preferEdge,
            @NonNull int[] rotations,
            @NonNull Random random) {
        int boardW = problem.boardWidthUnits;
        int boardH = problem.boardHeightUnits;
        int step = problem.gridStepUnits;

        int bestX = 0;
        int bestY = 0;
        int bestR = -1;
        int bestEdgeDist = Integer.MAX_VALUE;

        int samples = preferEdge ? 60 : MAX_RANDOM_TRIES;
        for (int attempt = 0; attempt < samples; attempt++) {
            int r = rotations[random.nextInt(4)];
            IntRect lb = spec.localBoundsByRot[r];
            int minCol = ceilDiv(-lb.leftUnits, step);
            int maxCol = floorDiv(boardW - lb.rightUnits, step);
            int minRow = ceilDiv(-lb.topUnits, step);
            int maxRow = floorDiv(boardH - lb.bottomUnits, step);
            if (minCol > maxCol || minRow > maxRow) {
                continue;
            }
            int col = minCol + random.nextInt(maxCol - minCol + 1);
            int row = minRow + random.nextInt(maxRow - minRow + 1);
            int cx = col * step;
            int cy = row * step;
            if (!spec.fitsInBoard(cx, cy, r, boardW, boardH)) {
                continue;
            }
            if (!hasConflict(problem, spec, cx, cy, r, xs, ys, rotIdx, assigned, margin)) {
                if (!preferEdge) {
                    xs[idx] = cx;
                    ys[idx] = cy;
                    rotIdx[idx] = r;
                    return true;
                }
                int edgeDist = edgeDistance(lb, cx, cy, boardW, boardH);
                if (edgeDist < bestEdgeDist) {
                    bestEdgeDist = edgeDist;
                    bestX = cx;
                    bestY = cy;
                    bestR = r;
                    if (edgeDist == 0) {
                        break;
                    }
                }
            }
        }
        if (bestR >= 0) {
            xs[idx] = bestX;
            ys[idx] = bestY;
            rotIdx[idx] = bestR;
            return true;
        }
        return false;
    }

    private static boolean tryEdgePriorityScan(
            @NonNull PlacementProblem problem,
            @NonNull PlacementProblem.ComponentSpec spec,
            int idx,
            @NonNull int[] xs,
            @NonNull int[] ys,
            @NonNull int[] rotIdx,
            @NonNull boolean[] assigned,
            int margin,
            int stride,
            @NonNull int[] rotations,
            @Nullable AtomicBoolean cancelled) {
        int boardW = problem.boardWidthUnits;
        int boardH = problem.boardHeightUnits;
        int step = problem.gridStepUnits;

        int bestX = 0;
        int bestY = 0;
        int bestR = -1;
        int bestEdgeDist = Integer.MAX_VALUE;

        for (int r : rotations) {
            if (cancelled != null && cancelled.get()) {
                return false;
            }
            IntRect lb = spec.localBoundsByRot[r];
            int minCol = ceilDiv(-lb.leftUnits, step);
            int maxCol = floorDiv(boardW - lb.rightUnits, step);
            int minRow = ceilDiv(-lb.topUnits, step);
            int maxRow = floorDiv(boardH - lb.bottomUnits, step);
            if (minCol > maxCol || minRow > maxRow) {
                continue;
            }
            for (int row = minRow; row <= maxRow; row += stride) {
                int cy = row * step;
                for (int col = minCol; col <= maxCol; col += stride) {
                    int cx = col * step;
                    int edgeDist = edgeDistance(lb, cx, cy, boardW, boardH);
                    if (edgeDist >= bestEdgeDist) {
                        continue;
                    }
                    if (!spec.fitsInBoard(cx, cy, r, boardW, boardH)) {
                        continue;
                    }
                    if (!hasConflict(problem, spec, cx, cy, r, xs, ys, rotIdx, assigned, margin)) {
                        bestEdgeDist = edgeDist;
                        bestX = cx;
                        bestY = cy;
                        bestR = r;
                        if (bestEdgeDist == 0) {
                            xs[idx] = bestX;
                            ys[idx] = bestY;
                            rotIdx[idx] = bestR;
                            return true;
                        }
                    }
                }
            }
        }
        if (bestR >= 0) {
            xs[idx] = bestX;
            ys[idx] = bestY;
            rotIdx[idx] = bestR;
            return true;
        }
        return false;
    }

    private static boolean tryGridSweep(
            @NonNull PlacementProblem problem,
            @NonNull PlacementProblem.ComponentSpec spec,
            int idx,
            @NonNull int[] xs,
            @NonNull int[] ys,
            @NonNull int[] rotIdx,
            @NonNull boolean[] assigned,
            int margin,
            int stride,
            int startColOffset,
            int startRowOffset,
            @NonNull int[] rotations,
            @Nullable AtomicBoolean cancelled) {
        int boardW = problem.boardWidthUnits;
        int boardH = problem.boardHeightUnits;
        int step = problem.gridStepUnits;

        for (int r : rotations) {
            if (cancelled != null && cancelled.get()) {
                return false;
            }
            IntRect lb = spec.localBoundsByRot[r];
            int minCol = ceilDiv(-lb.leftUnits, step);
            int maxCol = floorDiv(boardW - lb.rightUnits, step);
            int minRow = ceilDiv(-lb.topUnits, step);
            int maxRow = floorDiv(boardH - lb.bottomUnits, step);
            if (minCol > maxCol || minRow > maxRow) {
                continue;
            }

            int colSteps = (maxCol - minCol) / stride + 1;
            int rowSteps = (maxRow - minRow) / stride + 1;
            int rStart = rowSteps > 0 ? Math.floorMod(startRowOffset, rowSteps) : 0;
            int cStart = colSteps > 0 ? Math.floorMod(startColOffset, colSteps) : 0;

            for (int ri = 0; ri < rowSteps; ri++) {
                int row = minRow + ((rStart + ri) % rowSteps) * stride;
                int cy = row * step;
                for (int ci = 0; ci < colSteps; ci++) {
                    int col = minCol + ((cStart + ci) % colSteps) * stride;
                    int cx = col * step;
                    if (!spec.fitsInBoard(cx, cy, r, boardW, boardH)) {
                        continue;
                    }
                    if (!hasConflict(problem, spec, cx, cy, r, xs, ys, rotIdx, assigned, margin)) {
                        xs[idx] = cx;
                        ys[idx] = cy;
                        rotIdx[idx] = r;
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean hasConflict(
            @NonNull PlacementProblem problem,
            @NonNull PlacementProblem.ComponentSpec spec,
            int cx,
            int cy,
            int r,
            @NonNull int[] xs,
            @NonNull int[] ys,
            @NonNull int[] rotIdx,
            @NonNull boolean[] assigned,
            int margin) {
        int n = problem.components.size();
        for (int j = 0; j < n; j++) {
            if (!assigned[j]) {
                continue;
            }
            PlacementProblem.ComponentSpec other = problem.components.get(j);
            boolean hit = margin > 0
                    ? PlacementCostEvaluator.componentsCollideWithMargin(
                            spec, cx, cy, r, other, xs[j], ys[j], rotIdx[j], margin)
                    : PlacementCostEvaluator.componentsCollide(
                            spec, cx, cy, r, other, xs[j], ys[j], rotIdx[j]);
            if (hit) {
                return true;
            }
        }
        return false;
    }

    private static int edgeDistance(
            @NonNull IntRect localBounds, int x, int y, int boardW, int boardH) {
        int dLeft = Math.max(0, x + localBounds.leftUnits);
        int dTop = Math.max(0, y + localBounds.topUnits);
        int dRight = Math.max(0, boardW - (x + localBounds.rightUnits));
        int dBottom = Math.max(0, boardH - (y + localBounds.bottomUnits));
        return Math.min(Math.min(dLeft, dRight), Math.min(dTop, dBottom));
    }

    private static int ceilDiv(int a, int b) {
        int q = a / b;
        int rem = a % b;
        if (rem != 0 && (a > 0)) {
            q++;
        }
        return q;
    }

    private static int floorDiv(int a, int b) {
        return Math.floorDiv(a, b);
    }
}
