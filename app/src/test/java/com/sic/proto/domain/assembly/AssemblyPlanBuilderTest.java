package com.sic.proto.domain.assembly;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.sic.proto.data.entity.ComponentInstanceEntity;
import com.sic.proto.data.entity.ComponentTemplateEntity;
import com.sic.proto.data.entity.NetEntity;
import com.sic.proto.data.entity.PinInstanceEntity;
import com.sic.proto.data.entity.ProjectEntity;
import com.sic.proto.data.entity.RouteSegmentEntity;
import com.sic.proto.data.model.BoardType;
import com.sic.proto.data.model.ComponentCategory;
import com.sic.proto.data.model.ComponentWithPins;
import com.sic.proto.data.model.NetType;
import com.sic.proto.data.model.NetWithPins;
import com.sic.proto.data.model.PinRole;
import com.sic.proto.data.model.ProjectWithDetails;
import com.sic.proto.data.model.RouteLayer;
import com.sic.proto.data.seed.BuiltInTemplates;
import com.sic.proto.domain.ai.TestCircuits;
import com.sic.proto.domain.export.ContinuityCheckBuilder;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class AssemblyPlanBuilderTest {

    private static final int STEP = 254;
    private long nextId = 1;

    private ProjectWithDetails project(BoardType type) {
        ProjectWithDetails d = new ProjectWithDetails();
        d.project = new ProjectEntity();
        d.project.id = 1;
        d.project.boardType = type;
        d.project.boardWidthUnits = 7000;
        d.project.boardHeightUnits = 9000;
        d.project.gridStepUnits = STEP;
        d.components = new ArrayList<>();
        d.nets = new ArrayList<>();
        d.routeSegments = new ArrayList<>();
        return d;
    }

    /** Two-pin part at grid (col, row); pin 2 is {@code span} steps to the right. */
    private ComponentWithPins part(ProjectWithDetails d, String designator,
            ComponentCategory category, int bodyHeight, boolean polarized, int col, int row,
            int span, PinRole role1, PinRole role2) {
        ComponentWithPins cwp = new ComponentWithPins();
        cwp.template = new ComponentTemplateEntity(designator, designator, category,
                span * STEP, STEP, bodyHeight, polarized, false, 0, 0);
        cwp.component = new ComponentInstanceEntity();
        cwp.component.id = nextId++;
        cwp.component.projectId = 1;
        cwp.component.designator = designator;
        cwp.component.valueLabel = "";
        cwp.component.widthUnits = span * STEP;
        cwp.component.heightUnits = STEP;
        cwp.component.bodyHeightUnits = bodyHeight;
        cwp.component.xUnits = col * STEP;
        cwp.component.yUnits = row * STEP;
        cwp.component.isPlaced = true;
        cwp.pins = new ArrayList<>();
        // Deliberately add pin 2 first: the builder must sort by pin number.
        cwp.pins.add(pin(cwp, 2, span * STEP, role2));
        cwp.pins.add(pin(cwp, 1, 0, role1));
        d.components.add(cwp);
        return cwp;
    }

    private PinInstanceEntity pin(ComponentWithPins cwp, int number, int dx, PinRole role) {
        PinInstanceEntity p = new PinInstanceEntity(cwp.component.id, number,
                String.valueOf(number), dx, 0, role, null);
        p.id = nextId++;
        return p;
    }

    private static PinInstanceEntity pinNo(ComponentWithPins cwp, int number) {
        for (PinInstanceEntity p : cwp.pins) {
            if (p.pinNumber == number) {
                return p;
            }
        }
        throw new AssertionError("no pin " + number);
    }

    private NetEntity net(ProjectWithDetails d, String name, NetType type,
            PinInstanceEntity... pins) {
        NetWithPins n = new NetWithPins();
        n.net = new NetEntity(1, name, type, 0);
        n.net.id = nextId++;
        n.pins = new ArrayList<>();
        for (PinInstanceEntity p : pins) {
            p.netId = n.net.id;
            n.pins.add(p);
        }
        d.nets.add(n);
        return n.net;
    }

    private RouteSegmentEntity segment(ProjectWithDetails d, NetEntity net, RouteLayer layer,
            int x1, int y1, int x2, int y2, boolean completed) {
        RouteSegmentEntity s = new RouteSegmentEntity(1, net.id, layer, x1, y1, x2, y2, 60,
                completed);
        s.id = nextId++;
        d.routeSegments.add(s);
        return s;
    }

    private static List<String> designators(List<AssemblyStep> steps) {
        List<String> out = new ArrayList<>();
        for (AssemblyStep s : steps) {
            if (s.kind == AssemblyStep.Kind.COMPONENT) {
                out.add(s.designator);
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ tests

    @Test
    public void tallTrimmerAndIrDiodesWaitForTheirHeight() {
        ProjectWithDetails d = new TestCircuits.Builder("IR", BoardType.BROWN_PERFBOARD, 7000, 9000)
                .part("D2", "", BuiltInTemplates.CODE_PHOTODIODE_IR_RX_5MM)
                .part("LED1", "", BuiltInTemplates.CODE_LED_IR_TX_5MM)
                .part("RV1", "10k", BuiltInTemplates.CODE_POT_TRIMPOT_RM065)
                .part("U1", "LM358", BuiltInTemplates.CODE_IC_DIP_8)
                .part("LDR1", "", BuiltInTemplates.CODE_LDR_5MM_100MIL)
                .part("ZD1", "5V1", BuiltInTemplates.CODE_DIODE_ZENER_DO41)
                .part("R1", "1k", BuiltInTemplates.CODE_RES_AXIAL_400MIL)
                .build();
        for (ComponentWithPins c : d.components) {
            c.component.isPlaced = true;
        }
        List<AssemblyStep> steps = AssemblyPlanBuilder.build(d);
        assertEquals(Arrays.asList("R1", "ZD1", "LDR1", "U1", "RV1", "D2", "LED1"),
                designators(steps));
        for (AssemblyStep s : steps) {
            if ("ZD1".equals(s.designator) || "D2".equals(s.designator)) {
                assertTrue(s.polarized);
                assertEquals(AssemblyStep.PolarityMark.ANODE, s.polarityMark);
            }
        }
    }

    @Test
    public void otherPartsAreMountedByHeight() {
        ProjectWithDetails d = new TestCircuits.Builder("K", BoardType.BROWN_PERFBOARD, 7000, 9000)
                .part("K1", "5V", BuiltInTemplates.CODE_RELAY_SRD_5PIN)
                .part("BZ1", "", BuiltInTemplates.CODE_BUZZER_ACTIVE_12MM)
                .part("DISP1", "", BuiltInTemplates.CODE_DISPLAY_7SEG_1DIGIT)
                .part("SW2", "", BuiltInTemplates.CODE_SWITCH_SLIDE_SPDT)
                .part("SW1", "", BuiltInTemplates.CODE_SWITCH_TACTILE_6MM)
                .part("U1", "ATmega328P", BuiltInTemplates.CODE_IC_DIP_28)
                .part("Y1", "16MHz", BuiltInTemplates.CODE_CRYSTAL_HC49S)
                .part("LED1", "", BuiltInTemplates.CODE_LED_5MM_100MIL)
                .part("R1", "1k", BuiltInTemplates.CODE_RES_AXIAL_400MIL)
                .build();
        for (ComponentWithPins c : d.components) {
            c.component.isPlaced = true;
        }
        List<AssemblyStep> steps = AssemblyPlanBuilder.build(d);
        assertEquals(Arrays.asList("R1", "Y1", "U1", "SW1", "SW2", "DISP1", "LED1", "BZ1", "K1"),
                designators(steps));
        for (AssemblyStep s : steps) {
            if ("BZ1".equals(s.designator)) {
                assertEquals(AssemblyStep.PolarityMark.PLUS, s.polarityMark);
            } else if ("DISP1".equals(s.designator)) {
                assertEquals(AssemblyStep.PolarityMark.PIN1, s.polarityMark);
            } else if ("K1".equals(s.designator)) {
                assertEquals(AssemblyStep.PolarityMark.NONE, s.polarityMark);
            }
        }
    }

    @Test
    public void emptyPlanWithoutPlacedParts() {
        ProjectWithDetails d = project(BoardType.BROWN_PERFBOARD);
        assertTrue(AssemblyPlanBuilder.build(d).isEmpty());
        part(d, "R1", ComponentCategory.RESISTOR, 250, false, 2, 2, 4, PinRole.PASSIVE,
                PinRole.PASSIVE).component.isPlaced = false;
        assertTrue(AssemblyPlanBuilder.build(d).isEmpty());
        assertEquals(0, AssemblyPlanBuilder.findInitialStepIndex(Collections.emptyList()));
    }

    @Test
    public void partsGoFromLowToHighThenNaturalDesignatorOrder() {
        ProjectWithDetails d = project(BoardType.BROWN_PERFBOARD);
        part(d, "J1", ComponentCategory.CONNECTOR, 1100, false, 2, 30, 1, PinRole.SIGNAL,
                PinRole.SIGNAL);
        part(d, "LED1", ComponentCategory.LED, 860, true, 10, 20, 1, PinRole.ANODE,
                PinRole.CATHODE);
        part(d, "C1", ComponentCategory.CAPACITOR, 1100, true, 10, 10, 1, PinRole.POWER_POS,
                PinRole.POWER_NEG);
        part(d, "C2", ComponentCategory.CAPACITOR, 500, false, 14, 10, 2, PinRole.PASSIVE,
                PinRole.PASSIVE);
        part(d, "U1", ComponentCategory.IC, 500, true, 4, 12, 3, PinRole.SIGNAL,
                PinRole.SIGNAL);
        part(d, "R10", ComponentCategory.RESISTOR, 250, false, 2, 2, 4, PinRole.PASSIVE,
                PinRole.PASSIVE);
        part(d, "R2", ComponentCategory.RESISTOR, 250, false, 2, 4, 4, PinRole.PASSIVE,
                PinRole.PASSIVE);
        part(d, "D1", ComponentCategory.DIODE, 300, true, 2, 6, 4, PinRole.ANODE,
                PinRole.CATHODE);
        part(d, "Q1", ComponentCategory.TRANSISTOR, 500, true, 20, 20, 2, PinRole.SIGNAL,
                PinRole.SIGNAL);

        List<AssemblyStep> steps = AssemblyPlanBuilder.build(d);
        // Resistors/diodes by height (R 2.5 mm before D 3 mm), R2 before R10; then IC;
        // capacitors low before high; transistor/LED by height; connector last.
        assertEquals(Arrays.asList("R2", "R10", "D1", "U1", "C2", "C1", "Q1", "LED1", "J1"),
                designators(steps));
        AssemblyStep last = steps.get(steps.size() - 1);
        assertEquals(AssemblyStep.Kind.FINAL_CHECK, last.kind);
        assertFalse(last.completed);
    }

    @Test
    public void componentStepHasSortedHoleLabelsAndPolarity() {
        ProjectWithDetails d = project(BoardType.GREEN_PERFBOARD);
        // LED anode at column D (index 3), row 4 (y index 3).
        part(d, "LED1", ComponentCategory.LED, 860, true, 3, 3, 1, PinRole.ANODE,
                PinRole.CATHODE);
        part(d, "R1", ComponentCategory.RESISTOR, 250, false, 3, 7, 4, PinRole.PASSIVE,
                PinRole.PASSIVE).component.valueLabel = "1k";
        part(d, "C1", ComponentCategory.CAPACITOR, 1100, true, 10, 10, 2, PinRole.POWER_POS,
                PinRole.POWER_NEG);

        List<AssemblyStep> steps = AssemblyPlanBuilder.build(d);
        AssemblyStep r1 = steps.get(0);
        assertEquals("R1", r1.designator);
        assertEquals("1k", r1.valueLabel);
        assertEquals("C7, G7", r1.holeLabels());
        assertFalse(r1.polarized);
        assertEquals(AssemblyStep.PolarityMark.NONE, r1.polarityMark);
        assertNull(r1.markerHole);

        AssemblyStep c1 = steps.get(1);
        assertEquals(AssemblyStep.PolarityMark.PLUS, c1.polarityMark);
        assertNotNull(c1.markerHole);
        assertEquals("J10", c1.markerHole.label);

        AssemblyStep led = steps.get(2);
        assertEquals("C3, D3", led.holeLabels());
        assertEquals(AssemblyStep.PolarityMark.ANODE, led.polarityMark);
        assertEquals("C3", led.markerHole.label);
    }

    @Test
    public void holeLabelsUseColumnLettersAndOneBasedRows() {
        // ADR-008: the first interior hole (one step in from the corner) is A1.
        assertEquals("A1", AssemblyPlanBuilder.holeLabel(STEP, STEP, STEP));
        assertEquals("D4", AssemblyPlanBuilder.holeLabel(4 * STEP, 4 * STEP, STEP));
        assertEquals("Z1", AssemblyPlanBuilder.holeLabel(26 * STEP, STEP, STEP));
        assertEquals("AA35", AssemblyPlanBuilder.holeLabel(27 * STEP, 35 * STEP, STEP));
        // The board corner itself has no hole; it clamps to A1 instead of failing.
        assertEquals("A1", AssemblyPlanBuilder.holeLabel(0, 0, STEP));
        // Etched grid 1.27 mm and rounding to the nearest hole.
        assertEquals("C2", AssemblyPlanBuilder.holeLabel(3 * 127 + 20, 2 * 127 - 20, 127));
    }

    @Test
    public void perfboardBottomNetsAreGroupedGndThenPowerThenSignals() {
        ProjectWithDetails d = project(BoardType.BROWN_PERFBOARD);
        ComponentWithPins j1 = part(d, "J1", ComponentCategory.CONNECTOR, 1100, false, 2, 30, 1,
                PinRole.SIGNAL, PinRole.SIGNAL);
        ComponentWithPins r1 = part(d, "R1", ComponentCategory.RESISTOR, 250, false, 2, 2, 4,
                PinRole.PASSIVE, PinRole.PASSIVE);
        ComponentWithPins u1 = part(d, "U1", ComponentCategory.IC, 500, true, 10, 10, 3,
                PinRole.SIGNAL, PinRole.SIGNAL);
        NetEntity out = net(d, "OUT", NetType.SIGNAL, pinNo(u1, 2), pinNo(r1, 2));
        NetEntity vcc = net(d, "VCC", NetType.POWER, pinNo(j1, 1), pinNo(r1, 1));
        NetEntity gnd = net(d, "GND", NetType.GND, pinNo(j1, 2), pinNo(u1, 1));
        segment(d, out, RouteLayer.BOTTOM, 0, 0, STEP, 0, true);
        segment(d, vcc, RouteLayer.BOTTOM, 0, 0, STEP, 0, true);
        segment(d, vcc, RouteLayer.BOTTOM, STEP, 0, 2 * STEP, 0, true);
        segment(d, gnd, RouteLayer.BOTTOM, 0, 0, STEP, 0, false);
        segment(d, gnd, RouteLayer.BOTTOM, STEP, 0, STEP, STEP, true);
        RouteSegmentEntity jumper = segment(d, vcc, RouteLayer.JUMPER, 2 * STEP, 3 * STEP,
                6 * STEP, 3 * STEP, false);

        List<AssemblyStep> steps = AssemblyPlanBuilder.build(d);
        // Phase 1: the jumper comes first.
        AssemblyStep first = steps.get(0);
        assertEquals(AssemblyStep.Kind.JUMPER, first.kind);
        assertEquals("VCC", first.netName);
        assertEquals(Collections.singletonList(jumper.id), first.segmentIds);
        assertEquals("B3, F3", first.holeLabels());

        List<AssemblyStep> bottom = new ArrayList<>();
        for (AssemblyStep s : steps) {
            if (s.kind == AssemblyStep.Kind.BOTTOM_NET) {
                bottom.add(s);
            }
        }
        assertEquals(3, bottom.size());
        assertEquals("GND", bottom.get(0).netName);
        assertEquals("VCC", bottom.get(1).netName);
        assertEquals("OUT", bottom.get(2).netName);
        assertEquals(Arrays.asList("J1:2", "U1:1"), bottom.get(0).pinLabels);
        assertEquals(2, bottom.get(0).segmentIds.size());
        assertFalse("one GND segment is not soldered yet", bottom.get(0).completed);
        assertTrue(bottom.get(1).completed);
        // Phase order: jumper, 3 parts, 3 nets, final check.
        assertEquals(8, steps.size());
        assertEquals(AssemblyStep.Kind.BOTTOM_NET, steps.get(4).kind);
        AssemblyStep fin = steps.get(7);
        assertEquals(AssemblyStep.Kind.FINAL_CHECK, fin.kind);
        assertTrue("VCC vs GND short check",
                fin.checks.get(0).type == ContinuityCheckBuilder.CheckType.SHORT_CIRCUIT);
    }

    @Test
    public void etchedBoardSkipsBottomSolderingButKeepsJumpers() {
        ProjectWithDetails d = project(BoardType.ETCHED_SINGLE);
        ComponentWithPins r1 = part(d, "R1", ComponentCategory.RESISTOR, 250, false, 2, 2, 4,
                PinRole.PASSIVE, PinRole.PASSIVE);
        ComponentWithPins r2 = part(d, "R2", ComponentCategory.RESISTOR, 250, false, 2, 6, 4,
                PinRole.PASSIVE, PinRole.PASSIVE);
        NetEntity n = net(d, "N1", NetType.SIGNAL, pinNo(r1, 2), pinNo(r2, 2));
        segment(d, n, RouteLayer.BOTTOM, 6 * STEP, 2 * STEP, 6 * STEP, 6 * STEP, false);
        segment(d, n, RouteLayer.JUMPER, 2 * STEP, 3 * STEP, 2 * STEP, 5 * STEP, false);

        List<AssemblyStep> steps = AssemblyPlanBuilder.build(d);
        for (AssemblyStep s : steps) {
            assertFalse(s.kind == AssemblyStep.Kind.BOTTOM_NET);
        }
        assertEquals(AssemblyStep.Kind.JUMPER, steps.get(0).kind);
        assertEquals(4, steps.size()); // jumper, R1, R2, final check
    }

    @Test
    public void initialStepIsFirstUnfinishedOrFinalCheck() {
        ProjectWithDetails d = project(BoardType.BROWN_PERFBOARD);
        ComponentWithPins r1 = part(d, "R1", ComponentCategory.RESISTOR, 250, false, 2, 2, 4,
                PinRole.PASSIVE, PinRole.PASSIVE);
        ComponentWithPins r2 = part(d, "R2", ComponentCategory.RESISTOR, 250, false, 2, 6, 4,
                PinRole.PASSIVE, PinRole.PASSIVE);
        ComponentWithPins c1 = part(d, "C1", ComponentCategory.CAPACITOR, 500, false, 2, 10, 2,
                PinRole.PASSIVE, PinRole.PASSIVE);

        assertEquals(0, AssemblyPlanBuilder.findInitialStepIndex(AssemblyPlanBuilder.build(d)));
        r1.component.isAssembled = true;
        List<AssemblyStep> steps = AssemblyPlanBuilder.build(d);
        assertTrue(steps.get(0).completed);
        assertEquals(1, AssemblyPlanBuilder.findInitialStepIndex(steps));
        r2.component.isAssembled = true;
        c1.component.isAssembled = true;
        steps = AssemblyPlanBuilder.build(d);
        assertEquals("all parts done → final check", steps.size() - 1,
                AssemblyPlanBuilder.findInitialStepIndex(steps));
    }

    @Test
    public void naturalDesignatorComparison() {
        assertTrue(AssemblyPlanBuilder.compareNatural("R2", "R10") < 0);
        assertTrue(AssemblyPlanBuilder.compareNatural("r10", "R2") > 0);
        assertTrue(AssemblyPlanBuilder.compareNatural("LED1", "LED01") == 0
                || AssemblyPlanBuilder.compareNatural("LED1", "LED01") < 0);
        assertTrue(AssemblyPlanBuilder.compareNatural("C1", "R1") < 0);
        assertEquals(0, AssemblyPlanBuilder.compareNatural("U3", "U3"));
    }
}
