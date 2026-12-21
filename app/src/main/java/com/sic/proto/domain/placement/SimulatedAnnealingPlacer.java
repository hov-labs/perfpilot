package com.sic.proto.domain.placement;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.sic.proto.data.model.ProjectWithDetails;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Pure Java automatic component placement engine using multi-start Simulated Annealing (ADR-004).
 *
 * <p>Hard constraints preserved at every accepted step:
 * <ul>
 *   <li>All movable components remain on {@code gridStepUnits} coordinates inside board bounds;</li>
 *   <li>All pins remain inside board bounds;</li>
 *   <li>Locked placed components ({@code isLocked && isPlaced}) are never moved or rotated;</li>
 *   <li>No component bounding-box overlap or shared pin hole ({@code overlapCount == 0}).</li>
 * </ul>
 */
public final class SimulatedAnnealingPlacer {
    private static final double PROB_SHIFT = 0.50;
    private static final double PROB_ROTATE_CUMULATIVE = 0.75; // 25% rotate, 25% swap
    private static final int TIME_CHECK_MASK = 63; // check nanoTime every 64 iterations

    public SimulatedAnnealingPlacer() {
    }

    /** Runs placement on a Room {@link ProjectWithDetails} with default ADR-004 config. */
    @NonNull
    public PlacementResult place(@NonNull ProjectWithDetails details) {
        return place(PlacementProblem.from(details), PlacementConfig.defaults(), null);
    }

    /** Runs placement on a Room {@link ProjectWithDetails} with custom config and cancellation. */
    @NonNull
    public PlacementResult place(
            @NonNull ProjectWithDetails details,
            @NonNull PlacementConfig config,
            @Nullable AtomicBoolean cancelled) {
        return place(PlacementProblem.from(details), config, cancelled);
    }

    /**
     * Two-phase AI layout (TASK-012, ADR-010). Phase 1: {@link AnchorPlacer} puts the anchor
     * parts on fixed grid places (rows, edges, centre). Phase 2: the usual multi-start annealing
     * arranges all other free parts around those temporarily fixed anchors. If that leaves no
     * overlap-free layout, the plain run without fixed anchors is returned instead
     * ({@link PlacementResult#anchorsFallback}). User locks are untouched: the anchors are fixed
     * only inside this run.
     */
    @NonNull
    public PlacementResult placeWithAnchors(
            @NonNull ProjectWithDetails details,
            @NonNull PlacementConfig config,
            @NonNull List<AnchorSpec> anchors,
            @Nullable AtomicBoolean cancelled) {
        return placeWithAnchors(PlacementProblem.from(details), config, anchors, cancelled);
    }

    /** {@link #placeWithAnchors(ProjectWithDetails, PlacementConfig, List, AtomicBoolean)}. */
    @NonNull
    public PlacementResult placeWithAnchors(
            @NonNull PlacementProblem problem,
            @NonNull PlacementConfig config,
            @NonNull List<AnchorSpec> anchors,
            @Nullable AtomicBoolean cancelled) {
        AnchorPlacer.AnchorPlacementResult phase1 = anchors.isEmpty()
                ? null : AnchorPlacer.place(problem, anchors);
        if (phase1 == null || phase1.isEmpty()) {
            return place(problem, config, cancelled);
        }
        PlacementResult phase2 = place(problem.withFixedPoses(phase1.anchoredPoses), config,
                cancelled);
        if (phase2.cancelled || phase2.feasible) {
            return phase2.withAnchors(
                    phase2.cancelled ? Collections.<String>emptyList()
                            : phase1.anchoredDesignators, false);
        }
        // Too tight around the anchors: never fail, arrange everything freely instead.
        return place(problem, config, cancelled).withAnchors(
                Collections.<String>emptyList(), true);
    }

    /**
     * Runs multi-start Simulated Annealing on a pure {@link PlacementProblem}.
     *
     * @param problem   board, components, and nets
     * @param config    weights, cooling schedule, restarts, budget, and optional seed
     * @param cancelled optional cooperative cancellation flag
     * @return immutable {@link PlacementResult} with before/after metrics and final poses
     */
    @NonNull
    public PlacementResult place(
            @NonNull PlacementProblem problem,
            @NonNull PlacementConfig config,
            @Nullable AtomicBoolean cancelled) {
        long startNanos = System.nanoTime();
        long timeBudgetNanos = config.timeBudgetMs > 0L
                ? config.timeBudgetMs * 1_000_000L
                : Long.MAX_VALUE;

        int n = problem.components.size();
        if (n == 0) {
            return new PlacementResult(
                    Collections.emptyList(),
                    PlacementMetrics.ZERO,
                    PlacementMetrics.ZERO,
                    0,
                    elapsedMs(startNanos),
                    cancelled != null && cancelled.get(),
                    true,
                    null);
        }

        if (cancelled != null && cancelled.get()) {
            return new PlacementResult(
                    Collections.emptyList(),
                    PlacementMetrics.ZERO,
                    PlacementMetrics.ZERO,
                    0,
                    elapsedMs(startNanos),
                    true,
                    false,
                    "Cancelled before start");
        }

        PlacementCostEvaluator.Workspace ws = new PlacementCostEvaluator.Workspace(problem);

        // 1. Obtain valid overlap-free initial layout (preserve existing layout if already fully valid).
        int[] initXs;
        int[] initYs;
        int[] initRotIdx;
        if (isExistingPlacementValid(problem)) {
            initXs = new int[n];
            initYs = new int[n];
            initRotIdx = new int[n];
            for (int i = 0; i < n; i++) {
                PlacementProblem.ComponentSpec spec = problem.components.get(i);
                initXs[i] = spec.initialXUnits;
                initYs[i] = spec.initialYUnits;
                initRotIdx[i] = spec.initialRotationDeg / 90;
            }
        } else {
            GridInitialLayout.LayoutResult initialLayout =
                    GridInitialLayout.layout(problem, config, null, cancelled);
            if (!initialLayout.feasible) {
                return new PlacementResult(
                        Collections.emptyList(),
                        PlacementMetrics.ZERO,
                        PlacementMetrics.ZERO,
                        0,
                        elapsedMs(startNanos),
                        initialLayout.cancelled,
                        false,
                        initialLayout.failureReason);
            }
            initXs = initialLayout.xs;
            initYs = initialLayout.ys;
            initRotIdx = initialLayout.rotIdx;
        }

        PlacementMetrics initialMetrics =
                PlacementCostEvaluator.evaluate(problem, initXs, initYs, initRotIdx, config, ws);

        int[] bestXs = initXs.clone();
        int[] bestYs = initYs.clone();
        int[] bestRotIdx = initRotIdx.clone();
        PlacementMetrics bestMetrics = initialMetrics;

        // Collect indices of movable (not locked+placed) components.
        List<Integer> movableList = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            if (!problem.components.get(i).isFixedOnBoard()) {
                movableList.add(i);
            }
        }
        int movableCount = movableList.size();
        if (movableCount == 0 || config.maxIterationsPerRestart == 0) {
            return new PlacementResult(
                    buildPoses(problem, bestXs, bestYs, bestRotIdx),
                    initialMetrics,
                    bestMetrics,
                    0,
                    elapsedMs(startNanos),
                    cancelled != null && cancelled.get(),
                    bestMetrics.overlapCount == 0,
                    null);
        }

        int[] movable = new int[movableCount];
        for (int i = 0; i < movableCount; i++) {
            movable[i] = movableList.get(i);
        }

        Random rng = config.seed != null ? new Random(config.seed) : new Random();
        int boardW = problem.boardWidthUnits;
        int boardH = problem.boardHeightUnits;
        int gridStep = problem.gridStepUnits;
        int maxRadiusX = Math.max(3, (boardW / gridStep) / 2);
        int maxRadiusY = Math.max(3, (boardH / gridStep) / 2);

        double tempRatio = config.minTemp / config.initialTemp;
        int coolingSteps = tempRatio < 1.0
                ? Math.max(1, (int) Math.ceil(Math.log(tempRatio) / Math.log(config.coolingAlpha)))
                : 1;
        int stepsPerTemp = Math.max(1, config.maxIterationsPerRestart / coolingSteps);

        int totalIterations = 0;
        boolean wasCancelled = false;
        boolean budgetExhausted = false;

        int[] curXs = new int[n];
        int[] curYs = new int[n];
        int[] curRotIdx = new int[n];

        // 2. Multi-start Simulated Annealing loop.
        for (int restart = 0; restart < config.restarts && !wasCancelled && !budgetExhausted; restart++) {
            if (cancelled != null && cancelled.get()) {
                wasCancelled = true;
                break;
            }
            if (restart > 0 && (System.nanoTime() - startNanos) >= timeBudgetNanos) {
                budgetExhausted = true;
                break;
            }

            PlacementMetrics curMetrics;
            if (restart == 0) {
                System.arraycopy(initXs, 0, curXs, 0, n);
                System.arraycopy(initYs, 0, curYs, 0, n);
                System.arraycopy(initRotIdx, 0, curRotIdx, 0, n);
                curMetrics = initialMetrics;
            } else {
                GridInitialLayout.LayoutResult randLayout =
                        GridInitialLayout.layout(problem, config, rng, cancelled);
                if (randLayout.cancelled) {
                    wasCancelled = true;
                    break;
                }
                if (randLayout.feasible) {
                    System.arraycopy(randLayout.xs, 0, curXs, 0, n);
                    System.arraycopy(randLayout.ys, 0, curYs, 0, n);
                    System.arraycopy(randLayout.rotIdx, 0, curRotIdx, 0, n);
                    curMetrics = PlacementCostEvaluator.evaluate(
                            problem, curXs, curYs, curRotIdx, config, ws);
                    if (curMetrics.totalCost < bestMetrics.totalCost) {
                        System.arraycopy(curXs, 0, bestXs, 0, n);
                        System.arraycopy(curYs, 0, bestYs, 0, n);
                        System.arraycopy(curRotIdx, 0, bestRotIdx, 0, n);
                        bestMetrics = curMetrics;
                    }
                } else {
                    System.arraycopy(bestXs, 0, curXs, 0, n);
                    System.arraycopy(bestYs, 0, curYs, 0, n);
                    System.arraycopy(bestRotIdx, 0, curRotIdx, 0, n);
                    curMetrics = bestMetrics;
                }
            }

            double temp = config.initialTemp;
            double tempSpan = Math.max(1e-9, config.initialTemp - config.minTemp);

            for (int iter = 0; iter < config.maxIterationsPerRestart && temp >= config.minTemp; iter++) {
                if (cancelled != null && cancelled.get()) {
                    wasCancelled = true;
                    break;
                }
                if ((iter & TIME_CHECK_MASK) == 0 && iter > 0
                        && (System.nanoTime() - startNanos) >= timeBudgetNanos) {
                    budgetExhausted = true;
                    break;
                }

                totalIterations++;
                double moveRoll = rng.nextDouble();
                boolean doSwap = moveRoll >= PROB_ROTATE_CUMULATIVE && movableCount >= 2;
                boolean doRotate = !doSwap && moveRoll >= PROB_SHIFT;

                if (doSwap) {
                    int mA = rng.nextInt(movableCount);
                    int mB = rng.nextInt(movableCount - 1);
                    if (mB >= mA) {
                        mB++;
                    }
                    int idxA = movable[mA];
                    int idxB = movable[mB];

                    int oldAx = curXs[idxA];
                    int oldAy = curYs[idxA];
                    int rotA = curRotIdx[idxA];
                    int oldBx = curXs[idxB];
                    int oldBy = curYs[idxB];
                    int rotB = curRotIdx[idxB];

                    PlacementProblem.ComponentSpec specA = problem.components.get(idxA);
                    PlacementProblem.ComponentSpec specB = problem.components.get(idxB);

                    if (specA.fitsInBoard(oldBx, oldBy, rotA, boardW, boardH)
                            && specB.fitsInBoard(oldAx, oldAy, rotB, boardW, boardH)
                            && !PlacementCostEvaluator.componentsCollide(
                                    specA, oldBx, oldBy, rotA, specB, oldAx, oldAy, rotB)
                            && !collidesWithOthersExcludingTwo(
                                    problem, specA, oldBx, oldBy, rotA, idxA, idxB, curXs, curYs, curRotIdx)
                            && !collidesWithOthersExcludingTwo(
                                    problem, specB, oldAx, oldAy, rotB, idxA, idxB, curXs, curYs, curRotIdx)) {
                        curXs[idxA] = oldBx;
                        curYs[idxA] = oldBy;
                        curXs[idxB] = oldAx;
                        curYs[idxB] = oldAy;

                        PlacementMetrics cand = PlacementCostEvaluator.evaluate(
                                problem, curXs, curYs, curRotIdx, config, ws);
                        if (acceptMove(cand.totalCost - curMetrics.totalCost, temp, rng)) {
                            curMetrics = cand;
                            if (cand.totalCost < bestMetrics.totalCost) {
                                System.arraycopy(curXs, 0, bestXs, 0, n);
                                System.arraycopy(curYs, 0, bestYs, 0, n);
                                System.arraycopy(curRotIdx, 0, bestRotIdx, 0, n);
                                bestMetrics = cand;
                            }
                        } else {
                            curXs[idxA] = oldAx;
                            curYs[idxA] = oldAy;
                            curXs[idxB] = oldBx;
                            curYs[idxB] = oldBy;
                        }
                    }
                } else if (doRotate) {
                    int idx = movable[rng.nextInt(movableCount)];
                    int oldRot = curRotIdx[idx];
                    int newRot = (oldRot + 1 + rng.nextInt(3)) & 3;
                    int x = curXs[idx];
                    int y = curYs[idx];
                    PlacementProblem.ComponentSpec spec = problem.components.get(idx);

                    if (spec.fitsInBoard(x, y, newRot, boardW, boardH)
                            && !collidesWithOthers(problem, spec, x, y, newRot, idx, curXs, curYs, curRotIdx)) {
                        curRotIdx[idx] = newRot;
                        PlacementMetrics cand = PlacementCostEvaluator.evaluate(
                                problem, curXs, curYs, curRotIdx, config, ws);
                        if (acceptMove(cand.totalCost - curMetrics.totalCost, temp, rng)) {
                            curMetrics = cand;
                            if (cand.totalCost < bestMetrics.totalCost) {
                                System.arraycopy(curXs, 0, bestXs, 0, n);
                                System.arraycopy(curYs, 0, bestYs, 0, n);
                                System.arraycopy(curRotIdx, 0, bestRotIdx, 0, n);
                                bestMetrics = cand;
                            }
                        } else {
                            curRotIdx[idx] = oldRot;
                        }
                    }
                } else {
                    // Shift move (50% of moves; also fallback when movableCount == 1)
                    int idx = movable[rng.nextInt(movableCount)];
                    double tFrac = Math.min(1.0, Math.max(0.0, (temp - config.minTemp) / tempSpan));
                    int radX = Math.max(1, (int) Math.round(3.0 + tFrac * (maxRadiusX - 3)));
                    int radY = Math.max(1, (int) Math.round(3.0 + tFrac * (maxRadiusY - 3)));

                    int dxSteps = rng.nextInt(2 * radX + 1) - radX;
                    int dySteps = rng.nextInt(2 * radY + 1) - radY;
                    if (dxSteps != 0 || dySteps != 0) {
                        int oldX = curXs[idx];
                        int oldY = curYs[idx];
                        int rot = curRotIdx[idx];
                        int newX = oldX + dxSteps * gridStep;
                        int newY = oldY + dySteps * gridStep;
                        PlacementProblem.ComponentSpec spec = problem.components.get(idx);

                        if (spec.fitsInBoard(newX, newY, rot, boardW, boardH)
                                && !collidesWithOthers(problem, spec, newX, newY, rot, idx, curXs, curYs, curRotIdx)) {
                            curXs[idx] = newX;
                            curYs[idx] = newY;
                            PlacementMetrics cand = PlacementCostEvaluator.evaluate(
                                    problem, curXs, curYs, curRotIdx, config, ws);
                            if (acceptMove(cand.totalCost - curMetrics.totalCost, temp, rng)) {
                                curMetrics = cand;
                                if (cand.totalCost < bestMetrics.totalCost) {
                                    System.arraycopy(curXs, 0, bestXs, 0, n);
                                    System.arraycopy(curYs, 0, bestYs, 0, n);
                                    System.arraycopy(curRotIdx, 0, bestRotIdx, 0, n);
                                    bestMetrics = cand;
                                }
                            } else {
                                curXs[idx] = oldX;
                                curYs[idx] = oldY;
                            }
                        }
                    }
                }

                if ((iter + 1) % stepsPerTemp == 0) {
                    temp *= config.coolingAlpha;
                }
            }
        }

        // 3. Fast deterministic greedy polish on the global best if time remains.
        if (!wasCancelled && !budgetExhausted
                && (System.nanoTime() - startNanos) < timeBudgetNanos) {
            bestMetrics = localPolish(
                    problem, config, movable, bestXs, bestYs, bestRotIdx,
                    bestMetrics, ws, cancelled, startNanos, timeBudgetNanos);
        }

        PlacementMetrics finalMetrics =
                PlacementCostEvaluator.evaluate(problem, bestXs, bestYs, bestRotIdx, config, ws);
        boolean feasible = finalMetrics.overlapCount == 0
                && allFitInBoard(problem, bestXs, bestYs, bestRotIdx);

        return new PlacementResult(
                buildPoses(problem, bestXs, bestYs, bestRotIdx),
                initialMetrics,
                finalMetrics,
                totalIterations,
                elapsedMs(startNanos),
                wasCancelled,
                feasible,
                feasible ? null : "Final layout violated board bounds or overlap constraint");
    }

    private static PlacementMetrics localPolish(
            @NonNull PlacementProblem problem,
            @NonNull PlacementConfig config,
            @NonNull int[] movable,
            @NonNull int[] xs,
            @NonNull int[] ys,
            @NonNull int[] rotIdx,
            @NonNull PlacementMetrics bestMetrics,
            @NonNull PlacementCostEvaluator.Workspace ws,
            @Nullable AtomicBoolean cancelled,
            long startNanos,
            long timeBudgetNanos) {
        int boardW = problem.boardWidthUnits;
        int boardH = problem.boardHeightUnits;
        int step = problem.gridStepUnits;
        int[] dirX = {step, -step, 0, 0};
        int[] dirY = {0, 0, step, -step};

        PlacementMetrics best = bestMetrics;
        for (int pass = 0; pass < 3; pass++) {
            boolean improved = false;
            for (int idx : movable) {
                if ((cancelled != null && cancelled.get())
                        || (System.nanoTime() - startNanos) >= timeBudgetNanos) {
                    return best;
                }
                PlacementProblem.ComponentSpec spec = problem.components.get(idx);

                // Try single-step cardinal shifts
                int curX = xs[idx];
                int curY = ys[idx];
                int curR = rotIdx[idx];
                for (int d = 0; d < 4; d++) {
                    int nx = curX + dirX[d];
                    int ny = curY + dirY[d];
                    if (!spec.fitsInBoard(nx, ny, curR, boardW, boardH)
                            || collidesWithOthers(problem, spec, nx, ny, curR, idx, xs, ys, rotIdx)) {
                        continue;
                    }
                    xs[idx] = nx;
                    ys[idx] = ny;
                    PlacementMetrics cand = PlacementCostEvaluator.evaluate(
                            problem, xs, ys, rotIdx, config, ws);
                    if (cand.totalCost + 1e-9 < best.totalCost) {
                        best = cand;
                        curX = nx;
                        curY = ny;
                        improved = true;
                    } else {
                        xs[idx] = curX;
                        ys[idx] = curY;
                    }
                }

                // Try rotations 90 / 180 / 270
                for (int dr = 1; dr <= 3; dr++) {
                    int nr = (curR + dr) & 3;
                    if (!spec.fitsInBoard(curX, curY, nr, boardW, boardH)
                            || collidesWithOthers(problem, spec, curX, curY, nr, idx, xs, ys, rotIdx)) {
                        continue;
                    }
                    rotIdx[idx] = nr;
                    PlacementMetrics cand = PlacementCostEvaluator.evaluate(
                            problem, xs, ys, rotIdx, config, ws);
                    if (cand.totalCost + 1e-9 < best.totalCost) {
                        best = cand;
                        curR = nr;
                        improved = true;
                    } else {
                        rotIdx[idx] = curR;
                    }
                }
            }
            if (!improved) {
                break;
            }
        }
        return best;
    }

    private static boolean acceptMove(double deltaCost, double temperature, @NonNull Random rng) {
        if (deltaCost <= 0.0) {
            return true;
        }
        return rng.nextDouble() < Math.exp(-deltaCost / temperature);
    }

    private static boolean isExistingPlacementValid(@NonNull PlacementProblem problem) {
        int n = problem.components.size();
        int boardW = problem.boardWidthUnits;
        int boardH = problem.boardHeightUnits;
        int step = problem.gridStepUnits;

        for (int i = 0; i < n; i++) {
            PlacementProblem.ComponentSpec spec = problem.components.get(i);
            if (!spec.placed) {
                return false;
            }
            int r = spec.initialRotationDeg / 90;
            if (!spec.isFixedOnBoard()
                    && (spec.initialXUnits % step != 0 || spec.initialYUnits % step != 0)) {
                return false;
            }
            if (!spec.fitsInBoard(spec.initialXUnits, spec.initialYUnits, r, boardW, boardH)) {
                return false;
            }
            for (int j = 0; j < i; j++) {
                PlacementProblem.ComponentSpec other = problem.components.get(j);
                if (PlacementCostEvaluator.componentsCollide(
                        spec, spec.initialXUnits, spec.initialYUnits, r,
                        other, other.initialXUnits, other.initialYUnits,
                        other.initialRotationDeg / 90)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean collidesWithOthers(
            @NonNull PlacementProblem problem,
            @NonNull PlacementProblem.ComponentSpec spec,
            int x,
            int y,
            int r,
            int selfIdx,
            @NonNull int[] xs,
            @NonNull int[] ys,
            @NonNull int[] rotIdx) {
        int n = problem.components.size();
        for (int j = 0; j < n; j++) {
            if (j == selfIdx) {
                continue;
            }
            if (PlacementCostEvaluator.componentsCollide(
                    spec, x, y, r, problem.components.get(j), xs[j], ys[j], rotIdx[j])) {
                return true;
            }
        }
        return false;
    }

    private static boolean collidesWithOthersExcludingTwo(
            @NonNull PlacementProblem problem,
            @NonNull PlacementProblem.ComponentSpec spec,
            int x,
            int y,
            int r,
            int excludeA,
            int excludeB,
            @NonNull int[] xs,
            @NonNull int[] ys,
            @NonNull int[] rotIdx) {
        int n = problem.components.size();
        for (int j = 0; j < n; j++) {
            if (j == excludeA || j == excludeB) {
                continue;
            }
            if (PlacementCostEvaluator.componentsCollide(
                    spec, x, y, r, problem.components.get(j), xs[j], ys[j], rotIdx[j])) {
                return true;
            }
        }
        return false;
    }

    private static boolean allFitInBoard(
            @NonNull PlacementProblem problem,
            @NonNull int[] xs,
            @NonNull int[] ys,
            @NonNull int[] rotIdx) {
        int n = problem.components.size();
        for (int i = 0; i < n; i++) {
            if (!problem.components.get(i).fitsInBoard(
                    xs[i], ys[i], rotIdx[i], problem.boardWidthUnits, problem.boardHeightUnits)) {
                return false;
            }
        }
        return true;
    }

    @NonNull
    private static List<ComponentPose> buildPoses(
            @NonNull PlacementProblem problem,
            @NonNull int[] xs,
            @NonNull int[] ys,
            @NonNull int[] rotIdx) {
        int n = problem.components.size();
        List<ComponentPose> poses = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            poses.add(new ComponentPose(
                    problem.components.get(i).componentId,
                    xs[i],
                    ys[i],
                    rotIdx[i] * 90));
        }
        return poses;
    }

    private static long elapsedMs(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000L;
    }
}
