package com.sic.proto.ui.board;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.sic.proto.data.model.IntRect;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class InitialPlacerTest {

    private static final int STEP = 254;

    /** Axial resistor: pins 0 and 4 steps apart, body 4 × 1 steps. */
    private static PartShape resistor() {
        return new PartShape(4 * STEP, STEP, new int[] {0, 4 * STEP}, new int[] {0, 0});
    }

    /** DIP-8: 4 pins per row, rows 3 steps apart. */
    private static PartShape dip8() {
        int[] dx = {0, 0, 0, 0, 3 * STEP, 3 * STEP, 3 * STEP, 3 * STEP};
        int[] dy = {0, STEP, 2 * STEP, 3 * STEP, 3 * STEP, 2 * STEP, STEP, 0};
        return new PartShape(4 * STEP, 4 * STEP, dx, dy);
    }

    @Test
    public void placesAllPartsInsideBoardWithoutOverlap() {
        int w = 7000;
        int h = 9000;
        List<InitialPlacer.Request> requests = new ArrayList<>();
        List<PartShape> shapes = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            PartShape s = i % 3 == 0 ? dip8() : resistor();
            shapes.add(s);
            requests.add(new InitialPlacer.Request(i, s));
        }
        InitialPlacer.Result r = new InitialPlacer(w, h, STEP, STEP)
                .place(Collections.emptyList(), requests);

        assertTrue(r.notPlaced.isEmpty());
        assertEquals(10, r.placements.size());
        List<IntRect> rects = new ArrayList<>();
        for (InitialPlacer.Placement p : r.placements) {
            PartShape s = shapes.get((int) p.id);
            assertTrue(s.fitsBoard(p.xUnits, p.yUnits, p.rotationDeg, w, h));
            assertEquals(0, p.xUnits % STEP);
            assertEquals(0, p.yUnits % STEP);
            IntRect b = s.bounds(p.xUnits, p.yUnits, p.rotationDeg);
            for (IntRect other : rects) {
                assertFalse("overlap " + b + " / " + other, PartShape.overlaps(b, other));
            }
            rects.add(b);
        }
    }

    @Test
    public void avoidsAlreadyPlacedParts() {
        IntRect occupied = new IntRect(0, 0, 5000, 2000);
        InitialPlacer.Result r = new InitialPlacer(7000, 9000, STEP, 0).place(
                Collections.singletonList(occupied),
                Collections.singletonList(new InitialPlacer.Request(1, resistor())));
        assertEquals(1, r.placements.size());
        InitialPlacer.Placement p = r.placements.get(0);
        assertFalse(PartShape.overlaps(occupied, resistor().bounds(p.xUnits, p.yUnits, p.rotationDeg)));
    }

    @Test
    public void rotatesWhenOnlyRotatedFits() {
        // Board 1.5 steps wide, very tall: a 4-step resistor only fits vertically.
        int w = 2540;
        int h = 2540 * 4;
        PartShape s = new PartShape(4 * STEP, STEP / 2, new int[] {0, 4 * STEP}, new int[] {0, 0});
        InitialPlacer.Result r = new InitialPlacer(w, h, STEP, 0).place(
                Collections.emptyList(), Collections.singletonList(new InitialPlacer.Request(1, s)));
        // 4 steps = 1016 < 2540, so it fits unrotated; use a longer part to force rotation.
        assertEquals(0, r.placements.get(0).rotationDeg);

        PartShape longPart = new PartShape(12 * STEP, STEP / 2,
                new int[] {0, 12 * STEP}, new int[] {0, 0});
        r = new InitialPlacer(w, h, STEP, 0).place(Collections.emptyList(),
                Collections.singletonList(new InitialPlacer.Request(2, longPart)));
        assertEquals(1, r.placements.size());
        assertEquals(90, r.placements.get(0).rotationDeg);
        InitialPlacer.Placement p = r.placements.get(0);
        assertTrue(longPart.fitsBoard(p.xUnits, p.yUnits, 90, w, h));
    }

    @Test
    public void reportsPartsThatDoNotFit() {
        InitialPlacer.Result r = new InitialPlacer(2540, 2540, STEP, STEP).place(
                Collections.emptyList(), java.util.Arrays.asList(
                        new InitialPlacer.Request(1, dip8()),
                        new InitialPlacer.Request(2, dip8()),
                        new InitialPlacer.Request(3, dip8()),
                        new InitialPlacer.Request(4, dip8()),
                        new InitialPlacer.Request(5, dip8())));
        assertFalse(r.notPlaced.isEmpty());
        assertEquals(5, r.placements.size() + r.notPlaced.size());
    }

    @Test
    public void clampMovesPartBackInsideByWholeSteps() {
        PartShape s = resistor();
        int[] xy = s.clampToBoard(-3 * STEP, 9000, 0, 7000, 9000, STEP);
        assertTrue(xy != null);
        assertEquals(0, xy[0] % STEP);
        assertTrue(s.fitsBoard(xy[0], xy[1], 0, 7000, 9000));
        // A part longer than the board cannot be clamped.
        PartShape huge = new PartShape(40 * STEP, STEP, new int[] {0, 40 * STEP}, new int[] {0, 0});
        assertEquals(null, huge.clampToBoard(0, 0, 0, 7000, 9000, STEP));
    }
}
