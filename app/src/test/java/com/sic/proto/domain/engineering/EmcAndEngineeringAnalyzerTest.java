package com.sic.proto.domain.engineering;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.sic.proto.data.entity.NetEntity;
import com.sic.proto.data.entity.ProjectEntity;
import com.sic.proto.data.model.BoardType;
import com.sic.proto.data.model.ComponentWithPins;
import com.sic.proto.data.model.NetType;
import com.sic.proto.data.model.NetWithPins;
import com.sic.proto.data.model.ProjectWithDetails;
import com.sic.proto.data.model.RouteLayer;
import com.sic.proto.data.seed.BuiltInTemplates;
import com.sic.proto.domain.routing.RoutedSegment;
import com.sic.proto.domain.routing.RoutingResult;
import com.sic.proto.domain.routing.WireLengthEstimate;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Unit tests for {@link EmcRuleChecker}, {@link PolarityAndVoltageChecker}, and the unified
 * {@link EngineeringAnalyzer} facade.
 */
public class EmcAndEngineeringAnalyzerTest {

    @Test
    public void emc_decouplingCapacitor_missingVsWithin5mm() {
        ComponentWithPins ic = ThermalAnalyzerTest.buildPart(
                1L, "U1", "NE555", BuiltInTemplates.CODE_IC_DIP_8,
                1016, 1016, 0, true, 16.0, 0.5, 10.0);

        NetEntity vcc = net(10L, "VCC", NetType.POWER, 50.0);
        NetEntity gnd = net(11L, "GND", NetType.GND, 50.0);
        ic.pins.get(7).netId = vcc.id;
        ic.pins.get(0).netId = gnd.id;

        // Case 1: No decoupling capacitor -> MISSING_DECOUPLING_CAP
        ProjectWithDetails noCap = project(Collections.singletonList(ic), Arrays.asList(vcc, gnd));
        List<EngineeringFinding> findingsNoCap = EmcRuleChecker.check(noCap, null);
        assertTrue(containsCode(findingsNoCap, EngineeringFinding.Code.MISSING_DECOUPLING_CAP));

        // Case 2: Decoupling cap 30 mm away (> 15 mm) -> still MISSING_DECOUPLING_CAP
        ComponentWithPins farCap = ThermalAnalyzerTest.buildPart(
                2L, "C1", "100nF", BuiltInTemplates.CODE_CAP_CERAMIC_200MIL,
                5080, 5080, 0, true, 50.0, 0.0, 0.0);
        farCap.pins.get(0).netId = vcc.id;
        farCap.pins.get(1).netId = gnd.id;
        ProjectWithDetails farProject = project(Arrays.asList(ic, farCap), Arrays.asList(vcc, gnd));
        assertTrue(containsCode(
                EmcRuleChecker.check(farProject, null),
                EngineeringFinding.Code.MISSING_DECOUPLING_CAP));

        // Case 3: Decoupling cap ~5 mm away (508 units from IC right edge) -> cleared!
        ComponentWithPins nearCap = ThermalAnalyzerTest.buildPart(
                3L, "C2", "100nF", BuiltInTemplates.CODE_CAP_CERAMIC_200MIL,
                2286, 1016, 0, true, 50.0, 0.0, 0.0);
        nearCap.pins.get(0).netId = vcc.id;
        nearCap.pins.get(1).netId = gnd.id;
        ProjectWithDetails nearProject = project(Arrays.asList(ic, nearCap), Arrays.asList(vcc, gnd));
        assertFalse(containsCode(
                EmcRuleChecker.check(nearProject, null),
                EngineeringFinding.Code.MISSING_DECOUPLING_CAP));
    }

    @Test
    public void emc_sensitiveNetTooLongAndNearHighCurrent() {
        ComponentWithPins r1 = ThermalAnalyzerTest.buildPart(
                1L, "R1", "10k", BuiltInTemplates.CODE_RES_AXIAL_400MIL,
                508, 1016, 0, true, 250.0, 0.25, 1.0);
        ComponentWithPins r2 = ThermalAnalyzerTest.buildPart(
                2L, "R2", "10k", BuiltInTemplates.CODE_RES_AXIAL_400MIL,
                5588, 1016, 0, true, 250.0, 0.25, 1.0);
        ComponentWithPins j1 = ThermalAnalyzerTest.buildPart(
                3L, "J1", "PWR", BuiltInTemplates.CODE_CONN_PLS_2,
                508, 1270, 0, true, 250.0, 0.0, 0.0);
        ComponentWithPins j2 = ThermalAnalyzerTest.buildPart(
                4L, "J2", "LOAD", BuiltInTemplates.CODE_CONN_PLS_2,
                5588, 1270, 0, true, 250.0, 0.0, 0.0);

        NetEntity sensNet = net(10L, "SIG_MIC", NetType.SENSITIVE, 2.0);
        NetEntity hcNet = net(11L, "MOTOR_PWR", NetType.HIGH_CURRENT, 1500.0);

        r1.pins.get(0).netId = sensNet.id;
        r2.pins.get(0).netId = sensNet.id;
        j1.pins.get(0).netId = hcNet.id;
        j2.pins.get(0).netId = hcNet.id;

        ProjectWithDetails p = project(
                Arrays.asList(r1, r2, j1, j2), Arrays.asList(sensNet, hcNet));

        // Provide routed parallel segments 2.54 mm apart (254 < 500) and 55 mm long (> 50 mm)
        RoutingResult routing = new RoutingResult(
                Arrays.asList(
                        new RoutedSegment(sensNet.id, RouteLayer.BOTTOM, 508, 1016, 6008, 1016, 40),
                        new RoutedSegment(hcNet.id, RouteLayer.BOTTOM, 508, 1270, 6008, 1270, 53)),
                Arrays.asList(
                        new WireLengthEstimate(sensNet.id, "SIG_MIC", 55.0, 0.0, 12.0, 72.5, 0, 0),
                        new WireLengthEstimate(hcNet.id, "MOTOR_PWR", 55.0, 0.0, 12.0, 72.5, 0, 0)),
                0, 110.0, 145.0, 0, true);

        List<EngineeringFinding> findings = EmcRuleChecker.check(p, routing);
        assertTrue(containsCode(findings, EngineeringFinding.Code.SENSITIVE_NET_TOO_LONG));
        assertTrue(containsCode(findings, EngineeringFinding.Code.SENSITIVE_NEAR_HIGH_CURRENT));
    }

    @Test
    public void polarityAndVoltage_detectsReverseLedAndCapAndVoltageViolations() {
        NetEntity vcc = net(10L, "VCC", NetType.POWER, 100.0);
        NetEntity gnd = net(11L, "GND", NetType.GND, 100.0);

        // 1. Reversed LED: Anode (pin 1) -> GND, Cathode (pin 2) -> VCC
        ComponentWithPins reversedLed = ThermalAnalyzerTest.buildPart(
                1L, "LED1", "Red", BuiltInTemplates.CODE_LED_5MM_100MIL,
                1016, 1016, 0, true, 5.0, 0.06, 20.0);
        reversedLed.pins.get(0).netId = gnd.id;
        reversedLed.pins.get(1).netId = vcc.id;

        // 2. Reversed electrolytic cap: + (pin 1) -> GND, - (pin 2) -> VCC, rated 10V (< 12V supply!)
        ComponentWithPins badCap = ThermalAnalyzerTest.buildPart(
                2L, "C1", "100uF", BuiltInTemplates.CODE_CAP_ELEC_100MIL,
                2540, 1016, 0, true, 10.0, 0.0, 0.0);
        badCap.pins.get(0).netId = gnd.id;
        badCap.pins.get(1).netId = vcc.id;

        // 3. Correctly oriented electrolytic cap with low voltage margin (13V on 12V supply -> < 14.4V)
        ComponentWithPins tightMarginCap = ThermalAnalyzerTest.buildPart(
                3L, "C2", "220uF", BuiltInTemplates.CODE_CAP_ELEC_100MIL,
                4064, 1016, 0, true, 13.0, 0.0, 0.0);
        tightMarginCap.pins.get(0).netId = vcc.id;
        tightMarginCap.pins.get(1).netId = gnd.id;

        // 4. Correctly oriented electrolytic cap with safe voltage rating (25V on 12V supply)
        ComponentWithPins safeCap = ThermalAnalyzerTest.buildPart(
                4L, "C3", "470uF", BuiltInTemplates.CODE_CAP_ELEC_200MIL,
                5080, 1016, 0, true, 25.0, 0.0, 0.0);
        safeCap.pins.get(0).netId = vcc.id;
        safeCap.pins.get(1).netId = gnd.id;

        ProjectWithDetails p = project(
                Arrays.asList(reversedLed, badCap, tightMarginCap, safeCap),
                Arrays.asList(vcc, gnd));

        EngineeringReport report = EngineeringAnalyzer.analyze(p, null, 12.0);

        assertTrue(report.hasErrors());
        assertEquals(2, report.netCurrentSpecs.size());
        assertTrue(hasFinding(report.findings, EngineeringFinding.Code.REVERSE_POLARITY, "LED1"));
        assertTrue(hasFinding(report.findings, EngineeringFinding.Code.REVERSE_POLARITY, "C1"));
        assertFalse(hasFinding(report.findings, EngineeringFinding.Code.REVERSE_POLARITY, "C2"));
        assertFalse(hasFinding(report.findings, EngineeringFinding.Code.REVERSE_POLARITY, "C3"));

        assertTrue(hasFinding(report.findings, EngineeringFinding.Code.VOLTAGE_EXCEEDED, "C1"));
        assertTrue(hasFinding(
                report.findings, EngineeringFinding.Code.ELECTROLYTIC_VOLTAGE_MARGIN_LOW, "C2"));
        assertFalse(hasFinding(report.findings, EngineeringFinding.Code.VOLTAGE_EXCEEDED, "C3"));
        assertFalse(hasFinding(
                report.findings, EngineeringFinding.Code.ELECTROLYTIC_VOLTAGE_MARGIN_LOW, "C3"));

        // Errors must be sorted before warnings in EngineeringReport
        boolean seenWarning = false;
        for (EngineeringFinding f : report.findings) {
            if (f.severity == EngineeringFinding.Severity.WARNING) {
                seenWarning = true;
            }
            if (seenWarning) {
                assertFalse("ERROR must never appear after WARNING in report",
                        f.severity == EngineeringFinding.Severity.ERROR);
            }
        }
    }

    @Test
    public void polarity_reverseBiasIsNormalOnlyForZenerAndPhotodiode() {
        NetEntity vcc = net(10L, "VCC", NetType.POWER, 100.0);
        NetEntity gnd = net(11L, "GND", NetType.GND, 100.0);
        String[] codes = {BuiltInTemplates.CODE_DIODE_ZENER_DO41,
                BuiltInTemplates.CODE_PHOTODIODE_IR_RX_5MM, BuiltInTemplates.CODE_LED_IR_TX_5MM,
                BuiltInTemplates.CODE_DIODE_DO41_400MIL};
        List<ComponentWithPins> parts = new ArrayList<>();
        for (int i = 0; i < codes.length; i++) {
            // Anode to GND, cathode to VCC.
            ComponentWithPins part = ThermalAnalyzerTest.buildPart(i + 1L, "D" + (i + 1), "",
                    codes[i], 1016, 1016 * (i + 1), 0, true, 30.0, 0.1, 0.0);
            part.pins.get(0).netId = gnd.id;
            part.pins.get(1).netId = vcc.id;
            parts.add(part);
        }
        List<EngineeringFinding> found = PolarityAndVoltageChecker.check(
                project(parts, Arrays.asList(vcc, gnd)), 12.0);

        assertFalse(hasFinding(found, EngineeringFinding.Code.REVERSE_POLARITY, "D1"));
        assertFalse(hasFinding(found, EngineeringFinding.Code.REVERSE_POLARITY, "D2"));
        assertTrue(hasFinding(found, EngineeringFinding.Code.REVERSE_POLARITY, "D3"));
        assertTrue(hasFinding(found, EngineeringFinding.Code.REVERSE_POLARITY, "D4"));
        assertEquals("nothing else is wrong", 2, found.size());

        // The voltage rating is still checked for them.
        found = PolarityAndVoltageChecker.check(project(parts, Arrays.asList(vcc, gnd)), 40.0);
        assertTrue(hasFinding(found, EngineeringFinding.Code.VOLTAGE_EXCEEDED, "D2"));
    }

    private static NetEntity net(long id, String name, NetType type, double currentMa) {
        NetEntity n = new NetEntity(1L, name, type, currentMa);
        n.id = id;
        return n;
    }

    private static ProjectWithDetails project(
            List<ComponentWithPins> components, List<NetEntity> nets) {
        ProjectWithDetails d = new ProjectWithDetails();
        d.project = new ProjectEntity("EngTest", BoardType.BROWN_PERFBOARD, 7000, 9000, 254, 1L, 1L);
        d.project.id = 1L;
        d.components = components;
        List<NetWithPins> netList = new ArrayList<>();
        for (NetEntity n : nets) {
            NetWithPins nwp = new NetWithPins();
            nwp.net = n;
            nwp.pins = new ArrayList<>();
            netList.add(nwp);
        }
        d.nets = netList;
        d.routeSegments = Collections.emptyList();
        return d;
    }

    private static boolean containsCode(
            List<EngineeringFinding> findings, EngineeringFinding.Code code) {
        for (EngineeringFinding f : findings) {
            if (f.code == code) {
                return true;
            }
        }
        return false;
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
}
