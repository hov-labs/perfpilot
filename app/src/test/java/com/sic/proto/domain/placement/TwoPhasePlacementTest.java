package com.sic.proto.domain.placement;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.sic.proto.data.model.BoardGeometry;
import com.sic.proto.data.model.ComponentCategory;
import com.sic.proto.data.model.ComponentWithPins;
import com.sic.proto.data.model.IntPoint;
import com.sic.proto.data.model.IntRect;
import com.sic.proto.data.entity.PinInstanceEntity;
import com.sic.proto.data.model.ProjectWithDetails;
import com.sic.proto.domain.ai.LayoutPlan;
import com.sic.proto.domain.ai.LocalAestheticAnalyzer;
import com.sic.proto.domain.ai.TestCircuits;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Phase 1 (anchors) + phase 2 (annealing around them) and the safe fallback (TASK-012). */
public class TwoPhasePlacementTest {

    private static final int STEP = 254;

    @Test
    public void ledChaserKeepsItsAnchorsAndPacksTheRestAround() {
        ProjectWithDetails d = TestCircuits.ledChaser(true);
        LayoutPlan plan = LocalAestheticAnalyzer.analyze(d, "en");
        assertFalse(plan.anchors.isEmpty());
        PlacementProblem problem = PlacementProblem.from(d);
        AnchorPlacer.AnchorPlacementResult anchors = AnchorPlacer.place(problem, plan.anchors);
        List<String> expected = new ArrayList<>(Arrays.asList("LED1", "LED2", "LED3", "LED4",
                "LED5", "LED6", "J1"));
        assertEquals(expected, anchors.anchoredDesignators);

        PlacementConfig config = plan.configBuilder().seed(12L).timeBudgetMs(1200L).build();
        PlacementResult result = new SimulatedAnnealingPlacer().placeWithAnchors(d, config,
                plan.anchors, null);
        System.out.printf(Locale.US, "[TWO-PHASE] LED chaser: %s, anchors=%s, %d ms%n",
                result.finalMetrics, result.anchoredDesignators, result.elapsedMs);

        assertTrue(result.feasible);
        assertFalse(result.cancelled);
        assertFalse(result.anchorsFallback);
        assertEquals(0, result.finalMetrics.overlapCount);
        assertEquals(expected, result.anchoredDesignators);
        // Anchors stay exactly where phase 1 put them.
        for (ComponentPose a : anchors.anchoredPoses.values()) {
            assertEquals(a, result.findPose(a.componentId));
        }
        // Everything else is on the grid inside the board.
        for (ComponentWithPins cwp : d.getComponents()) {
            ComponentPose pose = result.findPose(cwp.component.id);
            assertNotNull(pose);
            assertEquals(0, pose.xUnits % STEP);
            assertEquals(0, pose.yUnits % STEP);
            assertTrue(cwp.component.designator + " inside", BoardGeometry.isRectInsideBoard(
                    bounds(cwp, pose), d.project.boardWidthUnits, d.project.boardHeightUnits));
        }
        // The LED bar really is one line at the top, in order.
        int y = result.findPose(id(d, "LED1")).yUnits;
        int prevX = Integer.MIN_VALUE;
        for (int i = 1; i <= 6; i++) {
            ComponentPose led = result.findPose(id(d, "LED" + i));
            assertEquals(y, led.yUnits);
            assertTrue(led.xUnits > prevX);
            prevX = led.xUnits;
        }
        assertTrue("LED bar at the top", y <= 4 * STEP);
        // The anchors were fixed only inside the run: the Room entities keep their flags.
        for (ComponentWithPins cwp : d.getComponents()) {
            assertFalse(cwp.component.designator, cwp.component.isLocked);
        }
    }

    @Test
    public void userLocksStayAndNoAnchorsMeansPlainRun() {
        ProjectWithDetails d = TestCircuits.ne555Blinker();
        LayoutPlan plan = LocalAestheticAnalyzer.analyze(d, "ru");
        PlacementConfig config = plan.configBuilder().seed(5L).timeBudgetMs(600L).build();
        // The only connector is locked by the user: no anchors at all → the plain annealer.
        assertTrue(plan.anchors.isEmpty());
        PlacementResult r = new SimulatedAnnealingPlacer().placeWithAnchors(d, config,
                plan.anchors, null);
        assertTrue(r.feasible);
        assertTrue(r.anchoredDesignators.isEmpty());
        assertEquals(new ComponentPose(id(d, "J1"), 508, 2540, 90), r.findPose(id(d, "J1")));

        // Anchoring the locked terminal is refused; U1 still goes to the centre.
        PlacementResult r2 = new SimulatedAnnealingPlacer().placeWithAnchors(d, config,
                Arrays.asList(new AnchorSpec(Collections.singletonList("J1"),
                                AnchorSpec.AnchorZone.TOP_EDGE),
                        new AnchorSpec(Collections.singletonList("U1"),
                                AnchorSpec.AnchorZone.CENTER)), null);
        assertTrue(r2.feasible);
        assertEquals(Collections.singletonList("U1"), r2.anchoredDesignators);
        assertEquals(new ComponentPose(id(d, "J1"), 508, 2540, 90), r2.findPose(id(d, "J1")));
    }

    @Test
    public void tooTightAroundTheAnchorsFallsBackToAPlainRun() {
        // A 6 × 6 block and a 3 × 9 bar fit side by side on an 11 × 10 step board, but once the
        // block is pinned in the centre no strip is left wide enough for the bar.
        PlacementProblem p = new PlacementProblem(11 * STEP, 10 * STEP, STEP, Arrays.asList(
                part(1, "A", 6, 6, 5, 5), part(2, "B", 3, 9, 0, 8)),
                Collections.<PlacementProblem.NetSpec>emptyList());
        PlacementConfig config = PlacementConfig.builder().seed(3L).timeBudgetMs(500L).build();
        PlacementResult plain = new SimulatedAnnealingPlacer().place(p, config, null);
        assertTrue("plain run fits", plain.feasible);

        List<AnchorSpec> centre = Collections.singletonList(new AnchorSpec(
                Collections.singletonList("A"), AnchorSpec.AnchorZone.CENTER));
        assertFalse(AnchorPlacer.place(p, centre).isEmpty());
        PlacementResult r = new SimulatedAnnealingPlacer().placeWithAnchors(p, config, centre,
                null);
        assertTrue("never fails", r.feasible);
        assertTrue(r.anchorsFallback);
        assertTrue(r.anchoredDesignators.isEmpty());
        assertEquals(0, r.finalMetrics.overlapCount);
    }

    @Test
    public void cancelledBeforeStartStaysCancelled() {
        ProjectWithDetails d = TestCircuits.ledChaser(false);
        LayoutPlan plan = LocalAestheticAnalyzer.analyze(d, "en");
        PlacementResult r = new SimulatedAnnealingPlacer().placeWithAnchors(d,
                plan.toConfig(), plan.anchors, new java.util.concurrent.atomic.AtomicBoolean(true));
        assertTrue(r.cancelled);
        assertFalse(r.anchorsFallback);
    }

    /** Body {@code w × h} steps with corner pins {@code dx × dy} steps apart. */
    private static PlacementProblem.ComponentSpec part(long id, String designator, int w, int h,
            int dx, int dy) {
        return new PlacementProblem.ComponentSpec(id, designator, ComponentCategory.OTHER,
                w * STEP, h * STEP, Arrays.asList(new IntPoint(0, 0),
                new IntPoint(dx * STEP, dy * STEP)), 0, 0, 0, false, false);
    }

    private static long id(ProjectWithDetails d, String designator) {
        for (ComponentWithPins cwp : d.getComponents()) {
            if (cwp.component.designator.equals(designator)) {
                return cwp.component.id;
            }
        }
        throw new AssertionError(designator);
    }

    private static IntRect bounds(ComponentWithPins cwp, ComponentPose pose) {
        List<IntPoint> pins = new ArrayList<>();
        for (PinInstanceEntity p : cwp.getPins()) {
            pins.add(new IntPoint(p.dxUnits, p.dyUnits));
        }
        return BoardGeometry.getComponentBounds(pose.xUnits, pose.yUnits,
                cwp.component.widthUnits, cwp.component.heightUnits, pose.rotationDeg, pins);
    }
}
