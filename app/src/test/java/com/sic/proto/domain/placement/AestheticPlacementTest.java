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

/**
 * ADR-010 neatness rules in the placement cost: each rule's penalty, unknown designators,
 * presets, backward compatibility with ADR-004, and the "running lights" benchmark where the
 * annealer really lines the LEDs up.
 */
public class AestheticPlacementTest {

    private static final int STEP = 254;
    private static final double EPS = 1e-9;

    // ------------------------------------------------------------------ helpers

    /** Two-pin part (pins 0 and 1 step apart), 2 × 1 steps. */
    private static PlacementProblem.ComponentSpec part(long id, String designator) {
        return new PlacementProblem.ComponentSpec(id, designator, ComponentCategory.RESISTOR,
                2 * STEP, STEP, Arrays.asList(new IntPoint(0, 0), new IntPoint(STEP, 0)),
                0, 0, 0, false, false);
    }

    private static PlacementProblem problem(String... designators) {
        List<PlacementProblem.ComponentSpec> specs = new ArrayList<>();
        for (int i = 0; i < designators.length; i++) {
            specs.add(part(i + 1, designators[i]));
        }
        return new PlacementProblem(7000, 9000, STEP, specs, Collections.emptyList());
    }

    /** Poses as {@code x, y, rot} triples in problem order. */
    private static List<ComponentPose> poses(int... xyr) {
        List<ComponentPose> out = new ArrayList<>();
        for (int i = 0; i < xyr.length / 3; i++) {
            out.add(new ComponentPose(i + 1, xyr[3 * i], xyr[3 * i + 1], xyr[3 * i + 2]));
        }
        return out;
    }

    private static double penalty(PlacementProblem p, List<ComponentPose> poses,
            AestheticRule... rules) {
        PlacementConfig config = PlacementConfig.builder()
                .weightAesthetics(1.0).aestheticRules(Arrays.asList(rules)).build();
        return PlacementCostEvaluator.aestheticPenalty(p, poses, config);
    }

    // ------------------------------------------------------------------ rules

    @Test
    public void alignRowPenalizesSpreadOrderSpacingRotationAndEdge() {
        PlacementProblem p = problem("A", "B", "C");
        AestheticRule row = AestheticRule.alignRow(AestheticRule.BoardEdge.ANY, "A", "B", "C");
        // Perfect: one line, A < B < C, even spacing, same rotation.
        assertEquals(0.0, penalty(p, poses(1016, 2032, 0, 2032, 2032, 0, 3048, 2032, 0), row),
                EPS);
        // One part 2 steps lower: |dy - mean| = 2/3·5.08 + 2·1/3·5.08 = 6.773 mm.
        assertEquals(2 * 5.08 * 2 / 3.0,
                penalty(p, poses(1016, 2032, 0, 2032, 2540, 0, 3048, 2032, 0), row), 1e-6);
        // Order matters: reversed row is penalized, the same row in rule order is not.
        assertTrue(penalty(p, poses(3048, 2032, 0, 2032, 2032, 0, 1016, 2032, 0), row) > 10.0);
        // Uneven spacing: steps 10.16 and 30.48 mm vs average 20.32 → 20.32 mm.
        assertEquals(20.32,
                penalty(p, poses(1016, 2032, 0, 2032, 2032, 0, 5080, 2032, 0), row), 1e-6);
        // Different rotation (180° keeps the line but flips the part).
        double flipped = penalty(p, poses(1016, 2032, 0, 2032, 2032, 0, 3048, 2032, 180), row);
        assertTrue(flipped >= PlacementCostEvaluator.ROTATION_MISMATCH_MM);
        // Edge TOP: the same perfect row costs more the further it is from the top.
        AestheticRule top = AestheticRule.alignRow(AestheticRule.BoardEdge.TOP, "A", "B", "C");
        double high = penalty(p, poses(1016, 508, 0, 2032, 508, 0, 3048, 508, 0), top);
        double low = penalty(p, poses(1016, 5080, 0, 2032, 5080, 0, 3048, 5080, 0), top);
        assertEquals(3 * (50.80 - 5.08), low - high, 1e-6);
    }

    @Test
    public void alignColumnIsTheVerticalRow() {
        PlacementProblem p = problem("A", "B", "C");
        AestheticRule col = AestheticRule.alignColumn(AestheticRule.BoardEdge.LEFT, "A", "B",
                "C");
        double near = penalty(p, poses(508, 1016, 0, 508, 2032, 0, 508, 3048, 0), col);
        double far = penalty(p, poses(2540, 1016, 0, 2540, 2032, 0, 2540, 3048, 0), col);
        assertEquals(3 * 20.32, far - near, 1e-6);
        assertTrue(penalty(p, poses(508, 3048, 0, 508, 2032, 0, 508, 1016, 0), col) > near);
    }

    @Test
    public void parallelGroupWantsOneOrientationOnOneLine() {
        PlacementProblem p = problem("R1", "R2", "R3");
        AestheticRule group = AestheticRule.parallelGroup("R1", "R2", "R3");
        assertEquals(0.0, penalty(p, poses(1016, 2032, 0, 2032, 2032, 180, 3048, 2032, 0),
                group), EPS);
        double turned = penalty(p, poses(1016, 2032, 0, 2032, 2032, 90, 3048, 2032, 0), group);
        assertTrue(turned >= PlacementCostEvaluator.ROTATION_MISMATCH_MM);
        // Stacked in a column is just as parallel (spread is measured on the tighter axis).
        assertEquals(0.0, penalty(p, poses(1016, 1016, 0, 1016, 2032, 0, 1016, 3048, 0),
                group), EPS);
        assertTrue(penalty(p, poses(1016, 1016, 0, 2032, 3048, 0, 4064, 2032, 0), group) > 10.0);
    }

    @Test
    public void edgePreferenceAndCenterZoneMeasureDistances() {
        PlacementProblem p = problem("J1");
        AestheticRule left = AestheticRule.edgePreference(AestheticRule.BoardEdge.LEFT, "J1");
        assertEquals(25.40, penalty(p, poses(3048, 2032, 0), left)
                - penalty(p, poses(508, 2032, 0), left), 1e-6);
        AestheticRule bottom = AestheticRule.edgePreference(AestheticRule.BoardEdge.BOTTOM, "J1");
        assertTrue(penalty(p, poses(508, 8636, 0), bottom) < penalty(p, poses(508, 508, 0),
                bottom));

        AestheticRule center = AestheticRule.centerZone("J1");
        assertEquals(0.0, penalty(p, poses(3302, 4318, 0), center), EPS);
        assertTrue(penalty(p, poses(254, 254, 0), center) > 20.0);
    }

    @Test
    public void keepNearCountsOnlyTheDistanceBeyondTheLimit() {
        PlacementProblem p = problem("U1", "C1", "C2");
        AestheticRule near = AestheticRule.keepNear("U1", 15.0, "C1", "C2");
        // C1 10.16 mm away (inside), C2 25.4 mm away → 10.4 mm over.
        assertEquals(10.4, penalty(p, poses(2540, 2540, 0, 3556, 2540, 0, 2540, 5080, 0), near),
                1e-6);
        assertEquals(0.0, penalty(p, poses(2540, 2540, 0, 3556, 2540, 0, 2540, 3556, 0), near),
                EPS);
    }

    @Test
    public void unknownDesignatorsAreIgnoredSafely() {
        PlacementProblem p = problem("LED1", "LED2");
        List<ComponentPose> ps = poses(1016, 2032, 0, 2032, 3048, 0);
        // Invented parts drop out; matching is case-insensitive.
        assertEquals(
                penalty(p, ps, AestheticRule.alignRow(AestheticRule.BoardEdge.ANY, "LED1",
                        "LED2")),
                penalty(p, ps, AestheticRule.alignRow(AestheticRule.BoardEdge.ANY, "led1",
                        "LED7", "LED2", "Q9")), EPS);
        // Rules left with nothing (or a missing anchor) cost nothing and never throw.
        assertEquals(0.0, penalty(p, ps,
                AestheticRule.alignRow(AestheticRule.BoardEdge.TOP, "X1", "X2"),
                AestheticRule.keepNear("U9", 5.0, "LED1"),
                AestheticRule.centerZone()), EPS);
        // A zero-weight rule is skipped.
        assertEquals(0.0, penalty(p, ps, AestheticRule.centerZone("LED1").withWeight(0.0)), EPS);
        // Rule weight scales the penalty.
        double one = penalty(p, ps, AestheticRule.edgePreference(AestheticRule.BoardEdge.TOP,
                "LED2"));
        double two = penalty(p, ps, AestheticRule.edgePreference(AestheticRule.BoardEdge.TOP,
                "LED2").withWeight(2.0));
        assertEquals(2 * one, two, 1e-9);
    }

    // ------------------------------------------------------------------ compatibility, presets

    @Test
    public void zeroAestheticWeightIsExactlyAdr004() {
        ProjectWithDetails d = TestCircuits.ledChaser(true);
        PlacementProblem p = PlacementProblem.from(d);
        List<AestheticRule> rules = LocalAestheticAnalyzer.analyze(d, "en").rules;
        assertFalse(rules.isEmpty());

        PlacementConfig adr004 = PlacementConfig.defaults();
        assertEquals(0.0, adr004.weightAesthetics, 0.0);
        assertTrue(adr004.aestheticRules.isEmpty());
        PlacementConfig rulesButZeroWeight = adr004.toBuilder().aestheticRules(rules).seed(7L)
                .timeBudgetMs(0L).maxIterationsPerRestart(1500).restarts(1).build();
        PlacementConfig plain = adr004.toBuilder().seed(7L).timeBudgetMs(0L)
                .maxIterationsPerRestart(1500).restarts(1).build();

        SimulatedAnnealingPlacer placer = new SimulatedAnnealingPlacer();
        PlacementResult a = placer.place(p, plain, null);
        PlacementResult b = placer.place(p, rulesButZeroWeight, null);
        assertEquals("same poses as ADR-004", a.poses, b.poses);
        assertEquals(a.finalMetrics.totalCost, b.finalMetrics.totalCost, 0.0);
        assertEquals(0.0, a.finalMetrics.aestheticPenalty, 0.0);
        assertTrue("penalty is still reported", b.finalMetrics.aestheticPenalty > 0.0);

        // BALANCED has the ADR-004 weights; without rules its cost equals the default cost.
        PlacementMetrics m0 = PlacementCostEvaluator.evaluate(p, a.poses, adr004);
        PlacementMetrics m1 = PlacementCostEvaluator.evaluate(p, a.poses,
                PlacementPreset.BALANCED.toConfig());
        assertEquals(m0, m1);
        assertEquals(m0, new PlacementMetrics(m0.totalWireLengthMm, m0.estimatedJumpers,
                m0.tightClearancePairs, m0.connectorEdgeDistanceMm, m0.overlapCount,
                m0.totalCost));
    }

    @Test
    public void presetsCarryTheirWeights() {
        PlacementConfig neat = PlacementPreset.NEAT_AESTHETIC.toConfig();
        assertEquals(3.0, neat.weightAesthetics, 0.0);
        assertEquals(22.0, neat.weightCrossings, 0.0);
        assertEquals(45.0, PlacementPreset.MIN_JUMPERS.toConfig().weightCrossings, 0.0);
        assertEquals(2.5, PlacementPreset.COMPACT.toConfig().weightWireLength, 0.0);
        PlacementConfig b = PlacementPreset.BALANCED.toConfig();
        assertEquals(PlacementConfig.DEFAULT_WEIGHT_CROSSINGS, b.weightCrossings, 0.0);
        assertEquals(PlacementConfig.DEFAULT_INITIAL_TEMP, b.initialTemp, 0.0);
        assertEquals(PlacementPreset.COMPACT, PlacementPreset.parse(" compact ",
                PlacementPreset.BALANCED));
        assertEquals(PlacementPreset.BALANCED, PlacementPreset.parse("FANCY",
                PlacementPreset.BALANCED));
        List<AestheticRule> rules = Collections.singletonList(AestheticRule.centerZone("U1"));
        assertEquals(rules, PlacementPreset.MIN_JUMPERS.toConfig(rules).aestheticRules);
        assertEquals(PlacementPreset.MIN_JUMPERS.toConfig(rules),
                PlacementPreset.MIN_JUMPERS.toConfig(rules).toBuilder().build());
    }

    // ------------------------------------------------------------------ annealer benchmarks

    @Test
    public void runningLightsBenchmark_ledsLineUpInOrder() {
        ProjectWithDetails d = TestCircuits.ledChaser(false);
        LayoutPlan plan = LocalAestheticAnalyzer.analyze(d, "ru");
        PlacementConfig config = plan.configBuilder().seed(42L).timeBudgetMs(1200L).build();

        PlacementResult result = new SimulatedAnnealingPlacer().place(d, config, null);
        PlacementResult baseline = new SimulatedAnnealingPlacer().place(d,
                PlacementConfig.builder().seed(42L).timeBudgetMs(1200L).build(), null);
        System.out.printf(Locale.US, "[AESTHETIC] LED chaser: %s in %d ms (baseline %s)%n",
                result.finalMetrics, result.elapsedMs, baseline.finalMetrics);

        assertTrue(result.feasible);
        assertEquals(0, result.finalMetrics.overlapCount);
        assertTrue("time " + result.elapsedMs, result.elapsedMs < 1500);
        assertAllInsideBoard(d, result);

        int minY = Integer.MAX_VALUE;
        int maxY = Integer.MIN_VALUE;
        int prevX = Integer.MIN_VALUE;
        for (int i = 1; i <= 6; i++) {
            IntRect r = bounds(d, result, "LED" + i);
            int cy = (r.topUnits + r.bottomUnits) / 2;
            int cx = (r.leftUnits + r.rightUnits) / 2;
            minY = Math.min(minY, cy);
            maxY = Math.max(maxY, cy);
            assertTrue("LED" + i + " right of LED" + (i - 1), cx > prevX);
            prevX = cx;
        }
        assertTrue("LEDs on one line: spread " + (maxY - minY), maxY - minY <= STEP);
        // Neatness must not cost the board its routability.
        assertTrue("jumpers " + result.finalMetrics.estimatedJumpers + " vs baseline "
                        + baseline.finalMetrics.estimatedJumpers,
                result.finalMetrics.estimatedJumpers
                        <= Math.max(3, baseline.finalMetrics.estimatedJumpers + 2));
    }

    @Test
    public void keepNearAndEdgeRulesMoveThePartsInTheAnnealer() {
        ProjectWithDetails d = TestCircuits.ledChaser(true);
        PlacementConfig config = PlacementPreset.NEAT_AESTHETIC.builder()
                .aestheticRules(Arrays.asList(
                        AestheticRule.keepNear("U1", 8.0, "C1"),
                        AestheticRule.edgePreference(AestheticRule.BoardEdge.LEFT, "J1"),
                        AestheticRule.centerZone("U1")))
                .seed(11L).timeBudgetMs(1000L).build();
        PlacementResult result = new SimulatedAnnealingPlacer().place(d, config, null);
        assertTrue(result.feasible);
        IntRect u1 = bounds(d, result, "U1");
        IntRect c1 = bounds(d, result, "C1");
        IntRect j1 = bounds(d, result, "J1");
        double dist = Math.hypot((u1.leftUnits + u1.rightUnits - c1.leftUnits - c1.rightUnits)
                / 2.0, (u1.topUnits + u1.bottomUnits - c1.topUnits - c1.bottomUnits) / 2.0) / 100;
        assertTrue("C1 near U1: " + dist + " mm", dist <= 8.0 + 2.54);
        assertTrue("J1 at the left edge: " + j1, j1.leftUnits <= 3 * STEP);
        double ux = (u1.leftUnits + u1.rightUnits) / 2.0;
        double uy = (u1.topUnits + u1.bottomUnits) / 2.0;
        assertTrue("U1 in the center zone", ux >= 1750 - STEP && ux <= 5250 + STEP
                && uy >= 2250 - STEP && uy <= 6750 + STEP);
    }

    private static IntRect bounds(ProjectWithDetails d, PlacementResult result,
            String designator) {
        for (ComponentWithPins cwp : d.getComponents()) {
            if (!cwp.component.designator.equals(designator)) {
                continue;
            }
            ComponentPose pose = result.findPose(cwp.component.id);
            assertNotNull(pose);
            List<IntPoint> pins = new ArrayList<>();
            for (PinInstanceEntity p : cwp.getPins()) {
                pins.add(new IntPoint(p.dxUnits, p.dyUnits));
            }
            return BoardGeometry.getComponentBounds(pose.xUnits, pose.yUnits,
                    cwp.component.widthUnits, cwp.component.heightUnits, pose.rotationDeg, pins);
        }
        throw new AssertionError("no " + designator);
    }

    private static void assertAllInsideBoard(ProjectWithDetails d, PlacementResult result) {
        for (ComponentWithPins cwp : d.getComponents()) {
            IntRect r = bounds(d, result, cwp.component.designator);
            assertTrue(cwp.component.designator + " inside: " + r,
                    BoardGeometry.isRectInsideBoard(r, d.project.boardWidthUnits,
                            d.project.boardHeightUnits));
        }
    }
}
