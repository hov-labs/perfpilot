package com.sic.proto.domain.placement;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.sic.proto.data.entity.NetEntity;
import com.sic.proto.data.entity.PinInstanceEntity;
import com.sic.proto.data.entity.ProjectEntity;
import com.sic.proto.data.model.BoardGeometry;
import com.sic.proto.data.model.BoardType;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Integration benchmark tests for {@link SimulatedAnnealingPlacer} on the 3 reference circuits
 * from {@code 05_DECISIONS_AND_HARDWARE.md}:
 * <ol>
 *   <li>NE555 astable LED blinker (brown perfboard 7x9 cm, 9 parts, 7 nets);</li>
 *   <li>LM7805 linear voltage regulator (etched PCB 7x6 cm, 10 parts, 5 nets);</li>
 *   <li>TO-92 transistor amplifier/switch stage (green perfboard 7x9 cm, 11 parts, 7 nets).</li>
 * </ol>
 */
public class CircuitPlacementBenchmarkTest {

    private final SimulatedAnnealingPlacer placer = new SimulatedAnnealingPlacer();

    @Test
    public void benchmark1_ne555Blinker_improvesCostAndSatisfiesAllConstraints() {
        CircuitBuilder b = new CircuitBuilder(
                "NE555 Blinker", BoardType.BROWN_PERFBOARD, 7000, 9000, 254);

        // Locked power connector on bottom edge + 8 movable parts
        b.addLocked("J1", "PWR 9V", BuiltInTemplates.CODE_CONN_TERMINAL_2P_508, 508, 7874, 0);
        b.addPart("U1", "NE555", BuiltInTemplates.CODE_IC_DIP_8);
        b.addPart("R1", "10k", BuiltInTemplates.CODE_RES_AXIAL_400MIL);
        b.addPart("R2", "47k", BuiltInTemplates.CODE_RES_AXIAL_400MIL);
        b.addPart("R3", "330R", BuiltInTemplates.CODE_RES_AXIAL_400MIL);
        b.addPart("C1", "10uF", BuiltInTemplates.CODE_CAP_ELEC_100MIL);
        b.addPart("C2", "100nF", BuiltInTemplates.CODE_CAP_CERAMIC_200MIL);
        b.addPart("C3", "10nF", BuiltInTemplates.CODE_CAP_CERAMIC_200MIL);
        b.addPart("LED1", "Red 5mm", BuiltInTemplates.CODE_LED_5MM_100MIL);

        b.addNet("VCC", NetType.POWER, 80.0,
                "J1:1", "U1:8", "U1:4", "R1:1", "C2:1");
        b.addNet("GND", NetType.GND, 80.0,
                "J1:2", "U1:1", "C1:2", "C2:2", "C3:2", "LED1:2");
        b.addNet("NET_DISCH", NetType.SIGNAL, 10.0,
                "U1:7", "R1:2", "R2:1");
        b.addNet("NET_TRIG", NetType.SENSITIVE, 5.0,
                "U1:2", "U1:6", "R2:2", "C1:1");
        b.addNet("NET_CTRL", NetType.SIGNAL, 1.0,
                "U1:5", "C3:1");
        b.addNet("NET_OUT", NetType.SIGNAL, 20.0,
                "U1:3", "R3:1");
        b.addNet("NET_LED", NetType.SIGNAL, 20.0,
                "R3:2", "LED1:1");

        PlacementResult result = runAndVerifyBenchmark("1. NE555 Blinker", b.build(), 1001L);
        assertEquals(new ComponentPose(b.idOf("J1"), 508, 7874, 0), result.findPose(b.idOf("J1")));
    }

    @Test
    public void benchmark2_lm7805Regulator_improvesCostAndSatisfiesAllConstraints() {
        CircuitBuilder b = new CircuitBuilder(
                "LM7805 Linear Regulator", BoardType.ETCHED_SINGLE, 7000, 6000, 254);

        // Locked DC input terminal on left edge; unlocked 5V output terminal pulled toward edge
        b.addLocked("J1", "DC IN 12V", BuiltInTemplates.CODE_CONN_TERMINAL_2P_508, 508, 2540, 90);
        b.addPart("J2", "OUT 5V", BuiltInTemplates.CODE_CONN_TERMINAL_2P_508);
        b.addPart("U1", "LM7805", BuiltInTemplates.CODE_REGULATOR_TO220);
        b.addPart("D1", "1N4007", BuiltInTemplates.CODE_DIODE_DO41_400MIL);
        b.addPart("C1", "470uF", BuiltInTemplates.CODE_CAP_ELEC_200MIL);
        b.addPart("C2", "100nF", BuiltInTemplates.CODE_CAP_CERAMIC_200MIL);
        b.addPart("C3", "100nF", BuiltInTemplates.CODE_CAP_CERAMIC_200MIL);
        b.addPart("C4", "100uF", BuiltInTemplates.CODE_CAP_ELEC_100MIL);
        b.addPart("R1", "470R", BuiltInTemplates.CODE_RES_AXIAL_400MIL);
        b.addPart("LED1", "Green 5mm", BuiltInTemplates.CODE_LED_5MM_100MIL);

        b.addNet("VIN_RAW", NetType.HIGH_CURRENT, 500.0,
                "J1:1", "D1:1");
        b.addNet("VIN_PROT", NetType.HIGH_CURRENT, 500.0,
                "D1:2", "C1:1", "C2:1", "U1:1");
        b.addNet("VOUT_5V", NetType.POWER, 500.0,
                "U1:3", "C3:1", "C4:1", "R1:1", "J2:1");
        b.addNet("GND", NetType.GND, 500.0,
                "J1:2", "C1:2", "C2:2", "U1:2", "C3:2", "C4:2", "LED1:2", "J2:2");
        b.addNet("NET_PWR_LED", NetType.SIGNAL, 10.0,
                "R1:2", "LED1:1");

        PlacementResult result = runAndVerifyBenchmark("2. LM7805 Regulator", b.build(), 2002L);
        assertEquals(new ComponentPose(b.idOf("J1"), 508, 2540, 90), result.findPose(b.idOf("J1")));
    }

    @Test
    public void benchmark3_transistorStage_improvesCostAndSatisfiesAllConstraints() {
        CircuitBuilder b = new CircuitBuilder(
                "TO-92 Transistor Stage", BoardType.GREEN_PERFBOARD, 7000, 9000, 254);

        // Locked 3-pin input/power header on top edge; unlocked 2-pin output header
        b.addLocked("J1", "PWR+IN", BuiltInTemplates.CODE_CONN_PLS_3, 508, 254, 0);
        b.addPart("J2", "OUT", BuiltInTemplates.CODE_CONN_PLS_2);
        b.addPart("Q1", "2N2222", BuiltInTemplates.CODE_TRANSISTOR_TO92);
        b.addPart("R1", "47k", BuiltInTemplates.CODE_RES_AXIAL_400MIL);
        b.addPart("R2", "10k", BuiltInTemplates.CODE_RES_AXIAL_400MIL);
        b.addPart("R3", "2.2k", BuiltInTemplates.CODE_RES_AXIAL_400MIL);
        b.addPart("R4", "470R", BuiltInTemplates.CODE_RES_AXIAL_400MIL);
        b.addPart("C1", "10uF", BuiltInTemplates.CODE_CAP_ELEC_100MIL);
        b.addPart("C2", "10uF", BuiltInTemplates.CODE_CAP_ELEC_100MIL);
        b.addPart("C3", "100nF", BuiltInTemplates.CODE_CAP_CERAMIC_200MIL);
        b.addPart("D1", "1N4007", BuiltInTemplates.CODE_DIODE_DO41_400MIL);

        b.addNet("VCC", NetType.POWER, 100.0,
                "J1:1", "R1:1", "R3:1", "C3:1", "D1:2");
        b.addNet("GND", NetType.GND, 100.0,
                "J1:3", "R2:2", "R4:2", "C3:2", "J2:2");
        b.addNet("SIG_IN", NetType.SENSITIVE, 5.0,
                "J1:2", "C1:1");
        b.addNet("NET_BASE", NetType.SENSITIVE, 5.0,
                "C1:2", "R1:2", "R2:1", "Q1:2");
        b.addNet("NET_COLL", NetType.SIGNAL, 50.0,
                "Q1:3", "R3:2", "C2:1", "D1:1");
        b.addNet("NET_EMIT", NetType.SIGNAL, 50.0,
                "Q1:1", "R4:1");
        b.addNet("SIG_OUT", NetType.SIGNAL, 20.0,
                "C2:2", "J2:1");

        PlacementResult result = runAndVerifyBenchmark("3. Transistor Stage (TO-92)", b.build(), 3003L);
        assertEquals(new ComponentPose(b.idOf("J1"), 508, 254, 0), result.findPose(b.idOf("J1")));
    }

    private PlacementResult runAndVerifyBenchmark(
            String label, ProjectWithDetails details, long seed) {
        PlacementConfig config = PlacementConfig.builder()
                .seed(seed)
                .build();

        PlacementResult result = placer.place(details, config, null);

        System.out.printf(
                Locale.US,
                "[BENCHMARK] %s | cost: %.2f -> %.2f (-%.1f%%) | wire: %.2fmm -> %.2fmm | "
                        + "jumpers: %d -> %d | tight: %d -> %d | connEdge: %.2fmm -> %.2fmm | "
                        + "iters=%d, elapsed=%dms%n",
                label,
                result.initialMetrics.totalCost,
                result.finalMetrics.totalCost,
                100.0 * (result.initialMetrics.totalCost - result.finalMetrics.totalCost)
                        / Math.max(1e-9, result.initialMetrics.totalCost),
                result.initialMetrics.totalWireLengthMm,
                result.finalMetrics.totalWireLengthMm,
                result.initialMetrics.estimatedJumpers,
                result.finalMetrics.estimatedJumpers,
                result.initialMetrics.tightClearancePairs,
                result.finalMetrics.tightClearancePairs,
                result.initialMetrics.connectorEdgeDistanceMm,
                result.finalMetrics.connectorEdgeDistanceMm,
                result.iterations,
                result.elapsedMs);

        assertTrue(label + " must be feasible", result.feasible);
        assertFalse(label + " must not be cancelled", result.cancelled);
        assertEquals(label + " must have 0 overlaps", 0, result.finalMetrics.overlapCount);
        assertTrue(label + " must strictly reduce totalCost: initial="
                        + result.initialMetrics.totalCost + ", final=" + result.finalMetrics.totalCost,
                result.finalMetrics.totalCost < result.initialMetrics.totalCost);

        int boardW = details.project.boardWidthUnits;
        int boardH = details.project.boardHeightUnits;
        int gridStep = details.project.gridStepUnits;

        for (ComponentWithPins cwp : details.getComponents()) {
            ComponentPose pose = result.findPose(cwp.component.id);
            assertNotNull("Missing pose for " + cwp.component.designator, pose);

            if (cwp.component.isLocked && cwp.component.isPlaced) {
                assertEquals(cwp.component.xUnits, pose.xUnits);
                assertEquals(cwp.component.yUnits, pose.yUnits);
                assertEquals(cwp.component.rotationDeg, pose.rotationDeg);
            } else {
                assertEquals("X must snap to grid for " + cwp.component.designator,
                        0, pose.xUnits % gridStep);
                assertEquals("Y must snap to grid for " + cwp.component.designator,
                        0, pose.yUnits % gridStep);
            }

            List<IntPoint> localPins = new ArrayList<>();
            for (PinInstanceEntity pin : cwp.getPins()) {
                localPins.add(new IntPoint(pin.dxUnits, pin.dyUnits));
            }
            assertTrue("Pins out of bounds for " + cwp.component.designator,
                    BoardGeometry.areAllPinsInsideBoard(
                            pose.xUnits, pose.yUnits, pose.rotationDeg, localPins, boardW, boardH));
            IntRect bounds = BoardGeometry.getComponentBounds(
                    pose.xUnits, pose.yUnits,
                    cwp.component.widthUnits, cwp.component.heightUnits,
                    pose.rotationDeg, localPins);
            assertTrue("Body bounds out of board for " + cwp.component.designator + ": " + bounds,
                    BoardGeometry.isRectInsideBoard(bounds, boardW, boardH));
        }

        return result;
    }

    /** Fluent helper constructing realistic {@link ProjectWithDetails} from {@link BuiltInTemplates}. */
    private static final class CircuitBuilder {
        private final ProjectEntity project;
        private final Map<String, ComponentWithPins> componentsByDesignator = new LinkedHashMap<>();
        private final List<NetWithPins> nets = new ArrayList<>();
        private long nextCompId = 1L;
        private long nextNetId = 100L;

        CircuitBuilder(String name, BoardType type, int wUnits, int hUnits, int gridStep) {
            this.project = new ProjectEntity(name, type, wUnits, hUnits, gridStep, 1L, 1L);
            this.project.id = 1L;
        }

        void addPart(String designator, String value, String templateCode) {
            BuiltInTemplates.TemplateSpec spec = SimulatedAnnealingPlacerTest.findTemplate(templateCode);
            long id = nextCompId++;
            ComponentWithPins cwp = SimulatedAnnealingPlacerTest.makeComponentWithPins(
                    id, designator, value, spec, 0, 0, 0, false, false);
            componentsByDesignator.put(designator, cwp);
        }

        void addLocked(
                String designator, String value, String templateCode, int x, int y, int rotDeg) {
            BuiltInTemplates.TemplateSpec spec = SimulatedAnnealingPlacerTest.findTemplate(templateCode);
            long id = nextCompId++;
            ComponentWithPins cwp = SimulatedAnnealingPlacerTest.makeComponentWithPins(
                    id, designator, value, spec, x, y, rotDeg, true, true);
            componentsByDesignator.put(designator, cwp);
        }

        void addNet(String name, NetType type, double currentMa, String... pinSpecs) {
            NetEntity net = new NetEntity(project.id, name, type, currentMa);
            net.id = nextNetId++;
            NetWithPins nwp = SimulatedAnnealingPlacerTest.wrapNet(net);

            for (String ref : pinSpecs) {
                String[] parts = ref.split(":");
                String des = parts[0];
                int pinNum = Integer.parseInt(parts[1]);
                ComponentWithPins cwp = componentsByDesignator.get(des);
                assertNotNull("Unknown component in net " + name + ": " + des, cwp);
                PinInstanceEntity targetPin = null;
                for (PinInstanceEntity pin : cwp.getPins()) {
                    if (pin.pinNumber == pinNum) {
                        targetPin = pin;
                        break;
                    }
                }
                assertNotNull("Unknown pin " + ref + " in net " + name, targetPin);
                targetPin.netId = net.id;
                nwp.pins.add(targetPin);
            }
            nets.add(nwp);
        }

        long idOf(String designator) {
            ComponentWithPins cwp = componentsByDesignator.get(designator);
            assertNotNull(cwp);
            return cwp.component.id;
        }

        ProjectWithDetails build() {
            ProjectWithDetails details = new ProjectWithDetails();
            details.project = project;
            details.components = new ArrayList<>(componentsByDesignator.values());
            details.nets = new ArrayList<>(nets);
            details.routeSegments = new ArrayList<>();
            return details;
        }
    }
}
