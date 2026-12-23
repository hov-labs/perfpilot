package com.sic.proto.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.sic.proto.data.entity.ComponentInstanceEntity;
import com.sic.proto.data.entity.ComponentTemplateEntity;
import com.sic.proto.data.entity.NetEntity;
import com.sic.proto.data.entity.PinInstanceEntity;
import com.sic.proto.data.model.BoardType;
import com.sic.proto.data.model.ComponentCategory;
import com.sic.proto.data.model.ComponentWithPins;
import com.sic.proto.data.model.NetType;
import com.sic.proto.data.model.NetWithPins;
import com.sic.proto.data.model.PinRole;
import com.sic.proto.data.model.ProjectWithDetails;
import com.sic.proto.data.seed.BuiltInTemplates;
import com.sic.proto.domain.ai.TestCircuits;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class SchematicValidatorTest {

    private ProjectWithDetails project;
    private long nextId;

    @Before
    public void setUp() {
        project = new ProjectWithDetails();
        project.components = new ArrayList<>();
        project.nets = new ArrayList<>();
        nextId = 1;
    }

    // ---------------------------------------------------------------- builders

    private NetEntity net(String name, NetType type) {
        NetEntity net = new NetEntity(1, name, type, 0);
        net.id = nextId++;
        NetWithPins nwp = new NetWithPins();
        nwp.net = net;
        nwp.pins = new ArrayList<>();
        project.nets.add(nwp);
        return net;
    }

    /** Adds a component; {@code pins} are pairs of (role, net or null). */
    private ComponentWithPins component(String designator, ComponentCategory category,
            Object... pins) {
        ComponentWithPins cwp = new ComponentWithPins();
        cwp.component = new ComponentInstanceEntity();
        cwp.component.id = nextId++;
        cwp.component.designator = designator;
        cwp.template = new ComponentTemplateEntity(
                "T", "T", category, 254, 254, 100, false, false, 0, 0);
        cwp.pins = new ArrayList<>();
        for (int i = 0; i < pins.length; i += 2) {
            NetEntity net = (NetEntity) pins[i + 1];
            PinInstanceEntity pin = new PinInstanceEntity(cwp.component.id, i / 2 + 1,
                    String.valueOf(i / 2 + 1), 0, 0, (PinRole) pins[i],
                    net != null ? net.id : null);
            pin.id = nextId++;
            cwp.pins.add(pin);
        }
        project.components.add(cwp);
        return cwp;
    }

    private List<ValidationIssue> issues(ValidationIssue.Code code) {
        List<ValidationIssue> result = new ArrayList<>();
        for (ValidationIssue issue : SchematicValidator.validate(project)) {
            if (issue.code == code) {
                result.add(issue);
            }
        }
        return result;
    }

    // ---------------------------------------------------------------- tests

    @Test
    public void emptyOrNullProjectHasNoIssues() {
        assertTrue(SchematicValidator.validate(project).isEmpty());
        assertTrue(SchematicValidator.validate(null).isEmpty());
    }

    @Test
    public void reportsUnconnectedPin() {
        NetEntity a = net("A", NetType.SIGNAL);
        NetEntity b = net("B", NetType.SIGNAL);
        component("R1", ComponentCategory.RESISTOR, PinRole.PASSIVE, a, PinRole.PASSIVE, null);
        component("R2", ComponentCategory.RESISTOR, PinRole.PASSIVE, a, PinRole.PASSIVE, b);
        component("R3", ComponentCategory.RESISTOR, PinRole.PASSIVE, b, PinRole.PASSIVE, a);

        List<ValidationIssue> found = issues(ValidationIssue.Code.UNCONNECTED_PIN);
        assertEquals(1, found.size());
        assertEquals(ValidationIssue.Severity.WARNING, found.get(0).severity);
        assertEquals("R1", found.get(0).params.get(0));
        assertEquals("2", found.get(0).params.get(1));
    }

    @Test
    public void pinPointingToMissingNetCountsAsUnconnected() {
        ComponentWithPins r1 = component("R1", ComponentCategory.RESISTOR,
                PinRole.PASSIVE, null, PinRole.PASSIVE, null);
        r1.pins.get(0).netId = 999L;
        assertEquals(2, issues(ValidationIssue.Code.UNCONNECTED_PIN).size());
    }

    @Test
    public void reportsNetWithFewerThanTwoPins() {
        NetEntity lonely = net("OUT", NetType.SIGNAL);
        NetEntity empty = net("SPARE", NetType.SIGNAL);
        NetEntity ok = net("A", NetType.SIGNAL);
        component("R1", ComponentCategory.RESISTOR, PinRole.PASSIVE, lonely, PinRole.PASSIVE, ok);
        component("R2", ComponentCategory.RESISTOR, PinRole.PASSIVE, ok, PinRole.PASSIVE, ok);

        List<ValidationIssue> found = issues(ValidationIssue.Code.SINGLE_PIN_NET);
        assertEquals(2, found.size());
        assertEquals("OUT", found.get(0).params.get(0));
        assertEquals("1", found.get(0).params.get(1));
        assertEquals("SPARE", found.get(1).params.get(0));
        assertEquals("0", found.get(1).params.get(1));
        assertTrue(empty.id > 0);
    }

    @Test
    public void reportsShortBetweenPowerPosAndPowerNegInOneNet() {
        NetEntity n = net("N1", NetType.SIGNAL);
        component("C1", ComponentCategory.CAPACITOR, PinRole.POWER_POS, n, PinRole.POWER_NEG, n);

        List<ValidationIssue> found = issues(ValidationIssue.Code.POWER_GROUND_SHORT);
        assertEquals(1, found.size());
        assertEquals(ValidationIssue.Severity.ERROR, found.get(0).severity);
        assertEquals("N1", found.get(0).params.get(0));
        // Errors are listed before warnings.
        assertEquals(ValidationIssue.Severity.ERROR,
                SchematicValidator.validate(project).get(0).severity);
    }

    @Test
    public void reportsNegativePinInPowerNetAndPositivePinInGroundNet() {
        NetEntity vcc = net("VCC", NetType.POWER);
        NetEntity gnd = net("GND", NetType.GND);
        // Electrolytic capacitor mounted backwards.
        component("C1", ComponentCategory.CAPACITOR, PinRole.POWER_POS, gnd, PinRole.POWER_NEG, vcc);
        assertEquals(2, issues(ValidationIssue.Code.POWER_GROUND_SHORT).size());
    }

    @Test
    public void correctlyOrientedCapacitorAndPassivesAreNotShorts() {
        NetEntity vcc = net("VCC", NetType.POWER);
        NetEntity gnd = net("GND", NetType.GND);
        component("C1", ComponentCategory.CAPACITOR, PinRole.POWER_POS, vcc, PinRole.POWER_NEG, gnd);
        component("R1", ComponentCategory.RESISTOR, PinRole.PASSIVE, vcc, PinRole.PASSIVE, gnd);
        assertTrue(issues(ValidationIssue.Code.POWER_GROUND_SHORT).isEmpty());
    }

    @Test
    public void ledDirectlyBetweenPowerAndGroundIsReported() {
        NetEntity vcc = net("VCC", NetType.POWER);
        NetEntity gnd = net("GND", NetType.GND);
        component("LED1", ComponentCategory.LED, PinRole.ANODE, vcc, PinRole.CATHODE, gnd);
        component("J1", ComponentCategory.CONNECTOR, PinRole.SIGNAL, vcc, PinRole.SIGNAL, gnd);

        List<ValidationIssue> found = issues(ValidationIssue.Code.LED_NO_RESISTOR);
        assertEquals(1, found.size());
        assertEquals(ValidationIssue.Severity.WARNING, found.get(0).severity);
        assertEquals("LED1", found.get(0).params.get(0));
        assertEquals("VCC", found.get(0).params.get(1));
        assertEquals("GND", found.get(0).params.get(2));
    }

    @Test
    public void ledThroughResistorIsNotReported() {
        NetEntity vcc = net("VCC", NetType.POWER);
        NetEntity gnd = net("GND", NetType.GND);
        NetEntity mid = net("LED_A", NetType.SIGNAL);
        component("R1", ComponentCategory.RESISTOR, PinRole.PASSIVE, vcc, PinRole.PASSIVE, mid);
        component("LED1", ComponentCategory.LED, PinRole.ANODE, mid, PinRole.CATHODE, gnd);
        component("J1", ComponentCategory.CONNECTOR, PinRole.SIGNAL, vcc, PinRole.SIGNAL, gnd);

        assertTrue(issues(ValidationIssue.Code.LED_NO_RESISTOR).isEmpty());
        assertTrue(SchematicValidator.validate(project).isEmpty());
    }

    @Test
    public void reverseBiasedZenerAndPhotodiodeAreFine() {
        // Zener as a 5.1 V reference behind R1; the photodiode's cathode sits right on the plus.
        ProjectWithDetails p = new TestCircuits.Builder("Zener", BoardType.BROWN_PERFBOARD, 7000, 9000)
                .part("J1", "9V", BuiltInTemplates.CODE_CONN_PLS_2)
                .part("R1", "470", BuiltInTemplates.CODE_RES_AXIAL_400MIL)
                .part("ZD1", "5V1", BuiltInTemplates.CODE_DIODE_ZENER_DO41)
                .part("ZD2", "12V", BuiltInTemplates.CODE_DIODE_ZENER_DO41)
                .part("D1", "", BuiltInTemplates.CODE_PHOTODIODE_IR_RX_5MM)
                .net("VCC", NetType.POWER, 50, "J1:1", "R1:1", "ZD2:2", "D1:2")
                .net("REF", NetType.SIGNAL, 5, "R1:2", "ZD1:2")
                .net("GND", NetType.GND, 50, "J1:2", "ZD1:1", "ZD2:1", "D1:1")
                .build();
        assertEquals(Collections.emptyList(), SchematicValidator.validate(p));
    }

    @Test
    public void irLedNeedsAResistorLikeAnyLed() {
        ProjectWithDetails p = new TestCircuits.Builder("IR", BoardType.BROWN_PERFBOARD, 7000, 9000)
                .part("J1", "5V", BuiltInTemplates.CODE_CONN_PLS_2)
                .part("R1", "100", BuiltInTemplates.CODE_RES_AXIAL_400MIL)
                .part("LED1", "", BuiltInTemplates.CODE_LED_IR_TX_5MM)
                .part("LED2", "", BuiltInTemplates.CODE_LED_IR_TX_5MM)
                .net("VCC", NetType.POWER, 50, "J1:1", "R1:1", "LED2:1")
                .net("A", NetType.SIGNAL, 20, "R1:2", "LED1:1")
                .net("GND", NetType.GND, 50, "J1:2", "LED1:2", "LED2:2")
                .build();
        List<ValidationIssue> found = SchematicValidator.validate(p);
        assertEquals(1, found.size());
        assertEquals(ValidationIssue.Code.LED_NO_RESISTOR, found.get(0).code);
        assertEquals("LED2", found.get(0).params.get(0));
    }

    @Test
    public void trimmerAndPhotoresistorAreCheckedLikeResistors() {
        ProjectWithDetails p = new TestCircuits.Builder("LDR", BoardType.BROWN_PERFBOARD, 7000, 9000)
                .part("J1", "5V", BuiltInTemplates.CODE_CONN_PLS_2)
                .part("RV1", "10k", BuiltInTemplates.CODE_POT_TRIMPOT_RM065)
                .part("RV2", "10k", BuiltInTemplates.CODE_POT_TRIMPOT_RM065)
                .part("LDR1", "GL5539", BuiltInTemplates.CODE_LDR_5MM_100MIL)
                .net("VCC", NetType.POWER, 50, "J1:1", "RV1:1", "RV2:1", "LDR1:1")
                .net("SENSE", NetType.SENSITIVE, 1, "RV1:2", "LDR1:2")
                .net("GND", NetType.GND, 50, "J1:2", "RV1:3", "RV2:3")
                .build();
        List<ValidationIssue> found = SchematicValidator.validate(p);
        assertEquals("only RV2's wiper hangs in the air", 1, found.size());
        assertEquals(ValidationIssue.Code.UNCONNECTED_PIN, found.get(0).code);
        assertEquals(Arrays.asList("RV2", "2 (Wiper)"), found.get(0).params);
    }

    @Test
    public void pinLabelShowsNameOnlyWhenDifferentFromNumber() {
        PinInstanceEntity numbered = new PinInstanceEntity(1, 3, "3", 0, 0, PinRole.SIGNAL, null);
        PinInstanceEntity named = new PinInstanceEntity(1, 8, "VCC", 0, 0, PinRole.SIGNAL, null);
        assertEquals("3", SchematicValidator.pinLabel(numbered));
        assertEquals("8 (VCC)", SchematicValidator.pinLabel(named));
    }
}
