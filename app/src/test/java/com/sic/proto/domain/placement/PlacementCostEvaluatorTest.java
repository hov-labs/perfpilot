package com.sic.proto.domain.placement;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.sic.proto.data.model.ComponentCategory;
import com.sic.proto.data.model.IntPoint;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Unit tests for {@link PlacementCostEvaluator}: segment intersections, Manhattan MST wire length,
 * overlaps, tight clearances, unlocked connector edge distances, and weighted ADR-004 cost.
 */
public class PlacementCostEvaluatorTest {

    @Test
    public void segmentsStrictlyIntersect_handlesCrossingsEndpointsAndCollinearity() {
        // Proper X-crossing
        assertTrue(PlacementCostEvaluator.segmentsStrictlyIntersect(
                0, 0, 1000, 1000,
                0, 1000, 1000, 0));

        // Orthogonal cross
        assertTrue(PlacementCostEvaluator.segmentsStrictlyIntersect(
                0, 500, 1000, 500,
                500, 0, 500, 1000));

        // Shared endpoint (L-shape) -> NOT a strict crossing
        assertFalse(PlacementCostEvaluator.segmentsStrictlyIntersect(
                0, 0, 1000, 0,
                1000, 0, 1000, 1000));

        // Shared endpoint (V-shape) -> NOT a strict crossing
        assertFalse(PlacementCostEvaluator.segmentsStrictlyIntersect(
                0, 0, 1000, 1000,
                0, 0, 1000, 0));

        // Parallel disjoint segments
        assertFalse(PlacementCostEvaluator.segmentsStrictlyIntersect(
                0, 0, 1000, 0,
                0, 254, 1000, 254));

        // Collinear touching only at endpoint -> NOT a strict crossing
        assertFalse(PlacementCostEvaluator.segmentsStrictlyIntersect(
                0, 0, 500, 0,
                500, 0, 1000, 0));

        // Collinear overlapping interiors -> strict crossing
        assertTrue(PlacementCostEvaluator.segmentsStrictlyIntersect(
                0, 0, 1000, 0,
                254, 0, 762, 0));

        // T-touching endpoint on segment interior -> NOT a strict open-interior crossing
        assertFalse(PlacementCostEvaluator.segmentsStrictlyIntersect(
                0, 0, 1000, 0,
                500, 0, 500, 500));

        // Non-intersecting skew segments
        assertFalse(PlacementCostEvaluator.segmentsStrictlyIntersect(
                0, 0, 500, 0,
                600, -100, 600, 100));
    }

    @Test
    public void evaluate_computesExactManhattanMstLengthAndDifferentNetCrossings() {
        // 4 single-pin dummy pads arranged at corners of a 1000 x 1000 square (10 mm x 10 mm)
        List<IntPoint> singlePin = Collections.singletonList(new IntPoint(0, 0));
        PlacementProblem.ComponentSpec c0 = new PlacementProblem.ComponentSpec(
                1L, "P1", ComponentCategory.OTHER, 100, 100, singlePin, 1000, 1000, 0, false, true);
        PlacementProblem.ComponentSpec c1 = new PlacementProblem.ComponentSpec(
                2L, "P2", ComponentCategory.OTHER, 100, 100, singlePin, 2000, 2000, 0, false, true);
        PlacementProblem.ComponentSpec c2 = new PlacementProblem.ComponentSpec(
                3L, "P3", ComponentCategory.OTHER, 100, 100, singlePin, 1000, 2000, 0, false, true);
        PlacementProblem.ComponentSpec c3 = new PlacementProblem.ComponentSpec(
                4L, "P4", ComponentCategory.OTHER, 100, 100, singlePin, 2000, 1000, 0, false, true);

        // Net 1 connects diagonal (1000,1000) <-> (2000,2000): Manhattan = 2000 units = 20.0 mm
        // Net 2 connects diagonal (1000,2000) <-> (2000,1000): Manhattan = 2000 units = 20.0 mm
        // Their segments cross strictly in the middle -> estimatedJumpers = 1.
        PlacementProblem.NetSpec net1 = new PlacementProblem.NetSpec(
                10L, "N1", Arrays.asList(
                        new PlacementProblem.PinRef(0, 0),
                        new PlacementProblem.PinRef(1, 0)));
        PlacementProblem.NetSpec net2 = new PlacementProblem.NetSpec(
                20L, "N2", Arrays.asList(
                        new PlacementProblem.PinRef(2, 0),
                        new PlacementProblem.PinRef(3, 0)));

        PlacementProblem problem = new PlacementProblem(
                5000, 5000, 254,
                Arrays.asList(c0, c1, c2, c3),
                Arrays.asList(net1, net2));

        List<ComponentPose> poses = Arrays.asList(
                new ComponentPose(1L, 1000, 1000, 0),
                new ComponentPose(2L, 2000, 2000, 0),
                new ComponentPose(3L, 1000, 2000, 0),
                new ComponentPose(4L, 2000, 1000, 0));

        PlacementConfig config = PlacementConfig.defaults();
        PlacementMetrics m = PlacementCostEvaluator.evaluate(problem, poses, config);

        assertEquals(40.0, m.totalWireLengthMm, 1e-6);
        assertEquals(1, m.estimatedJumpers);
        assertEquals(0, m.overlapCount);
        assertEquals(0, m.tightClearancePairs);
        assertEquals(0.0, m.connectorEdgeDistanceMm, 1e-6);
        // ADR-004: 1.0 * 40.0 + 25.0 * 1 = 65.0
        assertEquals(65.0, m.totalCost, 1e-6);
    }

    @Test
    public void evaluate_mstSelectsShortestTreeForThreePinNet() {
        List<IntPoint> singlePin = Collections.singletonList(new IntPoint(0, 0));
        // Points at (1000, 1000), (1500, 1000), (1500, 2000) -> MST edges: 500 + 1000 = 1500 = 15.0 mm
        PlacementProblem.ComponentSpec c0 = new PlacementProblem.ComponentSpec(
                1L, "A", ComponentCategory.OTHER, 100, 100, singlePin, 1000, 1000, 0, false, true);
        PlacementProblem.ComponentSpec c1 = new PlacementProblem.ComponentSpec(
                2L, "B", ComponentCategory.OTHER, 100, 100, singlePin, 1500, 1000, 0, false, true);
        PlacementProblem.ComponentSpec c2 = new PlacementProblem.ComponentSpec(
                3L, "C", ComponentCategory.OTHER, 100, 100, singlePin, 1500, 2000, 0, false, true);

        PlacementProblem.NetSpec net = new PlacementProblem.NetSpec(
                1L, "NET", Arrays.asList(
                        new PlacementProblem.PinRef(0, 0),
                        new PlacementProblem.PinRef(1, 0),
                        new PlacementProblem.PinRef(2, 0)));

        PlacementProblem problem = new PlacementProblem(
                5000, 5000, 254, Arrays.asList(c0, c1, c2), Collections.singletonList(net));

        List<ComponentPose> poses = Arrays.asList(
                new ComponentPose(1L, 1000, 1000, 0),
                new ComponentPose(2L, 1500, 1000, 0),
                new ComponentPose(3L, 1500, 2000, 0));

        PlacementMetrics m = PlacementCostEvaluator.evaluate(problem, poses, PlacementConfig.defaults());
        assertEquals(15.0, m.totalWireLengthMm, 1e-6);
        assertEquals(0, m.estimatedJumpers);
    }

    @Test
    public void evaluate_countsTightClearanceOverlapsAndUnlockedConnectorEdgeDistance() {
        List<IntPoint> resPins = Arrays.asList(new IntPoint(0, 0), new IntPoint(1016, 0));
        List<IntPoint> connPins = Arrays.asList(new IntPoint(0, 0), new IntPoint(254, 0));

        // R1 at (1016, 1016): rect [1016..2032] x [889..1143]
        // R2 at (1016, 1270): rect [1016..2032] x [1143..1397] -> touching edge gap = 0 < 254 -> 1 tight pair, 0 overlap
        // J1 (unlocked CONNECTOR) at (2540, 2540): rect [2413..2921] x [2413..2667] on 7000 x 9000 board
        //    distances to edges: left=2413, top=2413, right=4079, bottom=6333 -> min = 2413 units = 24.13 mm
        // J2 (LOCKED CONNECTOR) at (3556, 4572): excluded from connectorEdgeDistanceMm because locked+placed
        PlacementProblem.ComponentSpec r1 = new PlacementProblem.ComponentSpec(
                1L, "R1", ComponentCategory.RESISTOR, 1016, 254, resPins, 1016, 1016, 0, false, true);
        PlacementProblem.ComponentSpec r2 = new PlacementProblem.ComponentSpec(
                2L, "R2", ComponentCategory.RESISTOR, 1016, 254, resPins, 1016, 1270, 0, false, true);
        PlacementProblem.ComponentSpec j1 = new PlacementProblem.ComponentSpec(
                3L, "J1", ComponentCategory.CONNECTOR, 508, 254, connPins, 2540, 2540, 0, false, true);
        PlacementProblem.ComponentSpec j2 = new PlacementProblem.ComponentSpec(
                4L, "J2", ComponentCategory.CONNECTOR, 508, 254, connPins, 3556, 4572, 0, true, true);

        PlacementProblem problem = new PlacementProblem(
                7000, 9000, 254,
                Arrays.asList(r1, r2, j1, j2),
                Collections.emptyList());

        List<ComponentPose> poses = Arrays.asList(
                new ComponentPose(1L, 1016, 1016, 0),
                new ComponentPose(2L, 1016, 1270, 0),
                new ComponentPose(3L, 2540, 2540, 0),
                new ComponentPose(4L, 3556, 4572, 0));

        PlacementConfig config = PlacementConfig.defaults();
        PlacementMetrics m = PlacementCostEvaluator.evaluate(problem, poses, config);

        assertEquals(0, m.overlapCount);
        assertEquals(1, m.tightClearancePairs);
        assertEquals(24.13, m.connectorEdgeDistanceMm, 1e-6);
        // ADR-004: 10.0 * 1 + 2.0 * 24.13 = 58.26
        assertEquals(58.26, m.totalCost, 1e-6);

        // Move R2 down by 254 (to y = 1524): gap becomes 254 >= minClearanceUnits -> 0 tight pairs
        List<ComponentPose> spacedPoses = Arrays.asList(
                new ComponentPose(1L, 1016, 1016, 0),
                new ComponentPose(2L, 1016, 1524, 0),
                new ComponentPose(3L, 2540, 2540, 0),
                new ComponentPose(4L, 3556, 4572, 0));
        PlacementMetrics spaced = PlacementCostEvaluator.evaluate(problem, spacedPoses, config);
        assertEquals(0, spaced.overlapCount);
        assertEquals(0, spaced.tightClearancePairs);

        // Place R2 at (2032, 1016): shares pin hole (2032, 1016) with R1 pin 2 -> counted as overlap
        List<ComponentPose> sharedPinPoses = Arrays.asList(
                new ComponentPose(1L, 1016, 1016, 0),
                new ComponentPose(2L, 2032, 1016, 0),
                new ComponentPose(3L, 2540, 2540, 0),
                new ComponentPose(4L, 3556, 4572, 0));
        PlacementMetrics sharedPin = PlacementCostEvaluator.evaluate(problem, sharedPinPoses, config);
        assertEquals(1, sharedPin.overlapCount);
    }
}
