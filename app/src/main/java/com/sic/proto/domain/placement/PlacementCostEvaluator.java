package com.sic.proto.domain.placement;

import androidx.annotation.NonNull;

import com.sic.proto.data.model.BoardGeometry;
import com.sic.proto.data.model.ComponentCategory;
import com.sic.proto.data.model.IntRect;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Pure Java placement cost and metrics evaluator implementing ADR-004:
 * <ul>
 *   <li>Manhattan MST wire length per net (mm);</li>
 *   <li>Strict segment crossings between MST edges of distinct nets (estimated jumpers);</li>
 *   <li>Physical overlaps (bounding-box intersection or shared pin hole);</li>
 *   <li>Tight clearance pairs (non-overlapping bodies closer than {@code minClearanceUnits});</li>
 *   <li>Sum of distances from unlocked {@link ComponentCategory#CONNECTOR} parts to nearest edge.</li>
 *   <li>ADR-010: weighted violation of the config's {@link AestheticRule}s in mm, added as
 *       {@code weightAesthetics * aestheticPenalty} (rules are resolved to component indices
 *       once per {@link Workspace}; unknown designators are ignored).</li>
 * </ul>
 */
public final class PlacementCostEvaluator {

    /** Penalty (mm) for each part of a row/column/group whose rotation differs. */
    static final double ROTATION_MISMATCH_MM = 2.54;

    private PlacementCostEvaluator() {
    }

    /**
     * Evaluates a full list of {@link ComponentPose}s against a {@link PlacementProblem}.
     *
     * <p>Poses must correspond to {@code problem.components} by {@code componentId}.
     */
    @NonNull
    public static PlacementMetrics evaluate(
            @NonNull PlacementProblem problem,
            @NonNull List<ComponentPose> poses,
            @NonNull PlacementConfig config) {
        int n = problem.components.size();
        if (n == 0) {
            return PlacementMetrics.ZERO;
        }
        int[] xs = new int[n];
        int[] ys = new int[n];
        int[] rotIdx = new int[n];

        for (int i = 0; i < n; i++) {
            long targetId = problem.components.get(i).componentId;
            ComponentPose found = null;
            if (i < poses.size() && poses.get(i).componentId == targetId) {
                found = poses.get(i);
            } else {
                for (ComponentPose pose : poses) {
                    if (pose.componentId == targetId) {
                        found = pose;
                        break;
                    }
                }
            }
            if (found == null) {
                throw new IllegalArgumentException("Missing pose for componentId=" + targetId);
            }
            xs[i] = found.xUnits;
            ys[i] = found.yUnits;
            rotIdx[i] = BoardGeometry.normalizeRotationDeg(found.rotationDeg) / 90;
        }

        Workspace workspace = new Workspace(problem);
        return evaluate(problem, xs, ys, rotIdx, config, workspace);
    }

    /**
     * Weighted neatness-rule violation (mm) of a full pose list; {@code 0} without rules.
     * Convenience for tests and UI explanations.
     */
    public static double aestheticPenalty(
            @NonNull PlacementProblem problem,
            @NonNull List<ComponentPose> poses,
            @NonNull PlacementConfig config) {
        return evaluate(problem, poses, config).aestheticPenalty;
    }

    /**
     * High-throughput evaluation using primitive arrays and a reusable {@link Workspace}
     * (zero heap allocations per SA iteration).
     */
    @NonNull
    static PlacementMetrics evaluate(
            @NonNull PlacementProblem problem,
            @NonNull int[] xs,
            @NonNull int[] ys,
            @NonNull int[] rotIdx,
            @NonNull PlacementConfig config,
            @NonNull Workspace ws) {
        int n = problem.components.size();
        if (n == 0) {
            return PlacementMetrics.ZERO;
        }

        int boardW = problem.boardWidthUnits;
        int boardH = problem.boardHeightUnits;

        // 1. Compute absolute bounds and connector-to-edge distance
        long connectorEdgeUnits = 0L;
        for (int i = 0; i < n; i++) {
            PlacementProblem.ComponentSpec spec = problem.components.get(i);
            IntRect lb = spec.localBoundsByRot[rotIdx[i]];
            int left = xs[i] + lb.leftUnits;
            int top = ys[i] + lb.topUnits;
            int right = xs[i] + lb.rightUnits;
            int bottom = ys[i] + lb.bottomUnits;
            ws.left[i] = left;
            ws.top[i] = top;
            ws.right[i] = right;
            ws.bottom[i] = bottom;

            if (spec.category == ComponentCategory.CONNECTOR && !spec.isFixedOnBoard()) {
                int dLeft = Math.max(0, left);
                int dTop = Math.max(0, top);
                int dRight = Math.max(0, boardW - right);
                int dBottom = Math.max(0, boardH - bottom);
                int nearest = Math.min(Math.min(dLeft, dRight), Math.min(dTop, dBottom));
                connectorEdgeUnits += nearest;
            }
        }

        // 1b. ADR-010 neatness rules on the part bounds just computed
        double aestheticPenalty = config.aestheticRules.isEmpty()
                ? 0.0 : aesthetics(ws.rules(problem, config), rotIdx, boardW, boardH, ws);

        // 2. Pairwise overlaps and tight clearances
        int overlapCount = 0;
        int tightClearancePairs = 0;
        long minClearSq = (long) config.minClearanceUnits * config.minClearanceUnits;

        for (int i = 0; i < n; i++) {
            int l1 = ws.left[i];
            int t1 = ws.top[i];
            int r1 = ws.right[i];
            int b1 = ws.bottom[i];
            PlacementProblem.ComponentSpec specI = problem.components.get(i);
            for (int j = i + 1; j < n; j++) {
                int l2 = ws.left[j];
                int t2 = ws.top[j];
                int r2 = ws.right[j];
                int b2 = ws.bottom[j];

                boolean rectOverlap = l1 < r2 && r1 > l2 && t1 < b2 && b1 > t2;
                if (rectOverlap || hasSharedPinHole(
                        specI, xs[i], ys[i], rotIdx[i],
                        problem.components.get(j), xs[j], ys[j], rotIdx[j])) {
                    overlapCount++;
                } else if (config.minClearanceUnits > 0) {
                    int gapX = Math.max(0, Math.max(l1 - r2, l2 - r1));
                    int gapY = Math.max(0, Math.max(t1 - b2, t2 - b1));
                    long distSq = (long) gapX * gapX + (long) gapY * gapY;
                    if (distSq < minClearSq) {
                        tightClearancePairs++;
                    }
                }
            }
        }

        // 3. Per-net Manhattan MST wire length and segment collection
        long totalWireUnits = 0L;
        int segCount = 0;
        List<PlacementProblem.NetSpec> nets = problem.nets;
        int netCount = nets.size();

        for (int netIdx = 0; netIdx < netCount; netIdx++) {
            PlacementProblem.NetSpec net = nets.get(netIdx);
            int k = net.pins.size();
            if (k < 2) {
                continue;
            }
            for (int p = 0; p < k; p++) {
                PlacementProblem.PinRef ref = net.pins.get(p);
                PlacementProblem.ComponentSpec comp = problem.components.get(ref.componentIndex);
                int r = rotIdx[ref.componentIndex];
                ws.pinX[p] = xs[ref.componentIndex] + comp.rotPinDx[r][ref.pinIndex];
                ws.pinY[p] = ys[ref.componentIndex] + comp.rotPinDy[r][ref.pinIndex];
                ws.inMst[p] = false;
                ws.minDist[p] = Integer.MAX_VALUE;
                ws.parent[p] = -1;
            }

            // Prim's algorithm with Manhattan distance
            ws.inMst[0] = true;
            int x0 = ws.pinX[0];
            int y0 = ws.pinY[0];
            for (int p = 1; p < k; p++) {
                ws.minDist[p] = Math.abs(ws.pinX[p] - x0) + Math.abs(ws.pinY[p] - y0);
                ws.parent[p] = 0;
            }

            for (int step = 1; step < k; step++) {
                int best = -1;
                int bestDist = Integer.MAX_VALUE;
                for (int p = 1; p < k; p++) {
                    if (!ws.inMst[p] && ws.minDist[p] < bestDist) {
                        bestDist = ws.minDist[p];
                        best = p;
                    }
                }
                if (best < 0) {
                    break;
                }
                ws.inMst[best] = true;
                totalWireUnits += bestDist;

                int parentIdx = ws.parent[best];
                int ax = ws.pinX[parentIdx];
                int ay = ws.pinY[parentIdx];
                int bx = ws.pinX[best];
                int by = ws.pinY[best];
                if (ax != bx || ay != by) {
                    ws.segX1[segCount] = ax;
                    ws.segY1[segCount] = ay;
                    ws.segX2[segCount] = bx;
                    ws.segY2[segCount] = by;
                    ws.segNet[segCount] = netIdx;
                    segCount++;
                }

                for (int p = 1; p < k; p++) {
                    if (!ws.inMst[p]) {
                        int d = Math.abs(ws.pinX[p] - bx) + Math.abs(ws.pinY[p] - by);
                        if (d < ws.minDist[p]) {
                            ws.minDist[p] = d;
                            ws.parent[p] = best;
                        }
                    }
                }
            }
        }

        // 4. Count strict crossings between MST edges belonging to different nets
        int crossings = 0;
        for (int i = 0; i < segCount; i++) {
            int netI = ws.segNet[i];
            int ax = ws.segX1[i];
            int ay = ws.segY1[i];
            int bx = ws.segX2[i];
            int by = ws.segY2[i];
            int minAx = Math.min(ax, bx);
            int maxAx = Math.max(ax, bx);
            int minAy = Math.min(ay, by);
            int maxAy = Math.max(ay, by);

            for (int j = i + 1; j < segCount; j++) {
                if (ws.segNet[j] == netI) {
                    continue;
                }
                int cx = ws.segX1[j];
                int cy = ws.segY1[j];
                int dx = ws.segX2[j];
                int dy = ws.segY2[j];
                if (maxAx < Math.min(cx, dx) || Math.max(cx, dx) < minAx
                        || maxAy < Math.min(cy, dy) || Math.max(cy, dy) < minAy) {
                    continue;
                }
                if (segmentsStrictlyIntersect(ax, ay, bx, by, cx, cy, dx, dy)) {
                    crossings++;
                }
            }
        }

        double totalWireLengthMm = totalWireUnits / (double) BoardGeometry.UNITS_PER_MM;
        double connectorEdgeMm = connectorEdgeUnits / (double) BoardGeometry.UNITS_PER_MM;
        double totalCost = config.weightWireLength * totalWireLengthMm
                + config.weightCrossings * crossings
                + config.weightClearance * tightClearancePairs
                + config.weightConnectorEdge * connectorEdgeMm;
        if (config.weightAesthetics > 0.0) {
            totalCost += config.weightAesthetics * aestheticPenalty;
        }

        return new PlacementMetrics(
                totalWireLengthMm,
                crossings,
                tightClearancePairs,
                connectorEdgeMm,
                overlapCount,
                totalCost,
                aestheticPenalty);
    }

    // ------------------------------------------------------------------ ADR-010 aesthetics

    /** Sum of {@code weight × violation} (mm) over compiled rules; allocation-free. */
    private static double aesthetics(@NonNull CompiledRule[] rules, @NonNull int[] rotIdx,
            int boardW, int boardH, @NonNull Workspace ws) {
        double total = 0.0;
        for (CompiledRule rule : rules) {
            double units;
            switch (rule.type) {
                case ALIGN_ROW:
                    units = alignPenalty(rule, rotIdx, boardW, boardH, ws, true);
                    break;
                case ALIGN_COLUMN:
                    units = alignPenalty(rule, rotIdx, boardW, boardH, ws, false);
                    break;
                case PARALLEL_GROUP:
                    units = parallelPenalty(rule, rotIdx, ws);
                    break;
                case EDGE_PREFERENCE:
                    units = edgePenalty(rule, boardW, boardH, ws);
                    break;
                case KEEP_NEAR:
                    units = keepNearPenalty(rule, ws);
                    break;
                case CENTER_ZONE:
                default:
                    units = centerZonePenalty(rule, boardW, boardH, ws);
                    break;
            }
            total += rule.weight * units / BoardGeometry.UNITS_PER_MM;
        }
        return total;
    }

    private static double centerX(@NonNull Workspace ws, int i) {
        return (ws.left[i] + ws.right[i]) * 0.5;
    }

    private static double centerY(@NonNull Workspace ws, int i) {
        return (ws.top[i] + ws.bottom[i]) * 0.5;
    }

    /**
     * Row (or column): spread across the line, order and overlap along it, uneven spacing,
     * different rotations, and the distance to the requested edge. Units.
     */
    private static double alignPenalty(@NonNull CompiledRule rule, @NonNull int[] rotIdx,
            int boardW, int boardH, @NonNull Workspace ws, boolean row) {
        int[] idx = rule.indices;
        int k = idx.length;
        double rotationUnits = ROTATION_MISMATCH_MM * BoardGeometry.UNITS_PER_MM;
        double mean = 0.0;
        for (int i : idx) {
            mean += row ? centerY(ws, i) : centerX(ws, i);
        }
        mean /= k;
        double pen = 0.0;
        for (int j = 0; j < k; j++) {
            int i = idx[j];
            pen += Math.abs((row ? centerY(ws, i) : centerX(ws, i)) - mean);
            if (rotIdx[i] != rotIdx[idx[0]]) {
                pen += rotationUnits;
            }
            if (row && rule.edge == AestheticRule.BoardEdge.TOP) {
                pen += Math.max(0, ws.top[i]);
            } else if (row && rule.edge == AestheticRule.BoardEdge.BOTTOM) {
                pen += Math.max(0, boardH - ws.bottom[i]);
            } else if (!row && rule.edge == AestheticRule.BoardEdge.LEFT) {
                pen += Math.max(0, ws.left[i]);
            } else if (!row && rule.edge == AestheticRule.BoardEdge.RIGHT) {
                pen += Math.max(0, boardW - ws.right[i]);
            }
        }
        if (k >= 2) {
            int first = idx[0];
            int last = idx[k - 1];
            double span = row ? centerX(ws, last) - centerX(ws, first)
                    : centerY(ws, last) - centerY(ws, first);
            double avgStep = span / (k - 1);
            for (int j = 0; j + 1 < k; j++) {
                int a = idx[j];
                int b = idx[j + 1];
                // Order with body clearance: the next part starts after this one ends.
                int gap = row ? ws.left[b] - ws.right[a] : ws.top[b] - ws.bottom[a];
                if (gap < 0) {
                    pen += -gap;
                }
                double step = row ? centerX(ws, b) - centerX(ws, a)
                        : centerY(ws, b) - centerY(ws, a);
                pen += Math.abs(step - avgStep);
            }
        }
        return pen;
    }

    /** Different orientations (rot % 180) plus the spread along the tighter axis. Units. */
    private static double parallelPenalty(@NonNull CompiledRule rule, @NonNull int[] rotIdx,
            @NonNull Workspace ws) {
        int[] idx = rule.indices;
        int k = idx.length;
        int vertical = 0;
        double meanX = 0.0;
        double meanY = 0.0;
        for (int i : idx) {
            if ((rotIdx[i] & 1) == 1) {
                vertical++;
            }
            meanX += centerX(ws, i);
            meanY += centerY(ws, i);
        }
        meanX /= k;
        meanY /= k;
        double spreadX = 0.0;
        double spreadY = 0.0;
        for (int i : idx) {
            spreadX += Math.abs(centerX(ws, i) - meanX);
            spreadY += Math.abs(centerY(ws, i) - meanY);
        }
        int odd = Math.min(vertical, k - vertical);
        return odd * ROTATION_MISMATCH_MM * BoardGeometry.UNITS_PER_MM
                + Math.min(spreadX, spreadY);
    }

    /** Distance of every part center to the requested edge (nearest edge for ANY). Units. */
    private static double edgePenalty(@NonNull CompiledRule rule, int boardW, int boardH,
            @NonNull Workspace ws) {
        double pen = 0.0;
        for (int i : rule.indices) {
            double cx = centerX(ws, i);
            double cy = centerY(ws, i);
            double d;
            switch (rule.edge) {
                case TOP:
                    d = cy;
                    break;
                case BOTTOM:
                    d = boardH - cy;
                    break;
                case LEFT:
                    d = cx;
                    break;
                case RIGHT:
                    d = boardW - cx;
                    break;
                case ANY:
                default:
                    d = Math.min(Math.min(cx, boardW - cx), Math.min(cy, boardH - cy));
                    break;
            }
            pen += Math.max(0.0, d);
        }
        return pen;
    }

    /** Center distance of each target to the anchor beyond {@code maxDistance}. Units. */
    private static double keepNearPenalty(@NonNull CompiledRule rule, @NonNull Workspace ws) {
        double ax = centerX(ws, rule.anchor);
        double ay = centerY(ws, rule.anchor);
        double pen = 0.0;
        for (int i : rule.indices) {
            double dx = centerX(ws, i) - ax;
            double dy = centerY(ws, i) - ay;
            pen += Math.max(0.0, Math.sqrt(dx * dx + dy * dy) - rule.maxDistanceUnits);
        }
        return pen;
    }

    /** Distance of each part center to the central rectangle of the board. Units. */
    private static double centerZonePenalty(@NonNull CompiledRule rule, int boardW, int boardH,
            @NonNull Workspace ws) {
        double x0 = boardW * 0.25;
        double x1 = boardW * 0.75;
        double y0 = boardH * 0.25;
        double y1 = boardH * 0.75;
        double pen = 0.0;
        for (int i : rule.indices) {
            double cx = centerX(ws, i);
            double cy = centerY(ws, i);
            double dx = Math.max(0.0, Math.max(x0 - cx, cx - x1));
            double dy = Math.max(0.0, Math.max(y0 - cy, cy - y1));
            pen += Math.sqrt(dx * dx + dy * dy);
        }
        return pen;
    }

    /**
     * Resolves rules against the problem's designators (case-insensitive, first match wins).
     * Unknown designators are dropped; rules left without parts (or KEEP_NEAR without anchor or
     * target) are skipped.
     */
    @NonNull
    static CompiledRule[] compile(@NonNull PlacementProblem problem,
            @NonNull List<AestheticRule> rules) {
        Map<String, Integer> byDesignator = new HashMap<>();
        for (int i = 0; i < problem.components.size(); i++) {
            String key = key(problem.components.get(i).designator);
            if (!key.isEmpty() && !byDesignator.containsKey(key)) {
                byDesignator.put(key, i);
            }
        }
        List<CompiledRule> out = new ArrayList<>(rules.size());
        for (AestheticRule rule : rules) {
            int anchor = -1;
            if (rule.type == AestheticRule.RuleType.KEEP_NEAR) {
                Integer a = rule.anchorDesignator != null
                        ? byDesignator.get(key(rule.anchorDesignator)) : null;
                if (a == null) {
                    continue;
                }
                anchor = a;
            }
            Set<Integer> indices = new LinkedHashSet<>();
            for (String d : rule.designators) {
                Integer i = byDesignator.get(key(d));
                if (i != null && i != anchor) {
                    indices.add(i);
                }
            }
            if (indices.isEmpty() || rule.weight == 0.0) {
                continue;
            }
            int[] idx = new int[indices.size()];
            int n = 0;
            for (Integer i : indices) {
                idx[n++] = i;
            }
            out.add(new CompiledRule(rule.type, idx, anchor, rule.edge,
                    rule.maxDistanceMm * BoardGeometry.UNITS_PER_MM, rule.weight));
        }
        return out.toArray(new CompiledRule[0]);
    }

    @NonNull
    private static String key(String designator) {
        return designator == null ? "" : designator.trim().toUpperCase(Locale.ROOT);
    }

    /** An {@link AestheticRule} resolved to component indices. */
    static final class CompiledRule {
        @NonNull
        final AestheticRule.RuleType type;
        @NonNull
        final int[] indices;
        /** Anchor component index for KEEP_NEAR, else {@code -1}. */
        final int anchor;
        @NonNull
        final AestheticRule.BoardEdge edge;
        final double maxDistanceUnits;
        final double weight;

        CompiledRule(@NonNull AestheticRule.RuleType type, @NonNull int[] indices, int anchor,
                @NonNull AestheticRule.BoardEdge edge, double maxDistanceUnits, double weight) {
            this.type = type;
            this.indices = indices;
            this.anchor = anchor;
            this.edge = edge;
            this.maxDistanceUnits = maxDistanceUnits;
            this.weight = weight;
        }
    }

    /**
     * Checks whether two component instances overlap (either bounding-box interior intersection
     * or colliding on the exact same pin hole).
     */
    public static boolean componentsCollide(
            @NonNull PlacementProblem.ComponentSpec a, int ax, int ay, int aRotIdx,
            @NonNull PlacementProblem.ComponentSpec b, int bx, int by, int bRotIdx) {
        IntRect la = a.localBoundsByRot[aRotIdx];
        IntRect lb = b.localBoundsByRot[bRotIdx];
        int l1 = ax + la.leftUnits;
        int t1 = ay + la.topUnits;
        int r1 = ax + la.rightUnits;
        int b1 = ay + la.bottomUnits;
        int l2 = bx + lb.leftUnits;
        int t2 = by + lb.topUnits;
        int r2 = bx + lb.rightUnits;
        int b2 = by + lb.bottomUnits;
        if (l1 < r2 && r1 > l2 && t1 < b2 && b1 > t2) {
            return true;
        }
        return hasSharedPinHole(a, ax, ay, aRotIdx, b, bx, by, bRotIdx);
    }

    /**
     * Checks whether two placed components collide when {@code extraMarginUnits} of clearance is
     * added around component {@code a}.
     */
    static boolean componentsCollideWithMargin(
            @NonNull PlacementProblem.ComponentSpec a, int ax, int ay, int aRotIdx,
            @NonNull PlacementProblem.ComponentSpec b, int bx, int by, int bRotIdx,
            int extraMarginUnits) {
        IntRect la = a.localBoundsByRot[aRotIdx];
        IntRect lb = b.localBoundsByRot[bRotIdx];
        int l1 = ax + la.leftUnits - extraMarginUnits;
        int t1 = ay + la.topUnits - extraMarginUnits;
        int r1 = ax + la.rightUnits + extraMarginUnits;
        int b1 = ay + la.bottomUnits + extraMarginUnits;
        int l2 = bx + lb.leftUnits;
        int t2 = by + lb.topUnits;
        int r2 = bx + lb.rightUnits;
        int b2 = by + lb.bottomUnits;
        if (l1 < r2 && r1 > l2 && t1 < b2 && b1 > t2) {
            return true;
        }
        return hasSharedPinHole(a, ax, ay, aRotIdx, b, bx, by, bRotIdx);
    }

    private static boolean hasSharedPinHole(
            @NonNull PlacementProblem.ComponentSpec a, int ax, int ay, int aRotIdx,
            @NonNull PlacementProblem.ComponentSpec b, int bx, int by, int bRotIdx) {
        int[] aDx = a.rotPinDx[aRotIdx];
        int[] aDy = a.rotPinDy[aRotIdx];
        int[] bDx = b.rotPinDx[bRotIdx];
        int[] bDy = b.rotPinDy[bRotIdx];
        for (int i = 0; i < aDx.length; i++) {
            int px = ax + aDx[i];
            int py = ay + aDy[i];
            for (int j = 0; j < bDx.length; j++) {
                if (px == bx + bDx[j] && py == by + bDy[j]) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Tests whether open interiors of 2D integer segments {@code AB} and {@code CD} intersect
     * (proper crossing or collinear interior overlap; touching only at endpoints returns
     * {@code false}).
     */
    public static boolean segmentsStrictlyIntersect(
            int ax, int ay, int bx, int by,
            int cx, int cy, int dx, int dy) {
        // Shared endpoints are not strict crossings.
        if ((ax == cx && ay == cy) || (ax == dx && ay == dy)
                || (bx == cx && by == cy) || (bx == dx && by == dy)) {
            return false;
        }
        // Degenerate zero-length segments cannot strictly intersect.
        if ((ax == bx && ay == by) || (cx == dx && cy == dy)) {
            return false;
        }

        long o1 = cross(ax, ay, bx, by, cx, cy);
        long o2 = cross(ax, ay, bx, by, dx, dy);
        long o3 = cross(cx, cy, dx, dy, ax, ay);
        long o4 = cross(cx, cy, dx, dy, bx, by);

        // Proper crossing: endpoints lie strictly on opposite sides of each other's supporting line.
        if (((o1 > 0L && o2 < 0L) || (o1 < 0L && o2 > 0L))
                && ((o3 > 0L && o4 < 0L) || (o3 < 0L && o4 > 0L))) {
            return true;
        }

        // Collinear overlapping open interiors (positive-length overlap on the same line).
        if (o1 == 0L && o2 == 0L && o3 == 0L && o4 == 0L) {
            if (ax != bx) {
                int lo = Math.max(Math.min(ax, bx), Math.min(cx, dx));
                int hi = Math.min(Math.max(ax, bx), Math.max(cx, dx));
                return lo < hi;
            } else {
                int lo = Math.max(Math.min(ay, by), Math.min(cy, dy));
                int hi = Math.min(Math.max(ay, by), Math.max(cy, dy));
                return lo < hi;
            }
        }
        return false;
    }

    private static long cross(int ax, int ay, int bx, int by, int cx, int cy) {
        return (long) (bx - ax) * (cy - ay) - (long) (by - ay) * (cx - ax);
    }

    /** Reusable scratch buffers to keep SA iterations allocation-free. */
    static final class Workspace {
        final int[] left;
        final int[] top;
        final int[] right;
        final int[] bottom;

        final int[] pinX;
        final int[] pinY;
        final boolean[] inMst;
        final int[] minDist;
        final int[] parent;

        final int[] segX1;
        final int[] segY1;
        final int[] segX2;
        final int[] segY2;
        final int[] segNet;

        /** Rules compiled for {@link #compiledFrom}; reused while the config's list is the same. */
        @NonNull
        private CompiledRule[] compiledRules = new CompiledRule[0];
        private List<AestheticRule> compiledFrom;

        Workspace(@NonNull PlacementProblem problem) {
            int n = problem.components.size();
            this.left = new int[n];
            this.top = new int[n];
            this.right = new int[n];
            this.bottom = new int[n];

            int maxPinsInNet = 0;
            int totalPossibleSegments = 0;
            for (PlacementProblem.NetSpec net : problem.nets) {
                int k = net.pins.size();
                if (k > maxPinsInNet) {
                    maxPinsInNet = k;
                }
                if (k >= 2) {
                    totalPossibleSegments += (k - 1);
                }
            }
            this.pinX = new int[maxPinsInNet];
            this.pinY = new int[maxPinsInNet];
            this.inMst = new boolean[maxPinsInNet];
            this.minDist = new int[maxPinsInNet];
            this.parent = new int[maxPinsInNet];

            this.segX1 = new int[totalPossibleSegments];
            this.segY1 = new int[totalPossibleSegments];
            this.segX2 = new int[totalPossibleSegments];
            this.segY2 = new int[totalPossibleSegments];
            this.segNet = new int[totalPossibleSegments];
        }

        /** The config's rules resolved for this problem, compiled on first use only. */
        @NonNull
        CompiledRule[] rules(@NonNull PlacementProblem problem, @NonNull PlacementConfig config) {
            if (compiledFrom != config.aestheticRules) {
                compiledRules = compile(problem, config.aestheticRules);
                compiledFrom = config.aestheticRules;
            }
            return compiledRules;
        }
    }
}
