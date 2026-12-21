package com.sic.proto.domain.placement;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.sic.proto.data.model.BoardType;
import com.sic.proto.data.model.IntRect;
import com.sic.proto.data.model.ProjectWithDetails;
import com.sic.proto.data.seed.BuiltInTemplates;
import com.sic.proto.domain.ai.TestCircuits;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** Phase 1 of the two-phase AI layout: rows, edges, centre, user locks, overflow. */
public class AnchorPlacerTest {

    private static final int STEP = 254;

    private static TestCircuits.Builder board(int w, int h) {
        return new TestCircuits.Builder("anchors", BoardType.BROWN_PERFBOARD, w, h);
    }

    private static TestCircuits.Builder leds(TestCircuits.Builder b, int count) {
        for (int i = 1; i <= count; i++) {
            b.part("LED" + i, "Red", BuiltInTemplates.CODE_LED_5MM_100MIL);
        }
        return b;
    }

    private static List<String> names(String prefix, int count) {
        List<String> out = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            out.add(prefix + i);
        }
        return out;
    }

    private static int index(PlacementProblem p, String designator) {
        for (int i = 0; i < p.components.size(); i++) {
            if (p.components.get(i).designator.equals(designator)) {
                return i;
            }
        }
        throw new AssertionError(designator);
    }

    private static IntRect bounds(PlacementProblem p, String designator, ComponentPose pose) {
        PlacementProblem.ComponentSpec c = p.components.get(index(p, designator));
        IntRect lb = c.localBoundsByRot[pose.rotationDeg / 90];
        return new IntRect(pose.xUnits + lb.leftUnits, pose.yUnits + lb.topUnits,
                pose.xUnits + lb.rightUnits, pose.yUnits + lb.bottomUnits);
    }

    private static ComponentPose pose(AnchorPlacer.AnchorPlacementResult r, PlacementProblem p,
            String designator) {
        return r.anchoredPoses.get(p.components.get(index(p, designator)).componentId);
    }

    /** Anchors are on the grid, inside the board and never overlap each other or fixed parts. */
    private static void assertSane(PlacementProblem p, AnchorPlacer.AnchorPlacementResult r) {
        List<int[]> placed = new ArrayList<>();
        for (int i = 0; i < p.components.size(); i++) {
            PlacementProblem.ComponentSpec c = p.components.get(i);
            ComponentPose pose = r.anchoredPoses.get(c.componentId);
            if (pose != null) {
                assertFalse("fixed parts are never anchored", c.isFixedOnBoard());
                assertEquals(0, pose.xUnits % STEP);
                assertEquals(0, pose.yUnits % STEP);
                assertTrue(c.designator + " inside", c.fitsInBoard(pose.xUnits, pose.yUnits,
                        pose.rotationDeg / 90, p.boardWidthUnits, p.boardHeightUnits));
                placed.add(new int[]{i, pose.xUnits, pose.yUnits, pose.rotationDeg / 90});
            } else if (c.isFixedOnBoard()) {
                placed.add(new int[]{i, c.initialXUnits, c.initialYUnits,
                        c.initialRotationDeg / 90});
            }
        }
        for (int a = 0; a < placed.size(); a++) {
            for (int b = a + 1; b < placed.size(); b++) {
                int[] x = placed.get(a);
                int[] y = placed.get(b);
                assertFalse(p.components.get(x[0]).designator + " vs "
                                + p.components.get(y[0]).designator,
                        PlacementCostEvaluator.componentsCollide(p.components.get(x[0]), x[1],
                                x[2], x[3], p.components.get(y[0]), y[1], y[2], y[3]));
            }
        }
    }

    @Test
    public void topRowLinesUpFourLedsInOrder() {
        PlacementProblem p = PlacementProblem.from(leds(board(7000, 9000), 4).build());
        AnchorPlacer.AnchorPlacementResult r = AnchorPlacer.place(p, Collections.singletonList(
                new AnchorSpec(names("LED", 4), AnchorSpec.AnchorZone.TOP_ROW)));
        assertEquals(names("LED", 4), r.anchoredDesignators);
        assertTrue(r.skippedDesignators.isEmpty());
        assertSane(p, r);

        int y = pose(r, p, "LED1").yUnits;
        IntRect prev = null;
        int left = Integer.MAX_VALUE;
        int right = Integer.MIN_VALUE;
        for (int i = 1; i <= 4; i++) {
            ComponentPose pose = pose(r, p, "LED" + i);
            assertEquals("one horizontal line", y, pose.yUnits);
            assertEquals(0, pose.rotationDeg);
            IntRect b = bounds(p, "LED" + i, pose);
            assertTrue("at least one step from the top edge", b.topUnits >= STEP);
            assertTrue("near the top edge", b.topUnits <= 3 * STEP);
            if (prev != null) {
                assertTrue("in order with a grid-step gap", b.leftUnits - prev.rightUnits >= STEP);
            }
            prev = b;
            left = Math.min(left, b.leftUnits);
            right = Math.max(right, b.rightUnits);
        }
        int centre = (left + right) / 2;
        assertTrue("centred: " + centre, Math.abs(centre - 3500) <= STEP);
    }

    @Test
    public void connectorGoesToTheMiddleOfTheBottomEdge() {
        PlacementProblem p = PlacementProblem.from(board(7000, 9000)
                .part("J1", "PWR", BuiltInTemplates.CODE_CONN_TERMINAL_2P_508).build());
        AnchorPlacer.AnchorPlacementResult r = AnchorPlacer.place(p, Collections.singletonList(
                new AnchorSpec(Collections.singletonList("J1"),
                        AnchorSpec.AnchorZone.BOTTOM_EDGE)));
        assertSane(p, r);
        ComponentPose j1 = pose(r, p, "J1");
        assertNotNull(j1);
        IntRect b = bounds(p, "J1", j1);
        assertTrue("at the bottom: " + b, 9000 - b.bottomUnits <= 2 * STEP);
        assertTrue("along the edge", b.widthUnits() >= b.heightUnits());
        assertTrue("middle: " + b, Math.abs((b.leftUnits + b.rightUnits) / 2 - 3500) <= STEP);

        // Left edge: laid along the edge (rotated) and at the middle height.
        AnchorPlacer.AnchorPlacementResult l = AnchorPlacer.place(p, Collections.singletonList(
                new AnchorSpec(Collections.singletonList("J1"), AnchorSpec.AnchorZone.LEFT_EDGE)));
        IntRect lb = bounds(p, "J1", pose(l, p, "J1"));
        assertTrue("at the left: " + lb, lb.leftUnits <= 2 * STEP);
        assertTrue("along the edge", lb.heightUnits() >= lb.widthUnits());
        assertTrue(Math.abs((lb.topUnits + lb.bottomUnits) / 2 - 4500) <= STEP);
    }

    @Test
    public void columnsAndCentreWork() {
        PlacementProblem p = PlacementProblem.from(leds(board(7000, 9000), 3)
                .part("U1", "NE555", BuiltInTemplates.CODE_IC_DIP_8).build());
        AnchorPlacer.AnchorPlacementResult r = AnchorPlacer.place(p, Arrays.asList(
                new AnchorSpec(names("LED", 3), AnchorSpec.AnchorZone.RIGHT_COLUMN),
                new AnchorSpec(Collections.singletonList("u1"), AnchorSpec.AnchorZone.CENTER)));
        assertSane(p, r);
        int x = pose(r, p, "LED1").xUnits;
        int prevY = Integer.MIN_VALUE;
        for (int i = 1; i <= 3; i++) {
            ComponentPose led = pose(r, p, "LED" + i);
            assertEquals("one vertical line", x, led.xUnits);
            assertTrue("top to bottom", led.yUnits > prevY);
            prevY = led.yUnits;
            assertTrue("right edge", 7000 - bounds(p, "LED" + i, led).rightUnits <= 3 * STEP);
        }
        IntRect u1 = bounds(p, "U1", pose(r, p, "U1"));
        assertTrue("centre: " + u1, Math.abs((u1.leftUnits + u1.rightUnits) / 2 - 3500) <= STEP
                && Math.abs((u1.topUnits + u1.bottomUnits) / 2 - 4500) <= STEP);
    }

    @Test
    public void userLockedPartsNeverMoveAndAreAvoided() {
        // LED2 is locked by the user at the bottom; J1 is locked in the middle of the top edge,
        // right where the centred row would go.
        ProjectWithDetails d = leds(board(7000, 9000), 4)
                .locked("J1", "PWR", BuiltInTemplates.CODE_CONN_PLS_2, 3302, 508, 0)
                .build();
        d.getComponents().get(1).component.isLocked = true;
        d.getComponents().get(1).component.isPlaced = true;
        d.getComponents().get(1).component.xUnits = 1016;
        d.getComponents().get(1).component.yUnits = 8128;
        PlacementProblem p = PlacementProblem.from(d);
        AnchorPlacer.AnchorPlacementResult r = AnchorPlacer.place(d, Arrays.asList(
                new AnchorSpec(names("LED", 4), AnchorSpec.AnchorZone.TOP_ROW),
                new AnchorSpec(Collections.singletonList("J1"),
                        AnchorSpec.AnchorZone.BOTTOM_EDGE)), STEP);
        assertSane(p, r);
        assertEquals(Arrays.asList("LED1", "LED3", "LED4"), r.anchoredDesignators);
        assertTrue(r.skippedDesignators.containsAll(Arrays.asList("LED2", "J1")));
        assertNull("user-locked LED2 untouched", pose(r, p, "LED2"));
        assertNull("user-locked J1 untouched", pose(r, p, "J1"));
        // The row still stays one line and keeps a grid step away from J1.
        int y = pose(r, p, "LED1").yUnits;
        assertEquals(y, pose(r, p, "LED3").yUnits);
        assertEquals(y, pose(r, p, "LED4").yUnits);
    }

    @Test
    public void overflowAndUnknownPartsAreSkippedSafely() {
        // 12 LEDs do not fit in one row on a 25.4 mm board: whole-line search fails, then the
        // parts that fit are kept and the rest are left to the annealer.
        PlacementProblem p = PlacementProblem.from(leds(board(2540, 4000), 12).build());
        AnchorPlacer.AnchorPlacementResult r = AnchorPlacer.place(p, Arrays.asList(
                new AnchorSpec(names("LED", 12), AnchorSpec.AnchorZone.TOP_ROW),
                new AnchorSpec(Arrays.asList("Q99", "LED1"), AnchorSpec.AnchorZone.CENTER)));
        assertSane(p, r);
        assertFalse(r.isEmpty());
        assertTrue(r.anchoredDesignators.size() < 12);
        assertTrue(r.skippedDesignators.contains("Q99"));
        assertTrue("LED1 is used once", r.skippedDesignators.contains("LED1")
                || r.anchoredDesignators.indexOf("LED1") == r.anchoredDesignators
                .lastIndexOf("LED1"));
        assertEquals(12 + 2, r.anchoredDesignators.size() + r.skippedDesignators.size());

        // Nothing to anchor.
        assertTrue(AnchorPlacer.place(p, Collections.<AnchorSpec>emptyList()).isEmpty());
        Map<Long, ComponentPose> none = AnchorPlacer.place(p, Collections.singletonList(
                new AnchorSpec(Collections.singletonList("X1"), AnchorSpec.AnchorZone.CENTER)))
                .anchoredPoses;
        assertTrue(none.isEmpty());
    }

    @Test
    public void anchorSpecParsesZonesAndCleansNames() {
        assertEquals(AnchorSpec.AnchorZone.TOP_ROW, AnchorSpec.AnchorZone.parse(" top-row "));
        assertEquals(AnchorSpec.AnchorZone.CENTER, AnchorSpec.AnchorZone.parse("center"));
        assertNull(AnchorSpec.AnchorZone.parse("MIDDLE"));
        assertNull(AnchorSpec.AnchorZone.parse(null));
        AnchorSpec a = new AnchorSpec(Arrays.asList(" LED1", "LED2", "", "LED1"),
                AnchorSpec.AnchorZone.TOP_ROW);
        assertEquals(Arrays.asList("LED1", "LED2"), a.designators);
        assertTrue(a.uniformRotation);
        assertEquals(a, new AnchorSpec(Arrays.asList("LED1", "LED2"),
                AnchorSpec.AnchorZone.TOP_ROW, true));
        try {
            new AnchorSpec(Collections.singletonList(" "), AnchorSpec.AnchorZone.CENTER);
            throw new AssertionError("empty anchor accepted");
        } catch (IllegalArgumentException expected) {
            // ok
        }
    }
}
