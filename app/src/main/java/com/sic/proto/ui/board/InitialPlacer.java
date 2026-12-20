package com.sic.proto.ui.board;

import androidx.annotation.NonNull;

import com.sic.proto.data.model.IntRect;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Greedy initial layout: puts unplaced parts on the first free grid position (row by row, from the
 * top-left), trying rotation 0° then 90°, inside the board and without overlapping parts that are
 * already placed or placed earlier in the same run. Larger parts go first for a denser layout.
 * Pure Java. This is not the optimiser (simulated annealing comes in TASK-005).
 */
public final class InitialPlacer {

    /** A part waiting to be placed. */
    public static final class Request {
        public final long id;
        @NonNull
        public final PartShape shape;

        public Request(long id, @NonNull PartShape shape) {
            this.id = id;
            this.shape = shape;
        }
    }

    /** Where a part was put. */
    public static final class Placement {
        public final long id;
        public final int xUnits;
        public final int yUnits;
        public final int rotationDeg;

        Placement(long id, int xUnits, int yUnits, int rotationDeg) {
            this.id = id;
            this.xUnits = xUnits;
            this.yUnits = yUnits;
            this.rotationDeg = rotationDeg;
        }
    }

    /** Placements found, plus ids that did not fit anywhere. */
    public static final class Result {
        @NonNull
        public final List<Placement> placements;
        @NonNull
        public final List<Long> notPlaced;

        Result(@NonNull List<Placement> placements, @NonNull List<Long> notPlaced) {
            this.placements = Collections.unmodifiableList(placements);
            this.notPlaced = Collections.unmodifiableList(notPlaced);
        }
    }

    private static final int[] ROTATIONS = {0, 90};

    private final int boardW;
    private final int boardH;
    private final int gridStep;
    private final int clearance;

    /**
     * @param clearanceUnits minimal gap kept between bodies (e.g. one grid step)
     */
    public InitialPlacer(int boardWidthUnits, int boardHeightUnits, int gridStepUnits,
            int clearanceUnits) {
        if (gridStepUnits <= 0) {
            throw new IllegalArgumentException("Grid step must be positive");
        }
        this.boardW = boardWidthUnits;
        this.boardH = boardHeightUnits;
        this.gridStep = gridStepUnits;
        this.clearance = Math.max(0, clearanceUnits);
    }

    @NonNull
    public Result place(@NonNull List<IntRect> occupied, @NonNull List<Request> requests) {
        List<IntRect> taken = new ArrayList<>(occupied);
        List<Request> order = new ArrayList<>(requests);
        Map<Long, Integer> area = new HashMap<>();
        for (Request r : order) {
            IntRect b = r.shape.bounds(0, 0, 0);
            area.put(r.id, b.widthUnits() * b.heightUnits());
        }
        // Stable: equal areas keep the caller's order.
        Collections.sort(order, (a, b) -> Integer.compare(area.get(b.id), area.get(a.id)));

        List<Placement> placements = new ArrayList<>();
        List<Long> notPlaced = new ArrayList<>();
        for (Request r : order) {
            Placement p = findSpot(r, taken);
            if (p == null) {
                notPlaced.add(r.id);
            } else {
                placements.add(p);
                taken.add(r.shape.bounds(p.xUnits, p.yUnits, p.rotationDeg));
            }
        }
        return new Result(placements, notPlaced);
    }

    private Placement findSpot(@NonNull Request r, @NonNull List<IntRect> taken) {
        for (int rotation : ROTATIONS) {
            IntRect origin = r.shape.bounds(0, 0, rotation);
            if (origin.widthUnits() > boardW || origin.heightUnits() > boardH) {
                continue;
            }
            // Smallest grid-aligned x / y that keep the body inside the board.
            int x0 = ceilToGrid(-origin.leftUnits);
            int y0 = ceilToGrid(-origin.topUnits);
            for (int y = y0; y + origin.bottomUnits <= boardH; y += gridStep) {
                for (int x = x0; x + origin.rightUnits <= boardW; x += gridStep) {
                    if (!r.shape.fitsBoard(x, y, rotation, boardW, boardH)) {
                        continue;
                    }
                    IntRect b = r.shape.bounds(x, y, rotation);
                    IntRect padded = new IntRect(b.leftUnits - clearance, b.topUnits - clearance,
                            b.rightUnits + clearance, b.bottomUnits + clearance);
                    if (isFree(padded, taken)) {
                        return new Placement(r.id, x, y, rotation);
                    }
                }
            }
        }
        return null;
    }

    private int ceilToGrid(int v) {
        if (v <= 0) {
            return -((-v) / gridStep) * gridStep;
        }
        return ((v + gridStep - 1) / gridStep) * gridStep;
    }

    private static boolean isFree(@NonNull IntRect candidate, @NonNull List<IntRect> taken) {
        for (IntRect t : taken) {
            if (PartShape.overlaps(candidate, t)) {
                return false;
            }
        }
        return true;
    }
}
