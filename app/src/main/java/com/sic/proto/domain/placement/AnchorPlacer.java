package com.sic.proto.domain.placement;

import androidx.annotation.NonNull;

import com.sic.proto.data.model.IntRect;
import com.sic.proto.data.model.ProjectWithDetails;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Phase 1 of the two-phase AI layout (TASK-012, ADR-010): puts the advisor's anchor parts on
 * fixed grid places — rows and columns along an edge, single parts at the middle of an edge or
 * near the centre — before the annealer arranges everything else around them.
 *
 * <p>Rules: parts the user fixed ({@code isLocked && isPlaced}) never move and count as taken;
 * anchors stay on the grid, inside the board, at least one grid step from the board edge (rows /
 * columns) and at least one grid step away from every part already placed; a part that cannot
 * be placed that way is skipped and left to the annealer. Deterministic, pure Java.
 */
public final class AnchorPlacer {

    /** Inward shifts tried when the edge line is taken. */
    private static final int MAX_INSET_STEPS = 3;

    /** Which anchors got a place. */
    public static final class AnchorPlacementResult {
        /** Component id → its anchor pose, in placement order. */
        @NonNull
        public final Map<Long, ComponentPose> anchoredPoses;
        @NonNull
        public final List<String> anchoredDesignators;
        /** Anchor parts that were unknown, fixed by the user or found no room. */
        @NonNull
        public final List<String> skippedDesignators;

        AnchorPlacementResult(@NonNull Map<Long, ComponentPose> anchoredPoses,
                @NonNull List<String> anchoredDesignators,
                @NonNull List<String> skippedDesignators) {
            this.anchoredPoses = Collections.unmodifiableMap(new LinkedHashMap<>(anchoredPoses));
            this.anchoredDesignators =
                    Collections.unmodifiableList(new ArrayList<>(anchoredDesignators));
            this.skippedDesignators =
                    Collections.unmodifiableList(new ArrayList<>(skippedDesignators));
        }

        public boolean isEmpty() {
            return anchoredPoses.isEmpty();
        }
    }

    private final PlacementProblem problem;
    private final int step;
    private final int boardW;
    private final int boardH;
    /** Taken places: component index → pose (user-fixed parts, then anchors as placed). */
    private final Map<Integer, int[]> taken = new LinkedHashMap<>();
    private final Map<Long, ComponentPose> anchored = new LinkedHashMap<>();
    private final List<String> anchoredNames = new ArrayList<>();
    private final List<String> skipped = new ArrayList<>();

    private AnchorPlacer(@NonNull PlacementProblem problem, int gridStepUnits) {
        this.problem = problem;
        this.step = gridStepUnits > 0 ? gridStepUnits : problem.gridStepUnits;
        this.boardW = problem.boardWidthUnits;
        this.boardH = problem.boardHeightUnits;
        for (int i = 0; i < problem.components.size(); i++) {
            PlacementProblem.ComponentSpec c = problem.components.get(i);
            if (c.isFixedOnBoard()) {
                taken.put(i, new int[]{c.initialXUnits, c.initialYUnits,
                        c.initialRotationDeg / 90});
            }
        }
    }

    /** Places the anchors of a Room project on its own grid. */
    @NonNull
    public static AnchorPlacementResult place(@NonNull ProjectWithDetails details,
            @NonNull List<AnchorSpec> anchors, int gridStepUnits) {
        return place(PlacementProblem.from(details), anchors, gridStepUnits);
    }

    @NonNull
    public static AnchorPlacementResult place(@NonNull PlacementProblem problem,
            @NonNull List<AnchorSpec> anchors) {
        return place(problem, anchors, problem.gridStepUnits);
    }

    @NonNull
    public static AnchorPlacementResult place(@NonNull PlacementProblem problem,
            @NonNull List<AnchorSpec> anchors, int gridStepUnits) {
        AnchorPlacer placer = new AnchorPlacer(problem, gridStepUnits);
        placer.run(anchors);
        return new AnchorPlacementResult(placer.anchored, placer.anchoredNames, placer.skipped);
    }

    // ------------------------------------------------------------------ groups

    private void run(@NonNull List<AnchorSpec> anchors) {
        Map<String, Integer> byName = new HashMap<>();
        for (int i = 0; i < problem.components.size(); i++) {
            byName.putIfAbsent(key(problem.components.get(i).designator), i);
        }
        Set<Integer> used = new HashSet<>();
        for (AnchorSpec anchor : anchors) {
            List<Integer> group = new ArrayList<>();
            for (String d : anchor.designators) {
                Integer idx = byName.get(key(d));
                if (idx == null || used.contains(idx)
                        || problem.components.get(idx).isFixedOnBoard()) {
                    skipped.add(d);
                    continue;
                }
                used.add(idx);
                group.add(idx);
            }
            if (group.isEmpty()) {
                continue;
            }
            switch (anchor.zone) {
                case TOP_ROW:
                    placeLine(group, true, true);
                    break;
                case BOTTOM_ROW:
                    placeLine(group, true, false);
                    break;
                case LEFT_COLUMN:
                    placeLine(group, false, true);
                    break;
                case RIGHT_COLUMN:
                    placeLine(group, false, false);
                    break;
                case CENTER:
                    for (int idx : group) {
                        placeCenter(idx);
                    }
                    break;
                default:
                    int sharedRot = -1;
                    for (int idx : group) {
                        int rot = placeAtEdge(idx, anchor.zone,
                                anchor.uniformRotation ? sharedRot : -1);
                        if (sharedRot < 0 && rot >= 0) {
                            sharedRot = rot;
                        }
                    }
                    break;
            }
        }
    }

    /**
     * A row ({@code horizontal}) or column at the start ({@code top} / {@code left}) or end edge:
     * rotation 0, one grid step between bodies, centred. Tries shifting the whole line along and
     * away from the edge; if it never fits, places the parts one by one where they fit.
     */
    private void placeLine(@NonNull List<Integer> group, boolean horizontal, boolean atStart) {
        int span = horizontal ? boardW : boardH;
        int maxShift = span / step;
        for (int inset = 0; inset <= MAX_INSET_STEPS; inset++) {
            for (int k = 0; k <= maxShift; k++) {
                for (int sign = 1; sign >= -1; sign -= 2) {
                    if (k == 0 && sign < 0) {
                        continue;
                    }
                    int[][] poses = linePoses(group, horizontal, atStart, sign * k, inset);
                    if (allFree(group, poses)) {
                        for (int i = 0; i < group.size(); i++) {
                            commit(group.get(i), poses[i]);
                        }
                        return;
                    }
                }
            }
        }
        // No whole line fits: keep the parts of the centred line that do, skip the rest.
        int[][] poses = linePoses(group, horizontal, atStart, 0, 0);
        for (int i = 0; i < group.size(); i++) {
            if (isFree(group.get(i), poses[i])) {
                commit(group.get(i), poses[i]);
            } else {
                skip(group.get(i));
            }
        }
    }

    /** Grid poses {x, y, rotIdx} of a line shifted by {@code shiftSteps} and {@code inset}. */
    @NonNull
    private int[][] linePoses(@NonNull List<Integer> group, boolean horizontal, boolean atStart,
            int shiftSteps, int inset) {
        int n = group.size();
        int[] along = new int[n];
        int cursor = 0;
        int first = 0;
        int last = 0;
        int cross = atStart ? Integer.MIN_VALUE : Integer.MAX_VALUE;
        int crossSpan = horizontal ? boardH : boardW;
        int margin = step * (1 + inset);
        for (int i = 0; i < n; i++) {
            IntRect lb = problem.components.get(group.get(i)).localBoundsByRot[0];
            int lo = horizontal ? lb.leftUnits : lb.topUnits;
            int hi = horizontal ? lb.rightUnits : lb.bottomUnits;
            int cLo = horizontal ? lb.topUnits : lb.leftUnits;
            int cHi = horizontal ? lb.bottomUnits : lb.rightUnits;
            along[i] = ceilGrid(cursor - lo);
            if (i == 0) {
                first = along[i] + lo;
            }
            last = along[i] + hi;
            cursor = last + step;
            cross = atStart ? Math.max(cross, ceilGrid(margin - cLo))
                    : Math.min(cross, floorGrid(crossSpan - margin - cHi));
        }
        int span = horizontal ? boardW : boardH;
        int offset = roundGrid((span - (last - first)) / 2.0 - first) + shiftSteps * step;
        int[][] poses = new int[n][];
        for (int i = 0; i < n; i++) {
            int a = along[i] + offset;
            poses[i] = horizontal ? new int[]{a, cross, 0} : new int[]{cross, a, 0};
        }
        return poses;
    }

    /**
     * One part at the middle of an edge, sliding along the edge (then inward) until it fits.
     * Prefers the rotation that lays the part along the edge, or {@code preferredRot}.
     *
     * @return the rotation index used, {@code -1} if skipped
     */
    private int placeAtEdge(int idx, @NonNull AnchorSpec.AnchorZone zone, int preferredRot) {
        PlacementProblem.ComponentSpec c = problem.components.get(idx);
        boolean horizontalEdge = zone == AnchorSpec.AnchorZone.TOP_EDGE
                || zone == AnchorSpec.AnchorZone.BOTTOM_EDGE;
        boolean atStart = zone == AnchorSpec.AnchorZone.TOP_EDGE
                || zone == AnchorSpec.AnchorZone.LEFT_EDGE;
        List<Integer> rotations = new ArrayList<>(4);
        if (preferredRot >= 0) {
            rotations.add(preferredRot);
        }
        for (int r : new int[]{0, 1}) {
            IntRect lb = c.localBoundsByRot[r];
            boolean alongEdge = horizontalEdge
                    ? lb.widthUnits() >= lb.heightUnits() : lb.heightUnits() >= lb.widthUnits();
            if (alongEdge && !rotations.contains(r)) {
                rotations.add(r);
            }
        }
        for (int r = 0; r < 4; r++) {
            if (!rotations.contains(r)) {
                rotations.add(r);
            }
        }
        int span = horizontalEdge ? boardW : boardH;
        int crossSpan = horizontalEdge ? boardH : boardW;
        for (int inset = 0; inset <= MAX_INSET_STEPS; inset++) {
            for (int r : rotations) {
                IntRect lb = c.localBoundsByRot[r];
                int lo = horizontalEdge ? lb.leftUnits : lb.topUnits;
                int hi = horizontalEdge ? lb.rightUnits : lb.bottomUnits;
                int cLo = horizontalEdge ? lb.topUnits : lb.leftUnits;
                int cHi = horizontalEdge ? lb.bottomUnits : lb.rightUnits;
                int margin = step * (1 + inset);
                int cross = atStart ? ceilGrid(margin - cLo)
                        : floorGrid(crossSpan - margin - cHi);
                int mid = roundGrid(span / 2.0 - (lo + hi) / 2.0);
                for (int k = 0; k <= span / step; k++) {
                    for (int sign = 1; sign >= -1; sign -= 2) {
                        if (k == 0 && sign < 0) {
                            continue;
                        }
                        int a = mid + sign * k * step;
                        int[] pose = horizontalEdge ? new int[]{a, cross, r}
                                : new int[]{cross, a, r};
                        if (isFree(idx, pose)) {
                            commit(idx, pose);
                            return r;
                        }
                    }
                }
            }
        }
        skip(idx);
        return -1;
    }

    /** Nearest free grid place to the board centre (square rings, closest first). */
    private void placeCenter(int idx) {
        PlacementProblem.ComponentSpec c = problem.components.get(idx);
        int maxRing = Math.max(boardW, boardH) / step;
        for (int ring = 0; ring <= maxRing; ring++) {
            List<int[]> ringPoses = new ArrayList<>();
            for (int r = 0; r < 4; r++) {
                IntRect lb = c.localBoundsByRot[r];
                int cx = roundGrid(boardW / 2.0 - (lb.leftUnits + lb.rightUnits) / 2.0);
                int cy = roundGrid(boardH / 2.0 - (lb.topUnits + lb.bottomUnits) / 2.0);
                for (int dx = -ring; dx <= ring; dx++) {
                    for (int dy = -ring; dy <= ring; dy++) {
                        if (Math.max(Math.abs(dx), Math.abs(dy)) == ring) {
                            ringPoses.add(new int[]{cx + dx * step, cy + dy * step, r,
                                    dx * dx + dy * dy});
                        }
                    }
                }
            }
            // Closest first; on a tie rotation 0 first (the list is already in rotation order).
            Collections.sort(ringPoses, (p, q) -> Integer.compare(p[3], q[3]));
            for (int[] p : ringPoses) {
                int[] pose = {p[0], p[1], p[2]};
                if (isFree(idx, pose)) {
                    commit(idx, pose);
                    return;
                }
            }
        }
        skip(idx);
    }

    // ------------------------------------------------------------------ checks

    private boolean allFree(@NonNull List<Integer> group, @NonNull int[][] poses) {
        for (int i = 0; i < group.size(); i++) {
            if (!isFree(group.get(i), poses[i])) {
                return false;
            }
        }
        // Members of one line are spaced by construction; check them pairwise anyway.
        for (int i = 0; i < group.size(); i++) {
            for (int j = i + 1; j < group.size(); j++) {
                if (PlacementCostEvaluator.componentsCollide(
                        problem.components.get(group.get(i)), poses[i][0], poses[i][1],
                        poses[i][2], problem.components.get(group.get(j)), poses[j][0],
                        poses[j][1], poses[j][2])) {
                    return false;
                }
            }
        }
        return true;
    }

    /** On the grid, inside the board and one grid step away from every taken place. */
    private boolean isFree(int idx, @NonNull int[] pose) {
        PlacementProblem.ComponentSpec c = problem.components.get(idx);
        if (pose[0] % step != 0 || pose[1] % step != 0
                || !c.fitsInBoard(pose[0], pose[1], pose[2], boardW, boardH)) {
            return false;
        }
        for (Map.Entry<Integer, int[]> e : taken.entrySet()) {
            int[] o = e.getValue();
            if (PlacementCostEvaluator.componentsCollideWithMargin(c, pose[0], pose[1], pose[2],
                    problem.components.get(e.getKey()), o[0], o[1], o[2], step)) {
                return false;
            }
        }
        return true;
    }

    private void commit(int idx, @NonNull int[] pose) {
        PlacementProblem.ComponentSpec c = problem.components.get(idx);
        taken.put(idx, pose);
        anchored.put(c.componentId, new ComponentPose(c.componentId, pose[0], pose[1],
                pose[2] * 90));
        anchoredNames.add(c.designator);
    }

    private void skip(int idx) {
        skipped.add(problem.components.get(idx).designator);
    }

    // ------------------------------------------------------------------ grid

    private int ceilGrid(int v) {
        return -Math.floorDiv(-v, step) * step;
    }

    private int floorGrid(int v) {
        return Math.floorDiv(v, step) * step;
    }

    private int roundGrid(double v) {
        return (int) Math.round(v / step) * step;
    }

    @NonNull
    private static String key(@NonNull String designator) {
        return designator.trim().toUpperCase(Locale.ROOT);
    }
}
