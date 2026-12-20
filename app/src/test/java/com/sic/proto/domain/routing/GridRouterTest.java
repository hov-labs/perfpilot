package com.sic.proto.domain.routing;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.sic.proto.data.entity.ComponentInstanceEntity;
import com.sic.proto.data.entity.NetEntity;
import com.sic.proto.data.entity.PinInstanceEntity;
import com.sic.proto.data.entity.ProjectEntity;
import com.sic.proto.data.entity.RouteSegmentEntity;
import com.sic.proto.data.entity.TemplatePinEntity;
import com.sic.proto.data.model.BoardType;
import com.sic.proto.data.model.ComponentWithPins;
import com.sic.proto.data.model.NetType;
import com.sic.proto.data.model.NetWithPins;
import com.sic.proto.data.model.ProjectWithDetails;
import com.sic.proto.data.model.RouteLayer;
import com.sic.proto.data.seed.BuiltInTemplates;
import com.sic.proto.domain.engineering.CurrentCalculator;
import com.sic.proto.domain.placement.ComponentPose;
import com.sic.proto.domain.placement.PlacementConfig;
import com.sic.proto.domain.placement.PlacementResult;
import com.sic.proto.domain.placement.SimulatedAnnealingPlacer;

import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Unit and integration tests for {@link GridRouter}, collinear segment merging, jumper handling,
 * wire cut-length estimation, and {@link SimulatedAnnealingPlacer} → {@link GridRouter} pipelines.
 */
public class GridRouterTest {

    private final GridRouter router = new GridRouter();

    @Test
    public void route_twoPinStraightNet_mergesCollinearStepsAndCalculatesCutLength() {
        TestBoardBuilder b = new TestBoardBuilder(
                "Straight", BoardType.BROWN_PERFBOARD, 5080, 5080, 254);
        // Place two PLS-2 headers horizontally so J1:1 at (508, 1016) and J2:1 at (1524, 1016) -> 4 steps = 10.16 mm
        b.addPlaced("J1", "IN", BuiltInTemplates.CODE_CONN_PLS_2, 508, 1016, 90);
        b.addPlaced("J2", "OUT", BuiltInTemplates.CODE_CONN_PLS_2, 1524, 1016, 90);
        long netId = b.addNet("SIG", NetType.SIGNAL, 20.0, "J1:1", "J2:1");

        RoutingResult res = router.route(b.build(), RoutingConfig.defaults());

        assertTrue(res.complete);
        assertEquals(0, res.unroutedPairs);
        assertEquals("Collinear horizontal steps must merge into 1 segment", 1, res.segments.size());

        RoutedSegment seg = res.segments.get(0);
        assertEquals(RouteLayer.BOTTOM, seg.layer);
        assertEquals(508, seg.x1Units);
        assertEquals(1016, seg.y1Units);
        assertEquals(1524, seg.x2Units);
        assertEquals(1016, seg.y2Units);
        assertEquals(CurrentCalculator.MIN_ETCHED_TRACE_WIDTH_UNITS, seg.widthUnits);

        WireLengthEstimate est = res.findWireEstimate(netId);
        assertNotNull(est);
        assertEquals(10.16, est.routeLengthMm, 1e-6);
        assertEquals(0.0, est.heightAllowanceMm, 1e-6);
        assertEquals(12.0, est.solderMarginMm, 1e-6);
        assertEquals(10.16 * 1.10 + 12.0, est.totalCutLengthMm, 1e-6);
        assertEquals(0, est.jumperCount);
        assertEquals(0, est.bendCount);

        List<RouteSegmentEntity> entities = res.toRouteSegmentEntities(42L);
        assertEquals(1, entities.size());
        assertEquals(42L, entities.get(0).projectId);
        assertEquals(netId, entities.get(0).netId);
        assertEquals(RouteLayer.BOTTOM, entities.get(0).layer);
        assertFalse(entities.get(0).isCompleted);
    }

    @Test
    public void route_detoursAroundForeignPinOnBottomLayer() {
        TestBoardBuilder b = new TestBoardBuilder(
                "Obstacle", BoardType.BROWN_PERFBOARD, 5080, 5080, 254);
        // Net1 connects J1:1 at (508, 1270) to J2:1 at (1524, 1270).
        // J3 has a foreign pin directly in the middle at (1016, 1270).
        b.addPlaced("J1", "A", BuiltInTemplates.CODE_CONN_PLS_2, 508, 1270, 90);
        b.addPlaced("J2", "B", BuiltInTemplates.CODE_CONN_PLS_2, 1524, 1270, 90);
        b.addPlaced("J3", "OBS", BuiltInTemplates.CODE_CONN_PLS_2, 1016, 1270, 90);
        long netId = b.addNet("NET_A", NetType.SIGNAL, 50.0, "J1:1", "J2:1");

        RoutingResult res = router.route(b.build(), RoutingConfig.defaults());
        assertTrue(res.complete);
        assertEquals(0, res.totalJumpers);

        // Detour must avoid (1016, 1270) completely
        for (RoutedSegment seg : res.segments) {
            assertEquals(RouteLayer.BOTTOM, seg.layer);
            boolean touchesForeignPin = seg.x1Units <= 1016 && seg.x2Units >= 1016
                    && seg.y1Units <= 1270 && seg.y2Units >= 1270;
            assertFalse("Route must not short through foreign pin (1016, 1270): " + seg,
                    touchesForeignPin);
        }

        WireLengthEstimate est = res.findWireEstimate(netId);
        assertNotNull(est);
        assertTrue("Detour must be strictly longer than straight 10.16 mm: " + est.routeLengthMm,
                est.routeLengthMm > 10.16);
        assertTrue("Detour must have at least 2 bends", est.bendCount >= 2);
    }

    @Test
    public void route_crossingNets_usesJumperLayerAndCountsHeightAllowance() {
        // 2540 x 2540 board (11 x 11 grid cells, cols 0..10, rows 0..10).
        // Net H connects left board edge (0, 1270) to right board edge (2540, 1270) across row 5
        // (and has an intermediate pin at (1016, 1270) and (1524, 1270) so it forms short MST spans
        // routed FIRST on BOTTOM across the entire board width).
        // Net V connects (1270, 508) to (1270, 2032) vertically -> MUST bridge over row 5 via JUMPER!
        TestBoardBuilder board = new TestBoardBuilder(
                "CrossClean", BoardType.BROWN_PERFBOARD, 2540, 2540, 254);
        board.addPlaced("H1", "H1", BuiltInTemplates.CODE_CONN_PLS_2, 0, 1270, 0);      // (0,1270), (254,1270)
        board.addPlaced("H2", "H2", BuiltInTemplates.CODE_CONN_PLS_2, 762, 1270, 0);    // (762,1270), (1016,1270)
        board.addPlaced("H3", "H3", BuiltInTemplates.CODE_CONN_PLS_2, 1524, 1270, 0);   // (1524,1270), (1778,1270)
        board.addPlaced("H4", "H4", BuiltInTemplates.CODE_CONN_PLS_2, 2286, 1270, 0);   // (2286,1270), (2540,1270)
        board.addPlaced("V1", "V1", BuiltInTemplates.CODE_CONN_PLS_2, 1270, 254, 90);   // (1270,254), (1270,508)
        board.addPlaced("V2", "V2", BuiltInTemplates.CODE_CONN_PLS_2, 1270, 2032, 90);  // (1270,2032), (1270,2286)

        board.addNet("NET_H", NetType.SIGNAL, 50.0,
                "H1:1", "H1:2", "H2:1", "H2:2", "H3:1", "H3:2", "H4:1", "H4:2");
        long netVId = board.addNet("NET_V", NetType.HIGH_CURRENT, 1500.0, "V1:2", "V2:1");

        RoutingResult res = router.route(board.build(), RoutingConfig.defaults());

        assertTrue("Forced crossing must still complete using JUMPER", res.complete);
        assertTrue("At least 1 jumper required to cross board-wide bottom wall",
                res.totalJumpers >= 1);

        boolean foundJumperForV = false;
        for (RoutedSegment seg : res.segments) {
            if (seg.netId == netVId) {
                assertTrue("1500 mA trace width must exceed 0.40 mm floor",
                        seg.widthUnits > CurrentCalculator.MIN_ETCHED_TRACE_WIDTH_UNITS);
                if (seg.layer == RouteLayer.JUMPER) {
                    foundJumperForV = true;
                }
            }
        }
        assertTrue("Expected a JUMPER segment on NET_V", foundJumperForV);

        WireLengthEstimate estV = res.findWireEstimate(netVId);
        assertNotNull(estV);
        assertTrue("Jumper must contribute vertical height allowance", estV.heightAllowanceMm > 0.0);
        assertTrue(estV.totalCutLengthMm > estV.routeLengthMm);
    }

    @Test
    public void integration_simulatedAnnealingThenGridRouter_ne555AndLm7805() {
        // 1. NE555 Blinker (brown perfboard 7x9 cm, gridStep = 254)
        ProjectWithDetails ne555 = buildNe555Circuit();
        verifyPlaceAndRoutePipeline("NE555 Blinker", ne555, 1001L);

        // 2. LM7805 Regulator (single-sided etched PCB 7x6 cm, gridStep = 127)
        ProjectWithDetails lm7805 = buildLm7805Circuit();
        verifyPlaceAndRoutePipeline("LM7805 Regulator (127u etched)", lm7805, 2002L);
    }

    private void verifyPlaceAndRoutePipeline(
            String label, ProjectWithDetails details, long seed) {
        SimulatedAnnealingPlacer placer = new SimulatedAnnealingPlacer();
        PlacementResult placement = placer.place(
                details, PlacementConfig.builder().seed(seed).build(), null);
        assertTrue(label + " placement must be feasible", placement.feasible);
        assertEquals(0, placement.finalMetrics.overlapCount);

        // Apply placement poses to ProjectWithDetails
        for (ComponentWithPins cwp : details.getComponents()) {
            ComponentPose pose = placement.findPose(cwp.component.id);
            assertNotNull(pose);
            cwp.component.xUnits = pose.xUnits;
            cwp.component.yUnits = pose.yUnits;
            cwp.component.rotationDeg = pose.rotationDeg;
            cwp.component.isPlaced = true;
        }

        RoutingResult routing = router.route(details, RoutingConfig.forProject(details.project));

        System.out.printf(
                Locale.US,
                "[ROUTE] %s | complete=%s (unrouted=%d) | segments=%d | jumpers=%d | "
                        + "route=%.2fmm | cut=%.2fmm%n",
                label, routing.complete, routing.unroutedPairs,
                routing.segments.size(), routing.totalJumpers,
                routing.totalRouteLengthMm, routing.totalCutLengthMm);

        assertTrue(label + " routing must complete all MST pairs", routing.complete);
        assertEquals(0, routing.unroutedPairs);
        assertFalse(routing.segments.isEmpty());
        assertTrue(routing.totalRouteLengthMm > 0.0);
        assertTrue(routing.totalCutLengthMm > routing.totalRouteLengthMm);
        assertEquals(details.getNets().size(), routing.wireEstimates.size());
    }

    private static ProjectWithDetails buildNe555Circuit() {
        TestBoardBuilder b = new TestBoardBuilder(
                "NE555 Blinker", BoardType.BROWN_PERFBOARD, 7000, 9000, 254);
        b.addLocked("J1", "PWR 9V", BuiltInTemplates.CODE_CONN_TERMINAL_2P_508, 508, 7874, 0);
        b.addUnplaced("U1", "NE555", BuiltInTemplates.CODE_IC_DIP_8);
        b.addUnplaced("R1", "10k", BuiltInTemplates.CODE_RES_AXIAL_400MIL);
        b.addUnplaced("R2", "47k", BuiltInTemplates.CODE_RES_AXIAL_400MIL);
        b.addUnplaced("R3", "330R", BuiltInTemplates.CODE_RES_AXIAL_400MIL);
        b.addUnplaced("C1", "10uF", BuiltInTemplates.CODE_CAP_ELEC_100MIL);
        b.addUnplaced("C2", "100nF", BuiltInTemplates.CODE_CAP_CERAMIC_200MIL);
        b.addUnplaced("C3", "10nF", BuiltInTemplates.CODE_CAP_CERAMIC_200MIL);
        b.addUnplaced("LED1", "Red 5mm", BuiltInTemplates.CODE_LED_5MM_100MIL);

        b.addNet("VCC", NetType.POWER, 80.0, "J1:1", "U1:8", "U1:4", "R1:1", "C2:1");
        b.addNet("GND", NetType.GND, 80.0, "J1:2", "U1:1", "C1:2", "C2:2", "C3:2", "LED1:2");
        b.addNet("NET_DISCH", NetType.SIGNAL, 10.0, "U1:7", "R1:2", "R2:1");
        b.addNet("NET_TRIG", NetType.SENSITIVE, 5.0, "U1:2", "U1:6", "R2:2", "C1:1");
        b.addNet("NET_CTRL", NetType.SIGNAL, 1.0, "U1:5", "C3:1");
        b.addNet("NET_OUT", NetType.SIGNAL, 20.0, "U1:3", "R3:1");
        b.addNet("NET_LED", NetType.SIGNAL, 20.0, "R3:2", "LED1:1");
        return b.build();
    }

    private static ProjectWithDetails buildLm7805Circuit() {
        TestBoardBuilder b = new TestBoardBuilder(
                "LM7805 Linear Regulator", BoardType.ETCHED_SINGLE, 7000, 6000, 127);
        b.addLocked("J1", "DC IN 12V", BuiltInTemplates.CODE_CONN_TERMINAL_2P_508, 508, 2540, 90);
        b.addUnplaced("J2", "OUT 5V", BuiltInTemplates.CODE_CONN_TERMINAL_2P_508);
        b.addUnplaced("U1", "LM7805", BuiltInTemplates.CODE_REGULATOR_TO220);
        b.addUnplaced("D1", "1N4007", BuiltInTemplates.CODE_DIODE_DO41_400MIL);
        b.addUnplaced("C1", "470uF", BuiltInTemplates.CODE_CAP_ELEC_200MIL);
        b.addUnplaced("C2", "100nF", BuiltInTemplates.CODE_CAP_CERAMIC_200MIL);
        b.addUnplaced("C3", "100nF", BuiltInTemplates.CODE_CAP_CERAMIC_200MIL);
        b.addUnplaced("C4", "100uF", BuiltInTemplates.CODE_CAP_ELEC_100MIL);
        b.addUnplaced("R1", "470R", BuiltInTemplates.CODE_RES_AXIAL_400MIL);
        b.addUnplaced("LED1", "Green 5mm", BuiltInTemplates.CODE_LED_5MM_100MIL);

        b.addNet("VIN_RAW", NetType.HIGH_CURRENT, 500.0, "J1:1", "D1:1");
        b.addNet("VIN_PROT", NetType.HIGH_CURRENT, 500.0, "D1:2", "C1:1", "C2:1", "U1:1");
        b.addNet("VOUT_5V", NetType.POWER, 500.0, "U1:3", "C3:1", "C4:1", "R1:1", "J2:1");
        b.addNet("GND", NetType.GND, 500.0,
                "J1:2", "C1:2", "C2:2", "U1:2", "C3:2", "C4:2", "LED1:2", "J2:2");
        b.addNet("NET_PWR_LED", NetType.SIGNAL, 10.0, "R1:2", "LED1:1");
        return b.build();
    }

    private static final class TestBoardBuilder {
        private final ProjectEntity project;
        private final Map<String, BuiltInTemplates.TemplateSpec> templates = new HashMap<>();
        private final Map<String, ComponentWithPins> components = new LinkedHashMap<>();
        private final List<NetWithPins> nets = new ArrayList<>();
        private long nextCompId = 1L;
        private long nextNetId = 100L;

        TestBoardBuilder(String name, BoardType type, int w, int h, int gridStep) {
            this.project = new ProjectEntity(name, type, w, h, gridStep, 1L, 1L);
            this.project.id = 1L;
            for (BuiltInTemplates.TemplateSpec spec : BuiltInTemplates.createAll()) {
                templates.put(spec.template.code, spec);
            }
        }

        void addPlaced(String des, String val, String code, int x, int y, int rot) {
            addComponent(des, val, code, x, y, rot, false, true);
        }

        void addLocked(String des, String val, String code, int x, int y, int rot) {
            addComponent(des, val, code, x, y, rot, true, true);
        }

        void addUnplaced(String des, String val, String code) {
            addComponent(des, val, code, 0, 0, 0, false, false);
        }

        private void addComponent(
                String des, String val, String code,
                int x, int y, int rot, boolean locked, boolean placed) {
            BuiltInTemplates.TemplateSpec spec = templates.get(code);
            assertNotNull("Missing template: " + code, spec);
            long id = nextCompId++;
            ComponentWithPins cwp = new ComponentWithPins();
            ComponentInstanceEntity comp = new ComponentInstanceEntity(
                    project.id, id, des, val,
                    spec.template.widthUnits, spec.template.heightUnits, spec.template.bodyHeightUnits,
                    x, y, rot, locked, placed,
                    spec.template.defaultVoltageMaxV, spec.template.defaultPowerMaxW, 0.0, 0, false);
            comp.id = id;
            cwp.component = comp;
            cwp.template = spec.template;

            List<PinInstanceEntity> pins = new ArrayList<>(spec.pins.size());
            for (TemplatePinEntity tp : spec.pins) {
                PinInstanceEntity pi = new PinInstanceEntity(
                        id, tp.pinNumber, tp.pinName, tp.dxUnits, tp.dyUnits, tp.role, null);
                pi.id = id * 100L + tp.pinNumber;
                pins.add(pi);
            }
            cwp.pins = pins;
            components.put(des, cwp);
        }

        long addNet(String name, NetType type, double currentMa, String... refs) {
            NetEntity net = new NetEntity(project.id, name, type, currentMa);
            net.id = nextNetId++;
            NetWithPins nwp = new NetWithPins();
            nwp.net = net;
            nwp.pins = new ArrayList<>();
            for (String ref : refs) {
                String[] parts = ref.split(":");
                ComponentWithPins cwp = components.get(parts[0]);
                assertNotNull("Unknown part: " + parts[0], cwp);
                int pinNum = Integer.parseInt(parts[1]);
                PinInstanceEntity found = null;
                for (PinInstanceEntity p : cwp.getPins()) {
                    if (p.pinNumber == pinNum) {
                        found = p;
                        break;
                    }
                }
                assertNotNull("Unknown pin: " + ref, found);
                found.netId = net.id;
                nwp.pins.add(found);
            }
            nets.add(nwp);
            return net.id;
        }

        ProjectWithDetails build() {
            ProjectWithDetails d = new ProjectWithDetails();
            d.project = project;
            d.components = new ArrayList<>(components.values());
            d.nets = new ArrayList<>(nets);
            d.routeSegments = new ArrayList<>();
            return d;
        }
    }
}
