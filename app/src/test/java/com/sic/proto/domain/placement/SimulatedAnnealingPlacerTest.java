package com.sic.proto.domain.placement;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.sic.proto.data.entity.ComponentInstanceEntity;
import com.sic.proto.data.entity.NetEntity;
import com.sic.proto.data.entity.PinInstanceEntity;
import com.sic.proto.data.entity.ProjectEntity;
import com.sic.proto.data.entity.TemplatePinEntity;
import com.sic.proto.data.model.BoardGeometry;
import com.sic.proto.data.model.BoardType;
import com.sic.proto.data.model.ComponentCategory;
import com.sic.proto.data.model.ComponentWithPins;
import com.sic.proto.data.model.IntPoint;
import com.sic.proto.data.model.IntRect;
import com.sic.proto.data.model.NetType;
import com.sic.proto.data.model.NetWithPins;
import com.sic.proto.data.model.ProjectWithDetails;
import com.sic.proto.data.seed.BuiltInTemplates;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Edge-case, constraint, determinism, cancellation, and adapter tests for
 * {@link SimulatedAnnealingPlacer} and {@link GridInitialLayout}.
 */
public class SimulatedAnnealingPlacerTest {

    private final SimulatedAnnealingPlacer placer = new SimulatedAnnealingPlacer();

    @Test
    public void place_zeroComponents_returnsFeasibleZeroMetrics() {
        PlacementProblem problem = new PlacementProblem(
                7000, 9000, 254, Collections.emptyList(), Collections.emptyList());
        PlacementResult result = placer.place(problem, PlacementConfig.defaults(), null);

        assertTrue(result.feasible);
        assertFalse(result.cancelled);
        assertTrue(result.poses.isEmpty());
        assertEquals(PlacementMetrics.ZERO, result.initialMetrics);
        assertEquals(PlacementMetrics.ZERO, result.finalMetrics);
        assertEquals(0, result.iterations);
    }

    @Test
    public void place_singleUnlockedConnector_movesCloserToBoardEdge() {
        List<IntPoint> connPins = Arrays.asList(new IntPoint(0, 0), new IntPoint(254, 0));
        // Start right in the middle of a 7000 x 9000 board
        PlacementProblem.ComponentSpec conn = new PlacementProblem.ComponentSpec(
                1L, "J1", ComponentCategory.CONNECTOR, 508, 254, connPins,
                3556, 4572, 0, false, true);
        PlacementProblem problem = new PlacementProblem(
                7000, 9000, 254, Collections.singletonList(conn), Collections.emptyList());

        PlacementConfig config = PlacementConfig.builder()
                .seed(12345L)
                .restarts(2)
                .maxIterationsPerRestart(2000)
                .build();

        PlacementResult result = placer.place(problem, config, null);
        assertTrue(result.feasible);
        assertEquals(1, result.poses.size());
        assertEquals(0, result.finalMetrics.overlapCount);
        assertTrue("Connector should move much closer to edge: initial="
                        + result.initialMetrics.connectorEdgeDistanceMm
                        + ", final=" + result.finalMetrics.connectorEdgeDistanceMm,
                result.finalMetrics.connectorEdgeDistanceMm
                        < result.initialMetrics.connectorEdgeDistanceMm);
        assertTrue(result.finalMetrics.connectorEdgeDistanceMm <= 2.54);
    }

    @Test
    public void place_allComponentsLocked_preservesExactPosesWithoutRunningIterations() {
        List<IntPoint> resPins = Arrays.asList(new IntPoint(0, 0), new IntPoint(1016, 0));
        PlacementProblem.ComponentSpec r1 = new PlacementProblem.ComponentSpec(
                1L, "R1", ComponentCategory.RESISTOR, 1016, 254, resPins,
                1016, 1016, 0, true, true);
        PlacementProblem.ComponentSpec r2 = new PlacementProblem.ComponentSpec(
                2L, "R2", ComponentCategory.RESISTOR, 1016, 254, resPins,
                4064, 5080, 90, true, true);

        PlacementProblem.NetSpec net = new PlacementProblem.NetSpec(
                1L, "N1", Arrays.asList(
                        new PlacementProblem.PinRef(0, 1),
                        new PlacementProblem.PinRef(1, 0)));

        PlacementProblem problem = new PlacementProblem(
                7000, 9000, 254, Arrays.asList(r1, r2), Collections.singletonList(net));

        PlacementResult result = placer.place(problem, PlacementConfig.builder().seed(7L).build(), null);
        assertTrue(result.feasible);
        assertEquals(0, result.iterations);
        assertEquals(result.initialMetrics, result.finalMetrics);
        assertEquals(new ComponentPose(1L, 1016, 1016, 0), result.findPose(1L));
        assertEquals(new ComponentPose(2L, 4064, 5080, 90), result.findPose(2L));
    }

    @Test
    public void place_keepsPinsOfMovablePartsOffTheBoardEdge() {
        // Parts whose body is not wider than their pins, some already standing on the edge.
        String[] codes = {BuiltInTemplates.CODE_SWITCH_TACTILE_6MM, BuiltInTemplates.CODE_IC_DIP_8,
                BuiltInTemplates.CODE_RES_AXIAL_400MIL, BuiltInTemplates.CODE_CONN_PLS_2,
                BuiltInTemplates.CODE_IC_DIP_28, BuiltInTemplates.CODE_CONN_TERMINAL_3P_508};
        for (long seed = 1; seed <= 4; seed++) {
            List<PlacementProblem.ComponentSpec> comps = new ArrayList<>();
            for (int i = 0; i < codes.length; i++) {
                BuiltInTemplates.TemplateSpec t = findTemplate(codes[i]);
                comps.add(new PlacementProblem.ComponentSpec(i + 1, "P" + i, t.template.category,
                        t.template.widthUnits, t.template.heightUnits, toPinPoints(t.pins),
                        0, i * 5 * 254, 0, false, i < 2));
            }
            // 5080 = 20 steps: both edges of this board lie on the grid. No nets, because wires
            // would pull the parts to the middle and hide a pin left on the edge.
            PlacementProblem problem = new PlacementProblem(5080, 7620, 254, comps,
                    Collections.emptyList());
            PlacementResult r = placer.place(problem, PlacementConfig.builder().seed(seed)
                    .restarts(2).maxIterationsPerRestart(3000).build(), null);
            assertTrue(r.failureReason, r.feasible);
            for (int i = 0; i < codes.length; i++) {
                ComponentPose pose = r.findPose(i + 1);
                assertTrue(codes[i] + " at " + pose, BoardGeometry.areAllPinsClearOfEdges(
                        pose.xUnits, pose.yUnits, pose.rotationDeg,
                        comps.get(i).localPinOffsets, 5080, 7620));
            }
        }
    }

    @Test
    public void place_lockedPartOnTheEdgeOfAnOldProjectStaysThere() {
        List<IntPoint> resPins = Arrays.asList(new IntPoint(0, 0), new IntPoint(1016, 0));
        PlacementProblem problem = new PlacementProblem(7000, 9000, 254, Arrays.asList(
                new PlacementProblem.ComponentSpec(1L, "R1", ComponentCategory.RESISTOR, 1016, 254,
                        resPins, 0, 2540, 0, true, true),
                new PlacementProblem.ComponentSpec(2L, "R2", ComponentCategory.RESISTOR, 1016, 254,
                        resPins, 0, 5080, 0, false, true)), Collections.emptyList());
        PlacementResult r = placer.place(problem, PlacementConfig.builder().seed(3L).build(), null);
        assertTrue(r.failureReason, r.feasible);
        assertEquals(new ComponentPose(1L, 0, 2540, 0), r.findPose(1L));
        ComponentPose moved = r.findPose(2L);
        assertTrue("" + moved, BoardGeometry.areAllPinsClearOfEdges(moved.xUnits, moved.yUnits,
                moved.rotationDeg, resPins, 7000, 9000));
    }

    @Test
    public void place_overcrowdedBoard_returnsInfeasibleQuicklyWithoutHanging() {
        BuiltInTemplates.TemplateSpec dip16 = findTemplate(BuiltInTemplates.CODE_IC_DIP_16);
        List<IntPoint> dipPins = toPinPoints(dip16.pins);

        // Minimum valid board: 2540 x 2540 (25.4 x 25.4 mm); DIP-16 is 762 x 2032 -> at most 3 fit.
        // Try to place 8 DIP-16 packages -> physically impossible.
        List<PlacementProblem.ComponentSpec> comps = new ArrayList<>();
        for (int i = 1; i <= 8; i++) {
            comps.add(new PlacementProblem.ComponentSpec(
                    i, "U" + i, ComponentCategory.IC,
                    dip16.template.widthUnits, dip16.template.heightUnits, dipPins,
                    0, 0, 0, false, false));
        }
        PlacementProblem problem = new PlacementProblem(
                2540, 2540, 254, comps, Collections.emptyList());

        PlacementResult result = placer.place(problem, PlacementConfig.builder().seed(1L).build(), null);
        assertFalse(result.feasible);
        assertFalse(result.cancelled);
        assertNotNull(result.failureReason);
        assertTrue("Overcrowded check must finish quickly, took " + result.elapsedMs + "ms",
                result.elapsedMs < 1000L);
    }

    @Test
    public void place_overlappingLockedComponents_returnsInfeasible() {
        List<IntPoint> resPins = Arrays.asList(new IntPoint(0, 0), new IntPoint(1016, 0));
        PlacementProblem.ComponentSpec r1 = new PlacementProblem.ComponentSpec(
                1L, "R1", ComponentCategory.RESISTOR, 1016, 254, resPins,
                1016, 1016, 0, true, true);
        PlacementProblem.ComponentSpec r2 = new PlacementProblem.ComponentSpec(
                2L, "R2", ComponentCategory.RESISTOR, 1016, 254, resPins,
                1270, 1016, 0, true, true);

        PlacementProblem problem = new PlacementProblem(
                7000, 9000, 254, Arrays.asList(r1, r2), Collections.emptyList());

        PlacementResult result = placer.place(problem, PlacementConfig.defaults(), null);
        assertFalse(result.feasible);
        assertNotNull(result.failureReason);
    }

    @Test
    public void place_cancelledFlag_stopsCleanly() throws Exception {
        PlacementProblem problem = buildSimpleFourPartProblem();

        // 1. Pre-cancelled before start
        AtomicBoolean cancelled = new AtomicBoolean(true);
        PlacementResult preCancelled = placer.place(
                problem, PlacementConfig.builder().seed(99L).build(), cancelled);
        assertTrue(preCancelled.cancelled);
        assertEquals(0, preCancelled.iterations);

        // 2. Cancelled mid-run on a long iteration budget
        AtomicBoolean midRunCancel = new AtomicBoolean(false);
        Thread canceller = new Thread(() -> {
            try {
                Thread.sleep(15L);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            midRunCancel.set(true);
        });
        canceller.start();
        PlacementConfig longConfig = PlacementConfig.builder()
                .seed(101L)
                .restarts(50)
                .maxIterationsPerRestart(100_000)
                .timeBudgetMs(5_000L)
                .build();
        PlacementResult midResult = placer.place(problem, longConfig, midRunCancel);
        canceller.join(2000L);

        assertTrue("Mid-run cancellation must set cancelled=true", midResult.cancelled);
        assertTrue("Cancelled mid-run result must still preserve a feasible best-so-far layout",
                midResult.feasible);
        assertEquals(0, midResult.finalMetrics.overlapCount);
        assertTrue("Must stop well before full 5,000,000 iterations",
                midResult.iterations < 50 * 100_000);
    }

    @Test
    public void gridInitialLayout_placesConnectorNearEdgeWithoutOverlaps() {
        BuiltInTemplates.TemplateSpec dip8 = findTemplate(BuiltInTemplates.CODE_IC_DIP_8);
        BuiltInTemplates.TemplateSpec conn = findTemplate(BuiltInTemplates.CODE_CONN_TERMINAL_2P_508);
        BuiltInTemplates.TemplateSpec res = findTemplate(BuiltInTemplates.CODE_RES_AXIAL_400MIL);

        PlacementProblem problem = new PlacementProblem(
                7000, 9000, 254,
                Arrays.asList(
                        new PlacementProblem.ComponentSpec(1L, "U1", ComponentCategory.IC,
                                dip8.template.widthUnits, dip8.template.heightUnits,
                                toPinPoints(dip8.pins), 0, 0, 0, false, false),
                        new PlacementProblem.ComponentSpec(2L, "J1", ComponentCategory.CONNECTOR,
                                conn.template.widthUnits, conn.template.heightUnits,
                                toPinPoints(conn.pins), 0, 0, 0, false, false),
                        new PlacementProblem.ComponentSpec(3L, "R1", ComponentCategory.RESISTOR,
                                res.template.widthUnits, res.template.heightUnits,
                                toPinPoints(res.pins), 0, 0, 0, false, false)
                ),
                Collections.emptyList());

        GridInitialLayout.LayoutResult layout =
                GridInitialLayout.layout(problem, PlacementConfig.defaults());
        assertTrue(layout.feasible);
        PlacementMetrics m = PlacementCostEvaluator.evaluate(
                problem, layout.toPoses(problem), PlacementConfig.defaults());
        assertEquals(0, m.overlapCount);
        assertTrue("Connector should be placed near edge, got " + m.connectorEdgeDistanceMm + "mm",
                m.connectorEdgeDistanceMm <= 2.54);
    }

    @Test
    public void place_sameSeed_isBitDeterministic() {
        PlacementProblem problem = buildSimpleFourPartProblem();
        PlacementConfig config = PlacementConfig.builder()
                .seed(20261220L)
                .restarts(3)
                .maxIterationsPerRestart(3000)
                .timeBudgetMs(0L) // iteration-bounded for strict CI determinism
                .build();

        PlacementResult run1 = placer.place(problem, config, null);
        PlacementResult run2 = placer.place(problem, config, null);

        assertTrue(run1.feasible);
        assertEquals(run1.poses, run2.poses);
        assertEquals(run1.initialMetrics, run2.initialMetrics);
        assertEquals(run1.finalMetrics, run2.finalMetrics);
        assertEquals(run1.iterations, run2.iterations);
    }

    @Test
    public void place_fromProjectWithDetailsAdapter_worksEndToEndAndRespectsLockedPart() {
        ProjectWithDetails details = new ProjectWithDetails();
        details.project = new ProjectEntity(
                "Adapter Test", BoardType.BROWN_PERFBOARD, 7000, 9000, 254, 1L, 1L);

        BuiltInTemplates.TemplateSpec resSpec = findTemplate(BuiltInTemplates.CODE_RES_AXIAL_400MIL);
        BuiltInTemplates.TemplateSpec connSpec = findTemplate(BuiltInTemplates.CODE_CONN_PLS_2);

        ComponentWithPins j1 = makeComponentWithPins(1L, "J1", "PWR", connSpec, 508, 7620, 0, true, true);
        ComponentWithPins r1 = makeComponentWithPins(2L, "R1", "1k", resSpec, 0, 0, 0, false, false);
        ComponentWithPins r2 = makeComponentWithPins(3L, "R2", "2k", resSpec, 0, 0, 0, false, false);

        NetEntity vcc = new NetEntity(1L, "VCC", NetType.POWER, 50.0);
        vcc.id = 100L;
        NetEntity gnd = new NetEntity(1L, "GND", NetType.GND, 50.0);
        gnd.id = 101L;
        NetEntity mid = new NetEntity(1L, "MID", NetType.SIGNAL, 10.0);
        mid.id = 102L;

        j1.pins.get(0).netId = vcc.id;
        r1.pins.get(0).netId = vcc.id;
        r1.pins.get(1).netId = mid.id;
        r2.pins.get(0).netId = mid.id;
        r2.pins.get(1).netId = gnd.id;
        j1.pins.get(1).netId = gnd.id;

        details.components = Arrays.asList(j1, r1, r2);
        details.nets = Arrays.asList(wrapNet(vcc), wrapNet(gnd), wrapNet(mid));

        PlacementConfig config = PlacementConfig.builder().seed(42L).build();
        PlacementResult result = placer.place(details, config, null);

        assertTrue(result.feasible);
        assertEquals(0, result.finalMetrics.overlapCount);
        assertEquals(new ComponentPose(1L, 508, 7620, 0), result.findPose(1L));
        assertTrue(result.finalMetrics.totalCost <= result.initialMetrics.totalCost);

        // Verify all pins and bounds stay inside board
        for (ComponentWithPins cwp : details.components) {
            ComponentPose pose = result.findPose(cwp.component.id);
            assertNotNull(pose);
            List<IntPoint> localPins = new ArrayList<>();
            for (PinInstanceEntity pin : cwp.getPins()) {
                localPins.add(new IntPoint(pin.dxUnits, pin.dyUnits));
            }
            assertTrue(BoardGeometry.areAllPinsInsideBoard(
                    pose.xUnits, pose.yUnits, pose.rotationDeg, localPins, 7000, 9000));
            IntRect bounds = BoardGeometry.getComponentBounds(
                    pose.xUnits, pose.yUnits,
                    cwp.component.widthUnits, cwp.component.heightUnits,
                    pose.rotationDeg, localPins);
            assertTrue(BoardGeometry.isRectInsideBoard(bounds, 7000, 9000));
        }
    }

    @Test
    public void placementConfig_rejectsInvalidParameters() {
        try {
            PlacementConfig.builder().coolingAlpha(1.0).build();
            fail("Expected IllegalArgumentException for coolingAlpha=1.0");
        } catch (IllegalArgumentException expected) {
            // expected
        }
        try {
            PlacementConfig.builder().initialTemp(10.0).minTemp(20.0).build();
            fail("Expected IllegalArgumentException for minTemp > initialTemp");
        } catch (IllegalArgumentException expected) {
            // expected
        }
        try {
            PlacementConfig.builder().restarts(0).build();
            fail("Expected IllegalArgumentException for restarts=0");
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }

    private static PlacementProblem buildSimpleFourPartProblem() {
        List<IntPoint> resPins = Arrays.asList(new IntPoint(0, 0), new IntPoint(1016, 0));
        List<IntPoint> connPins = Arrays.asList(new IntPoint(0, 0), new IntPoint(254, 0));
        List<PlacementProblem.ComponentSpec> comps = Arrays.asList(
                new PlacementProblem.ComponentSpec(1L, "J1", ComponentCategory.CONNECTOR, 508, 254, connPins, 0, 0, 0, false, false),
                new PlacementProblem.ComponentSpec(2L, "R1", ComponentCategory.RESISTOR, 1016, 254, resPins, 0, 0, 0, false, false),
                new PlacementProblem.ComponentSpec(3L, "R2", ComponentCategory.RESISTOR, 1016, 254, resPins, 0, 0, 0, false, false),
                new PlacementProblem.ComponentSpec(4L, "R3", ComponentCategory.RESISTOR, 1016, 254, resPins, 0, 0, 0, false, false)
        );
        List<PlacementProblem.NetSpec> nets = Arrays.asList(
                new PlacementProblem.NetSpec(1L, "VCC", Arrays.asList(
                        new PlacementProblem.PinRef(0, 0), new PlacementProblem.PinRef(1, 0))),
                new PlacementProblem.NetSpec(2L, "N1", Arrays.asList(
                        new PlacementProblem.PinRef(1, 1), new PlacementProblem.PinRef(2, 0))),
                new PlacementProblem.NetSpec(3L, "N2", Arrays.asList(
                        new PlacementProblem.PinRef(2, 1), new PlacementProblem.PinRef(3, 0))),
                new PlacementProblem.NetSpec(4L, "GND", Arrays.asList(
                        new PlacementProblem.PinRef(3, 1), new PlacementProblem.PinRef(0, 1)))
        );
        return new PlacementProblem(7000, 9000, 254, comps, nets);
    }

    static BuiltInTemplates.TemplateSpec findTemplate(String code) {
        Map<String, BuiltInTemplates.TemplateSpec> byCode = new HashMap<>();
        for (BuiltInTemplates.TemplateSpec spec : BuiltInTemplates.createAll()) {
            byCode.put(spec.template.code, spec);
        }
        BuiltInTemplates.TemplateSpec found = byCode.get(code);
        assertNotNull("Built-in template not found: " + code, found);
        return found;
    }

    static List<IntPoint> toPinPoints(List<TemplatePinEntity> pins) {
        List<IntPoint> pts = new ArrayList<>(pins.size());
        for (TemplatePinEntity p : pins) {
            pts.add(new IntPoint(p.dxUnits, p.dyUnits));
        }
        return pts;
    }

    static ComponentWithPins makeComponentWithPins(
            long id,
            String designator,
            String valueLabel,
            BuiltInTemplates.TemplateSpec spec,
            int xUnits,
            int yUnits,
            int rotationDeg,
            boolean isLocked,
            boolean isPlaced) {
        ComponentWithPins cwp = new ComponentWithPins();
        ComponentInstanceEntity comp = new ComponentInstanceEntity(
                1L, id, designator, valueLabel,
                spec.template.widthUnits, spec.template.heightUnits, spec.template.bodyHeightUnits,
                xUnits, yUnits, rotationDeg, isLocked, isPlaced,
                spec.template.defaultVoltageMaxV, spec.template.defaultPowerMaxW, 0.0, 0, false);
        comp.id = id;
        cwp.component = comp;
        cwp.template = spec.template;

        List<PinInstanceEntity> pinInstances = new ArrayList<>(spec.pins.size());
        long pinIdBase = id * 100L;
        for (TemplatePinEntity tp : spec.pins) {
            PinInstanceEntity pi = new PinInstanceEntity(
                    id, tp.pinNumber, tp.pinName, tp.dxUnits, tp.dyUnits, tp.role, null);
            pi.id = pinIdBase + tp.pinNumber;
            pinInstances.add(pi);
        }
        cwp.pins = pinInstances;
        return cwp;
    }

    static NetWithPins wrapNet(NetEntity net) {
        NetWithPins nwp = new NetWithPins();
        nwp.net = net;
        nwp.pins = new ArrayList<>();
        return nwp;
    }
}
