package com.sic.proto.domain.engineering;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.sic.proto.data.entity.ComponentInstanceEntity;
import com.sic.proto.data.entity.PinInstanceEntity;
import com.sic.proto.data.entity.ProjectEntity;
import com.sic.proto.data.entity.TemplatePinEntity;
import com.sic.proto.data.model.BoardType;
import com.sic.proto.data.model.ComponentWithPins;
import com.sic.proto.data.model.ProjectWithDetails;
import com.sic.proto.data.seed.BuiltInTemplates;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Unit tests for {@link ThermalAnalyzer}: resistor load parsing and >70% warning, TO-220 / TO-92
 * heatsink recommendations, and electrolytic capacitor thermal clearance (< 5 mm).
 */
public class ThermalAnalyzerTest {

    @Test
    public void parseResistanceOhms_handlesCommonNotationAndRussianUnits() {
        assertEquals(330.0, ThermalAnalyzer.parseResistanceOhms("330"), 1e-6);
        assertEquals(330.0, ThermalAnalyzer.parseResistanceOhms("330R"), 1e-6);
        assertEquals(330.0, ThermalAnalyzer.parseResistanceOhms("330 Ом"), 1e-6);
        assertEquals(4700.0, ThermalAnalyzer.parseResistanceOhms("4.7k"), 1e-6);
        assertEquals(4700.0, ThermalAnalyzer.parseResistanceOhms("4k7"), 1e-6);
        assertEquals(10000.0, ThermalAnalyzer.parseResistanceOhms("10 кОм"), 1e-6);
        assertEquals(1_000_000.0, ThermalAnalyzer.parseResistanceOhms("1M"), 1e-6);
        assertEquals(2_200_000.0, ThermalAnalyzer.parseResistanceOhms("2,2 МОм"), 1e-6);
        assertEquals(-1.0, ThermalAnalyzer.parseResistanceOhms("LM7805"), 1e-6);
    }

    @Test
    public void analyze_resistorLoadAbove70Percent_emitsResistorHighLoad() {
        // 100 Ohm, 0.25 W resistor with 45 mA -> P = 0.045^2 * 100 = 0.2025 W (81% > 70%)
        ComponentWithPins hotRes = buildPart(
                1L, "R1", "100R", BuiltInTemplates.CODE_RES_AXIAL_400MIL,
                1016, 1016, 0, true, 250.0, 0.25, 45.0);
        // 10k, 0.25 W resistor with 1 mA -> P = 0.01 W (4% <= 70%)
        ComponentWithPins coolRes = buildPart(
                2L, "R2", "10k", BuiltInTemplates.CODE_RES_AXIAL_400MIL,
                1016, 3048, 0, true, 250.0, 0.25, 1.0);

        ProjectWithDetails project = wrapProject(Arrays.asList(hotRes, coolRes));
        ThermalAnalyzer.ThermalResult result = ThermalAnalyzer.analyze(project, 5.0);

        assertTrue(hasFinding(result.findings, EngineeringFinding.Code.RESISTOR_HIGH_LOAD, "R1"));
        assertFalse(hasFinding(result.findings, EngineeringFinding.Code.RESISTOR_HIGH_LOAD, "R2"));
    }

    @Test
    public void analyze_to220AndTo92_emitHeatsinkRecommendedAboveThresholds() {
        // LM7805 (TO-220) with 12V supply -> 7V drop * 0.5A = 3.5 W > 1.0 W -> HEATSINK_RECOMMENDED
        ComponentWithPins regHot = buildPart(
                1L, "U1", "LM7805", BuiltInTemplates.CODE_REGULATOR_TO220,
                1016, 1016, 0, true, 35.0, 2.0, 500.0);
        // LM7805 with 100 mA -> 7V * 0.1A = 0.7 W <= 1.0 W -> OK
        ComponentWithPins regCool = buildPart(
                2L, "U2", "LM7805", BuiltInTemplates.CODE_REGULATOR_TO220,
                4064, 1016, 0, true, 35.0, 2.0, 100.0);
        // TO-92 with 80 mA at 12V -> 0.96 W > 0.5 W -> HEATSINK_RECOMMENDED
        ComponentWithPins qHot = buildPart(
                3L, "Q1", "2N2222", BuiltInTemplates.CODE_TRANSISTOR_TO92,
                1016, 4064, 0, true, 45.0, 0.5, 80.0);
        // TO-92 with 20 mA at 12V -> 0.24 W <= 0.5 W -> OK
        ComponentWithPins qCool = buildPart(
                4L, "Q2", "BC547", BuiltInTemplates.CODE_TRANSISTOR_TO92,
                4064, 4064, 0, true, 45.0, 0.5, 20.0);

        ProjectWithDetails project = wrapProject(Arrays.asList(regHot, regCool, qHot, qCool));
        ThermalAnalyzer.ThermalResult result = ThermalAnalyzer.analyze(project, 12.0);

        assertTrue(hasFinding(result.findings, EngineeringFinding.Code.HEATSINK_RECOMMENDED, "U1"));
        assertFalse(hasFinding(result.findings, EngineeringFinding.Code.HEATSINK_RECOMMENDED, "U2"));
        assertTrue(hasFinding(result.findings, EngineeringFinding.Code.HEATSINK_RECOMMENDED, "Q1"));
        assertFalse(hasFinding(result.findings, EngineeringFinding.Code.HEATSINK_RECOMMENDED, "Q2"));
    }

    @Test
    public void analyze_electrolyticCapNearHotRegulator_emitsThermalClearanceLow() {
        // Hot TO-220 at (1016, 1016): body [762..1778] x [762..1270]
        ComponentWithPins regHot = buildPart(
                1L, "U1", "LM7805", BuiltInTemplates.CODE_REGULATOR_TO220,
                1016, 1016, 0, true, 35.0, 2.0, 500.0);
        // Electrolytic cap C1 right next to U1 (edge gap = 254 units = 2.54 mm < 5.0 mm)
        ComponentWithPins closeCap = buildPart(
                2L, "C1", "470uF", BuiltInTemplates.CODE_CAP_ELEC_100MIL,
                1016, 1778, 0, true, 25.0, 0.0, 0.0);
        // Electrolytic cap C2 far away (edge gap > 20 mm)
        ComponentWithPins farCap = buildPart(
                3L, "C2", "100uF", BuiltInTemplates.CODE_CAP_ELEC_100MIL,
                5080, 5080, 0, true, 25.0, 0.0, 0.0);

        ProjectWithDetails project = wrapProject(Arrays.asList(regHot, closeCap, farCap));
        ThermalAnalyzer.ThermalResult result = ThermalAnalyzer.analyze(project, 12.0);

        assertTrue(hasFinding(result.findings, EngineeringFinding.Code.THERMAL_CLEARANCE_LOW, "C1"));
        assertFalse(hasFinding(result.findings, EngineeringFinding.Code.THERMAL_CLEARANCE_LOW, "C2"));
    }

    private static boolean hasFinding(
            List<EngineeringFinding> findings, EngineeringFinding.Code code, String target) {
        for (EngineeringFinding f : findings) {
            if (f.code == code && target.equals(f.target)) {
                return true;
            }
        }
        return false;
    }

    private static ProjectWithDetails wrapProject(List<ComponentWithPins> components) {
        ProjectWithDetails d = new ProjectWithDetails();
        d.project = new ProjectEntity("Thermal", BoardType.BROWN_PERFBOARD, 7000, 9000, 254, 1L, 1L);
        d.project.id = 1L;
        d.components = components;
        d.nets = Collections.emptyList();
        d.routeSegments = Collections.emptyList();
        return d;
    }

    static ComponentWithPins buildPart(
            long id, String des, String val, String templateCode,
            int x, int y, int rot, boolean placed,
            double ratedV, double ratedW, double currentMa) {
        Map<String, BuiltInTemplates.TemplateSpec> byCode = new HashMap<>();
        for (BuiltInTemplates.TemplateSpec spec : BuiltInTemplates.createAll()) {
            byCode.put(spec.template.code, spec);
        }
        BuiltInTemplates.TemplateSpec spec = byCode.get(templateCode);
        assertNotNull(spec);
        ComponentWithPins cwp = new ComponentWithPins();
        ComponentInstanceEntity comp = new ComponentInstanceEntity(
                1L, id, des, val,
                spec.template.widthUnits, spec.template.heightUnits, spec.template.bodyHeightUnits,
                x, y, rot, false, placed,
                ratedV, ratedW, currentMa, 0, false);
        comp.id = id;
        cwp.component = comp;
        cwp.template = spec.template;

        List<PinInstanceEntity> pins = new ArrayList<>();
        for (TemplatePinEntity tp : spec.pins) {
            PinInstanceEntity pi = new PinInstanceEntity(
                    id, tp.pinNumber, tp.pinName, tp.dxUnits, tp.dyUnits, tp.role, null);
            pi.id = id * 100L + tp.pinNumber;
            pins.add(pi);
        }
        cwp.pins = pins;
        return cwp;
    }
}
