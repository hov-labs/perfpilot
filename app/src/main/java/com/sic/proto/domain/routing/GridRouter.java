package com.sic.proto.domain.routing;

import androidx.annotation.NonNull;

import com.sic.proto.data.entity.ComponentInstanceEntity;
import com.sic.proto.data.entity.NetEntity;
import com.sic.proto.data.entity.PinInstanceEntity;
import com.sic.proto.data.entity.ProjectEntity;
import com.sic.proto.data.model.BoardGeometry;
import com.sic.proto.data.model.ComponentWithPins;
import com.sic.proto.data.model.IntPoint;
import com.sic.proto.data.model.IntRect;
import com.sic.proto.data.model.NetWithPins;
import com.sic.proto.data.model.ProjectWithDetails;
import com.sic.proto.data.model.RouteLayer;
import com.sic.proto.domain.engineering.CurrentCalculator;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * Pure Java 2-layer orthogonal A* (Lee-style grid) router for perfboards and single-sided PCBs.
 *
 * <p>Routes MST pin pairs (shortest pairs first) across {@link RouteLayer#BOTTOM} and
 * {@link RouteLayer#JUMPER}:
 * <ul>
 *   <li>Foreign pins and foreign bottom traces block {@code BOTTOM};</li>
 *   <li>Transitions to {@code JUMPER} are permitted at non-body-covered holes (or the net's own
 *       pins) to bridge over foreign bottom traces, penalized by {@link RoutingConfig#jumperPenalty};</li>
 *   <li>Consecutive collinear grid steps on the same layer are merged into minimal
 *       {@link RoutedSegment}s with trace width computed via {@link CurrentCalculator};</li>
 *   <li>Real cut wire lengths account for routed path detours, jumper body heights,
 *       {@link RoutingConfig#routingSlackFactor}, and {@link RoutingConfig#solderLeadMarginMm}.</li>
 * </ul>
 */
public final class GridRouter {
    private static final int LAYER_BOTTOM = 0;
    private static final int LAYER_JUMPER = 1;
    private static final int NUM_LAYERS = 2;

    // 4 orthogonal directions + NONE for start/layer-switch
    private static final int[] DIR_DC = {1, -1, 0, 0};
    private static final int[] DIR_DR = {0, 0, 1, -1};
    private static final int DIR_NONE = 4;
    private static final int NUM_DIRS = 5;

    private static final long UNCONNECTED_PIN_SENTINEL = -1L;

    public GridRouter() {
    }

    /** Routes all placed components' nets using project default {@link RoutingConfig}. */
    @NonNull
    public RoutingResult route(@NonNull ProjectWithDetails details) {
        return route(details, RoutingConfig.forProject(details.project));
    }

    /**
     * Routes all placed components' nets on an orthogonal grid using A* search.
     *
     * @param details project with components and nets
     * @param config  routing penalties, grid step, and wire-length parameters
     * @return immutable {@link RoutingResult} with merged segments and wire estimates
     */
    @NonNull
    public RoutingResult route(
            @NonNull ProjectWithDetails details,
            @NonNull RoutingConfig config) {
        if (details.project == null) {
            throw new IllegalArgumentException("ProjectWithDetails.project must not be null");
        }
        ProjectEntity project = details.project;
        int step = config.gridStepUnits > 0 ? config.gridStepUnits : project.gridStepUnits;
        if (step <= 0) {
            step = BoardGeometry.DEFAULT_GRID_STEP_UNITS;
        }
        BoardGeometry.validateBoardDimensions(
                project.boardWidthUnits, project.boardHeightUnits, step);

        int cols = project.boardWidthUnits / step + 1;
        int rows = project.boardHeightUnits / step + 1;
        int numCells = cols * rows;

        // Collect known nets in stable order.
        Map<Long, NetEntity> knownNets = new LinkedHashMap<>();
        for (NetWithPins nwp : details.getNets()) {
            if (nwp != null && nwp.net != null) {
                knownNets.put(nwp.net.id, nwp.net);
            }
        }

        // Grid occupancy maps.
        long[] pinNetOwner = new long[numCells];
        boolean[] bodyCoversCell = new boolean[numCells];
        int[] bodyHeightAtCell = new int[numCells];
        long[] bottomNetOwner = new long[numCells];
        long[] jumperNetOwner = new long[numCells];

        Map<Long, List<Integer>> placedPinCellsByNet = new LinkedHashMap<>();
        for (Long netId : knownNets.keySet()) {
            placedPinCellsByNet.put(netId, new ArrayList<>());
        }

        // 1. Register placed component bodies and pin holes on the grid.
        for (ComponentWithPins cwp : details.getComponents()) {
            if (cwp == null || cwp.component == null || !cwp.component.isPlaced) {
                continue;
            }
            ComponentInstanceEntity comp = cwp.component;
            int rot = BoardGeometry.isValidRotationDeg(comp.rotationDeg)
                    ? BoardGeometry.normalizeRotationDeg(comp.rotationDeg)
                    : 0;
            List<PinInstanceEntity> pins = cwp.getPins();
            List<IntPoint> localOffsets = new ArrayList<>(pins.size());
            Set<Integer> compPinCells = new HashSet<>();

            for (PinInstanceEntity pin : pins) {
                localOffsets.add(new IntPoint(pin.dxUnits, pin.dyUnits));
                IntPoint absPin = BoardGeometry.toBoardPinPosition(
                        comp.xUnits, comp.yUnits, pin.dxUnits, pin.dyUnits, rot);
                int c = clamp(Math.round(absPin.xUnits / (float) step), 0, cols - 1);
                int r = clamp(Math.round(absPin.yUnits / (float) step), 0, rows - 1);
                int cell = r * cols + c;
                compPinCells.add(cell);

                if (pin.netId != null && knownNets.containsKey(pin.netId)) {
                    pinNetOwner[cell] = pin.netId;
                    List<Integer> netCells = placedPinCellsByNet.get(pin.netId);
                    if (netCells != null && !netCells.contains(cell)) {
                        netCells.add(cell);
                    }
                } else if (pinNetOwner[cell] == 0L) {
                    pinNetOwner[cell] = UNCONNECTED_PIN_SENTINEL;
                }
            }

            IntRect bounds = BoardGeometry.getComponentBounds(
                    comp.xUnits, comp.yUnits,
                    Math.max(0, comp.widthUnits), Math.max(0, comp.heightUnits),
                    rot, localOffsets);
            int minC = clamp((int) Math.ceil(bounds.leftUnits / (double) step), 0, cols - 1);
            int maxC = clamp((int) Math.floor(bounds.rightUnits / (double) step), 0, cols - 1);
            int minR = clamp((int) Math.ceil(bounds.topUnits / (double) step), 0, rows - 1);
            int maxR = clamp((int) Math.floor(bounds.bottomUnits / (double) step), 0, rows - 1);
            int bh = Math.max(0, comp.bodyHeightUnits);

            for (int r = minR; r <= maxR; r++) {
                int rowBase = r * cols;
                for (int c = minC; c <= maxC; c++) {
                    int cell = rowBase + c;
                    if (!compPinCells.contains(cell)) {
                        bodyCoversCell[cell] = true;
                        if (bh > bodyHeightAtCell[cell]) {
                            bodyHeightAtCell[cell] = bh;
                        }
                    }
                }
            }
        }

        // 2. Build MST pin pairs per net and sort globally shortest-first.
        List<PinPair> allPairs = new ArrayList<>();
        for (Map.Entry<Long, List<Integer>> entry : placedPinCellsByNet.entrySet()) {
            long netId = entry.getKey();
            List<Integer> cells = entry.getValue();
            if (cells.size() < 2) {
                continue;
            }
            allPairs.addAll(buildMstPairs(netId, cells, cols));
        }

        allPairs.sort((a, b) -> {
            int cmpDist = Integer.compare(a.manhattanSteps, b.manhattanSteps);
            if (cmpDist != 0) {
                return cmpDist;
            }
            int cmpNet = Long.compare(a.netId, b.netId);
            if (cmpNet != 0) {
                return cmpNet;
            }
            int cmpSrc = Integer.compare(a.srcCell, b.srcCell);
            return cmpSrc != 0 ? cmpSrc : Integer.compare(a.dstCell, b.dstCell);
        });

        // 3. Route each pair with 2-layer orthogonal A*.
        Map<Long, NetRouteAccumulator> accByNet = new LinkedHashMap<>();
        for (NetEntity net : knownNets.values()) {
            int widthUnits = CurrentCalculator.recommendedTraceWidthUnits(net.expectedCurrentMa);
            accByNet.put(net.id, new NetRouteAccumulator(net.id, net.name, widthUnits));
        }

        int unroutedPairs = 0;
        AStarScratch scratch = new AStarScratch(numCells * NUM_LAYERS * NUM_DIRS);

        for (PinPair pair : allPairs) {
            List<PathStep> path = findPathAStar(
                    pair.netId, pair.srcCell, pair.dstCell,
                    cols, rows,
                    pinNetOwner, bodyCoversCell, bodyHeightAtCell,
                    bottomNetOwner, jumperNetOwner,
                    config, false, scratch);
            if (path == null) {
                // Fallback pass: allow insulated aerial jumper crossing on JUMPER layer with high penalty.
                path = findPathAStar(
                        pair.netId, pair.srcCell, pair.dstCell,
                        cols, rows,
                        pinNetOwner, bodyCoversCell, bodyHeightAtCell,
                        bottomNetOwner, jumperNetOwner,
                        config, true, scratch);
            }
            if (path == null) {
                unroutedPairs++;
                continue;
            }

            NetRouteAccumulator acc = accByNet.get(pair.netId);
            commitPath(
                    pair.netId, path, acc,
                    bottomNetOwner, jumperNetOwner, bodyHeightAtCell,
                    config);
        }

        // 4. Merge collinear edges into minimal RoutedSegments and compute WireLengthEstimates.
        List<RoutedSegment> allSegments = new ArrayList<>();
        List<WireLengthEstimate> estimates = new ArrayList<>();
        double totalRouteLengthMm = 0.0;
        double totalCutLengthMm = 0.0;
        int totalJumpers = 0;

        for (NetRouteAccumulator acc : accByNet.values()) {
            if (acc.bottomEdges.isEmpty() && acc.jumperEdges.isEmpty()) {
                continue;
            }
            List<RoutedSegment> netSegments = new ArrayList<>();
            netSegments.addAll(mergeEdges(acc.netId, RouteLayer.BOTTOM, acc.widthUnits,
                    acc.bottomEdges, cols, step));
            netSegments.addAll(mergeEdges(acc.netId, RouteLayer.JUMPER, acc.widthUnits,
                    acc.jumperEdges, cols, step));
            allSegments.addAll(netSegments);

            long routeUnits = 0L;
            for (RoutedSegment seg : netSegments) {
                routeUnits += seg.lengthUnits();
            }
            double routeLengthMm = routeUnits / (double) BoardGeometry.UNITS_PER_MM;
            double heightAllowanceMm = acc.heightAllowanceUnits / (double) BoardGeometry.UNITS_PER_MM;
            int totalWirePieces = acc.bottomRuns + acc.jumperRuns;
            double solderMarginMm = 2.0 * config.solderLeadMarginMm * totalWirePieces;
            double cutLengthMm = routeLengthMm * config.routingSlackFactor
                    + heightAllowanceMm
                    + solderMarginMm;

            int bends = countBends(acc.bottomEdges, cols) + countBends(acc.jumperEdges, cols);

            WireLengthEstimate est = new WireLengthEstimate(
                    acc.netId,
                    acc.netName,
                    routeLengthMm,
                    heightAllowanceMm,
                    solderMarginMm,
                    cutLengthMm,
                    acc.jumperRuns,
                    bends);
            estimates.add(est);

            totalRouteLengthMm += routeLengthMm;
            totalCutLengthMm += cutLengthMm;
            totalJumpers += acc.jumperRuns;
        }

        return new RoutingResult(
                allSegments,
                estimates,
                unroutedPairs,
                totalRouteLengthMm,
                totalCutLengthMm,
                totalJumpers,
                unroutedPairs == 0);
    }

    @NonNull
    private static List<PinPair> buildMstPairs(
            long netId, @NonNull List<Integer> cells, int cols) {
        int k = cells.size();
        boolean[] inMst = new boolean[k];
        int[] minDist = new int[k];
        int[] parent = new int[k];
        Arrays.fill(minDist, Integer.MAX_VALUE);
        Arrays.fill(parent, -1);

        inMst[0] = true;
        int c0 = cells.get(0) % cols;
        int r0 = cells.get(0) / cols;
        for (int i = 1; i < k; i++) {
            int ci = cells.get(i) % cols;
            int ri = cells.get(i) / cols;
            minDist[i] = Math.abs(ci - c0) + Math.abs(ri - r0);
            parent[i] = 0;
        }

        List<PinPair> pairs = new ArrayList<>(k - 1);
        for (int step = 1; step < k; step++) {
            int best = -1;
            int bestD = Integer.MAX_VALUE;
            for (int i = 1; i < k; i++) {
                if (!inMst[i] && minDist[i] < bestD) {
                    bestD = minDist[i];
                    best = i;
                }
            }
            if (best < 0) {
                break;
            }
            inMst[best] = true;
            pairs.add(new PinPair(netId, cells.get(parent[best]), cells.get(best), bestD));

            int cb = cells.get(best) % cols;
            int rb = cells.get(best) / cols;
            for (int i = 1; i < k; i++) {
                if (!inMst[i]) {
                    int ci = cells.get(i) % cols;
                    int ri = cells.get(i) / cols;
                    int d = Math.abs(ci - cb) + Math.abs(ri - rb);
                    if (d < minDist[i]) {
                        minDist[i] = d;
                        parent[i] = best;
                    }
                }
            }
        }
        return pairs;
    }

    private static List<PathStep> findPathAStar(
            long netId,
            int srcCell,
            int dstCell,
            int cols,
            int rows,
            long[] pinNetOwner,
            boolean[] bodyCoversCell,
            int[] bodyHeightAtCell,
            long[] bottomNetOwner,
            long[] jumperNetOwner,
            RoutingConfig config,
            boolean allowJumperCross,
            AStarScratch scratch) {
        int dstCol = dstCell % cols;
        int dstRow = dstCell / cols;

        scratch.reset();
        int startState = encodeState(srcCell, LAYER_BOTTOM, DIR_NONE);
        scratch.setG(startState, 0.0, -1);

        PriorityQueue<SearchNode> open = new PriorityQueue<>(
                Comparator.comparingDouble(a -> a.fScore));
        double h0 = 0.95 * (Math.abs((srcCell % cols) - dstCol)
                + Math.abs((srcCell / cols) - dstRow));
        open.add(new SearchNode(startState, h0));

        int expansions = 0;
        int goalState = -1;

        while (!open.isEmpty() && expansions < config.maxSearchExpansions) {
            SearchNode cur = open.poll();
            int state = cur.state;
            if (scratch.isClosed(state)) {
                continue;
            }
            scratch.markClosed(state);
            expansions++;

            int dir = state % NUM_DIRS;
            int rem = state / NUM_DIRS;
            int layer = rem % NUM_LAYERS;
            int cell = rem / NUM_LAYERS;

            if (cell == dstCell) {
                goalState = state;
                break;
            }

            double curG = scratch.getG(state);
            int c = cell % cols;
            int r = cell / cols;

            // 1. Orthogonal movement on the current layer
            for (int ndir = 0; ndir < 4; ndir++) {
                int nc = c + DIR_DC[ndir];
                int nr = r + DIR_DR[ndir];
                if (nc < 0 || nc >= cols || nr < 0 || nr >= rows) {
                    continue;
                }
                int nCell = nr * cols + nc;

                // Foreign pins (including unconnected component leads) are strictly impassable.
                long pinOwner = pinNetOwner[nCell];
                if (pinOwner != 0L && pinOwner != netId) {
                    continue;
                }

                double stepCost;
                if (layer == LAYER_BOTTOM) {
                    long bOwner = bottomNetOwner[nCell];
                    if (bOwner != 0L && bOwner != netId) {
                        continue;
                    }
                    stepCost = (bOwner == netId) ? 0.95 : 1.0;
                } else {
                    long jOwner = jumperNetOwner[nCell];
                    if (jOwner != 0L && jOwner != netId) {
                        if (!allowJumperCross) {
                            continue;
                        }
                        stepCost = 16.0;
                    } else {
                        stepCost = (jOwner == netId) ? 0.95 : 1.2;
                    }
                    if (bodyCoversCell[nCell]) {
                        stepCost += 6.0 + (bodyHeightAtCell[nCell] / 100.0);
                    }
                }

                if (dir != DIR_NONE && dir != ndir) {
                    stepCost += config.bendPenalty;
                }

                int nextState = encodeState(nCell, layer, ndir);
                if (scratch.isClosed(nextState)) {
                    continue;
                }
                double tentativeG = curG + stepCost;
                if (tentativeG < scratch.getG(nextState)) {
                    scratch.setG(nextState, tentativeG, state);
                    double h = 0.95 * (Math.abs(nc - dstCol) + Math.abs(nr - dstRow));
                    open.add(new SearchNode(nextState, tentativeG + h));
                }
            }

            // 2. Layer transition (BOTTOM <-> JUMPER via hole) at current cell
            int targetLayer = (layer == LAYER_BOTTOM) ? LAYER_JUMPER : LAYER_BOTTOM;
            if (canTransitionLayerAt(cell, netId, targetLayer,
                    pinNetOwner, bodyCoversCell, bottomNetOwner, jumperNetOwner)) {
                double viaCost = (targetLayer == LAYER_JUMPER) ? config.jumperPenalty : 0.5;
                int nextState = encodeState(cell, targetLayer, DIR_NONE);
                if (!scratch.isClosed(nextState)) {
                    double tentativeG = curG + viaCost;
                    if (tentativeG < scratch.getG(nextState)) {
                        scratch.setG(nextState, tentativeG, state);
                        double h = 0.95 * (Math.abs(c - dstCol) + Math.abs(r - dstRow));
                        open.add(new SearchNode(nextState, tentativeG + h));
                    }
                }
            }
        }

        if (goalState < 0) {
            return null;
        }

        // Reconstruct path from goalState back to startState.
        List<Integer> states = new ArrayList<>();
        for (int s = goalState; s >= 0; s = scratch.getParent(s)) {
            states.add(s);
        }
        Collections.reverse(states);

        List<PathStep> steps = new ArrayList<>(states.size());
        for (int i = 0; i + 1 < states.size(); i++) {
            int s1 = states.get(i);
            int s2 = states.get(i + 1);
            int layer1 = (s1 / NUM_DIRS) % NUM_LAYERS;
            int cell1 = (s1 / NUM_DIRS) / NUM_LAYERS;
            int layer2 = (s2 / NUM_DIRS) % NUM_LAYERS;
            int cell2 = (s2 / NUM_DIRS) / NUM_LAYERS;
            if (cell1 != cell2) {
                steps.add(new PathStep(cell1, cell2, layer1));
            } else if (layer1 != layer2) {
                steps.add(new PathStep(cell1, cell1, layer2, true));
            }
        }
        return steps;
    }

    private static boolean canTransitionLayerAt(
            int cell,
            long netId,
            int targetLayer,
            long[] pinNetOwner,
            boolean[] bodyCoversCell,
            long[] bottomNetOwner,
            long[] jumperNetOwner) {
        long pinOwner = pinNetOwner[cell];
        if (pinOwner != 0L && pinOwner != netId) {
            return false;
        }
        // Cannot drill/drop a jumper hole underneath a component body unless it is this net's own pin.
        if (bodyCoversCell[cell] && pinOwner != netId) {
            return false;
        }
        long bOwner = bottomNetOwner[cell];
        if (bOwner != 0L && bOwner != netId) {
            return false;
        }
        long jOwner = jumperNetOwner[cell];
        if (jOwner != 0L && jOwner != netId) {
            return false;
        }
        return targetLayer == LAYER_BOTTOM || targetLayer == LAYER_JUMPER;
    }

    private static void commitPath(
            long netId,
            @NonNull List<PathStep> steps,
            @NonNull NetRouteAccumulator acc,
            @NonNull long[] bottomNetOwner,
            @NonNull long[] jumperNetOwner,
            @NonNull int[] bodyHeightAtCell,
            @NonNull RoutingConfig config) {
        int activeLayer = -1;
        boolean currentRunAddedNewEdge = false;
        int currentJumperMaxBodyHeight = 0;

        for (PathStep step : steps) {
            if (step.isVia) {
                // Via hole belongs to this net on BOTH layers so no foreign trace shorts the solder joint.
                bottomNetOwner[step.fromCell] = netId;
                jumperNetOwner[step.fromCell] = netId;
                if (activeLayer == LAYER_JUMPER && currentRunAddedNewEdge) {
                    finalizeJumperRun(acc, currentJumperMaxBodyHeight, config);
                } else if (activeLayer == LAYER_BOTTOM && currentRunAddedNewEdge) {
                    acc.bottomRuns++;
                }
                activeLayer = step.layer;
                currentRunAddedNewEdge = false;
                currentJumperMaxBodyHeight = 0;
                continue;
            }

            if (activeLayer != step.layer) {
                if (activeLayer == LAYER_JUMPER && currentRunAddedNewEdge) {
                    finalizeJumperRun(acc, currentJumperMaxBodyHeight, config);
                } else if (activeLayer == LAYER_BOTTOM && currentRunAddedNewEdge) {
                    acc.bottomRuns++;
                }
                activeLayer = step.layer;
                currentRunAddedNewEdge = false;
                currentJumperMaxBodyHeight = 0;
            }

            long edgeKey = encodeUndirectedEdge(step.fromCell, step.toCell);
            if (step.layer == LAYER_BOTTOM) {
                bottomNetOwner[step.fromCell] = netId;
                bottomNetOwner[step.toCell] = netId;
                if (acc.bottomEdges.add(edgeKey)) {
                    currentRunAddedNewEdge = true;
                }
            } else {
                if (jumperNetOwner[step.fromCell] == 0L) {
                    jumperNetOwner[step.fromCell] = netId;
                }
                if (jumperNetOwner[step.toCell] == 0L) {
                    jumperNetOwner[step.toCell] = netId;
                }
                if (acc.jumperEdges.add(edgeKey)) {
                    currentRunAddedNewEdge = true;
                }
                int bh = Math.max(bodyHeightAtCell[step.fromCell], bodyHeightAtCell[step.toCell]);
                if (bh > currentJumperMaxBodyHeight) {
                    currentJumperMaxBodyHeight = bh;
                }
            }
        }

        if (activeLayer == LAYER_JUMPER && currentRunAddedNewEdge) {
            finalizeJumperRun(acc, currentJumperMaxBodyHeight, config);
        } else if (activeLayer == LAYER_BOTTOM && currentRunAddedNewEdge) {
            acc.bottomRuns++;
        }
    }

    private static void finalizeJumperRun(
            @NonNull NetRouteAccumulator acc,
            int maxBodyHeightUnits,
            @NonNull RoutingConfig config) {
        acc.jumperRuns++;
        int clearanceUnits = maxBodyHeightUnits > 0
                ? Math.max(config.defaultJumperHeightUnits,
                        maxBodyHeightUnits + config.bodyClearanceUnits)
                : config.defaultJumperHeightUnits;
        // Vertical rise + vertical drop = 2 * clearance height.
        acc.heightAllowanceUnits += 2L * clearanceUnits;
    }

    /**
     * Merges all collinear unit grid edges of one net and layer into minimal straight
     * {@link RoutedSegment}s.
     */
    @NonNull
    private static List<RoutedSegment> mergeEdges(
            long netId,
            @NonNull RouteLayer layer,
            int widthUnits,
            @NonNull Set<Long> edges,
            int cols,
            int step) {
        if (edges.isEmpty()) {
            return Collections.emptyList();
        }
        Map<Integer, List<int[]>> horizByRow = new HashMap<>();
        Map<Integer, List<int[]>> vertByCol = new HashMap<>();

        for (long key : edges) {
            int u = (int) (key >>> 32);
            int v = (int) key;
            int c1 = u % cols;
            int r1 = u / cols;
            int c2 = v % cols;
            int r2 = v / cols;
            if (r1 == r2) {
                int lo = Math.min(c1, c2);
                int hi = Math.max(c1, c2);
                horizByRow.computeIfAbsent(r1, k -> new ArrayList<>()).add(new int[]{lo, hi});
            } else {
                int lo = Math.min(r1, r2);
                int hi = Math.max(r1, r2);
                vertByCol.computeIfAbsent(c1, k -> new ArrayList<>()).add(new int[]{lo, hi});
            }
        }

        List<RoutedSegment> result = new ArrayList<>();

        List<Integer> sortedRows = new ArrayList<>(horizByRow.keySet());
        Collections.sort(sortedRows);
        for (int row : sortedRows) {
            List<int[]> spans = horizByRow.get(row);
            spans.sort(Comparator.comparingInt(a -> a[0]));
            int start = spans.get(0)[0];
            int end = spans.get(0)[1];
            for (int i = 1; i < spans.size(); i++) {
                int[] cur = spans.get(i);
                if (cur[0] <= end) {
                    end = Math.max(end, cur[1]);
                } else {
                    result.add(new RoutedSegment(
                            netId, layer, start * step, row * step, end * step, row * step, widthUnits));
                    start = cur[0];
                    end = cur[1];
                }
            }
            result.add(new RoutedSegment(
                    netId, layer, start * step, row * step, end * step, row * step, widthUnits));
        }

        List<Integer> sortedCols = new ArrayList<>(vertByCol.keySet());
        Collections.sort(sortedCols);
        for (int col : sortedCols) {
            List<int[]> spans = vertByCol.get(col);
            spans.sort(Comparator.comparingInt(a -> a[0]));
            int start = spans.get(0)[0];
            int end = spans.get(0)[1];
            for (int i = 1; i < spans.size(); i++) {
                int[] cur = spans.get(i);
                if (cur[0] <= end) {
                    end = Math.max(end, cur[1]);
                } else {
                    result.add(new RoutedSegment(
                            netId, layer, col * step, start * step, col * step, end * step, widthUnits));
                    start = cur[0];
                    end = cur[1];
                }
            }
            result.add(new RoutedSegment(
                    netId, layer, col * step, start * step, col * step, end * step, widthUnits));
        }

        return result;
    }

    private static int countBends(@NonNull Set<Long> edges, int cols) {
        if (edges.isEmpty()) {
            return 0;
        }
        Set<Integer> horizNodes = new HashSet<>();
        Set<Integer> vertNodes = new HashSet<>();
        for (long key : edges) {
            int u = (int) (key >>> 32);
            int v = (int) key;
            if (u / cols == v / cols) {
                horizNodes.add(u);
                horizNodes.add(v);
            } else {
                vertNodes.add(u);
                vertNodes.add(v);
            }
        }
        int bends = 0;
        for (Integer node : horizNodes) {
            if (vertNodes.contains(node)) {
                bends++;
            }
        }
        return bends;
    }

    private static int encodeState(int cell, int layer, int dir) {
        return (cell * NUM_LAYERS + layer) * NUM_DIRS + dir;
    }

    private static long encodeUndirectedEdge(int a, int b) {
        int lo = Math.min(a, b);
        int hi = Math.max(a, b);
        return (((long) lo) << 32) | (hi & 0xFFFFFFFFL);
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static final class PinPair {
        final long netId;
        final int srcCell;
        final int dstCell;
        final int manhattanSteps;

        PinPair(long netId, int srcCell, int dstCell, int manhattanSteps) {
            this.netId = netId;
            this.srcCell = srcCell;
            this.dstCell = dstCell;
            this.manhattanSteps = manhattanSteps;
        }
    }

    private static final class SearchNode {
        final int state;
        final double fScore;

        SearchNode(int state, double fScore) {
            this.state = state;
            this.fScore = fScore;
        }
    }

    private static final class PathStep {
        final int fromCell;
        final int toCell;
        final int layer;
        final boolean isVia;

        PathStep(int fromCell, int toCell, int layer) {
            this(fromCell, toCell, layer, false);
        }

        PathStep(int fromCell, int toCell, int layer, boolean isVia) {
            this.fromCell = fromCell;
            this.toCell = toCell;
            this.layer = layer;
            this.isVia = isVia;
        }
    }

    private static final class NetRouteAccumulator {
        final long netId;
        final String netName;
        final int widthUnits;
        final Set<Long> bottomEdges = new HashSet<>();
        final Set<Long> jumperEdges = new HashSet<>();
        int bottomRuns;
        int jumperRuns;
        long heightAllowanceUnits;

        NetRouteAccumulator(long netId, String netName, int widthUnits) {
            this.netId = netId;
            this.netName = netName;
            this.widthUnits = widthUnits;
        }
    }

    /** Generation-stamped reusable A* arrays avoiding O(N) array fills per pin pair. */
    private static final class AStarScratch {
        private final double[] gScore;
        private final int[] parent;
        private final int[] seenGen;
        private final int[] closedGen;
        private int generation = 0;

        AStarScratch(int stateCount) {
            this.gScore = new double[stateCount];
            this.parent = new int[stateCount];
            this.seenGen = new int[stateCount];
            this.closedGen = new int[stateCount];
        }

        void reset() {
            generation++;
            if (generation == Integer.MAX_VALUE) {
                Arrays.fill(seenGen, 0);
                Arrays.fill(closedGen, 0);
                generation = 1;
            }
        }

        double getG(int state) {
            return seenGen[state] == generation ? gScore[state] : Double.POSITIVE_INFINITY;
        }

        void setG(int state, double g, int parentState) {
            seenGen[state] = generation;
            gScore[state] = g;
            parent[state] = parentState;
        }

        int getParent(int state) {
            return seenGen[state] == generation ? parent[state] : -1;
        }

        boolean isClosed(int state) {
            return closedGen[state] == generation;
        }

        void markClosed(int state) {
            closedGen[state] = generation;
        }
    }
}
