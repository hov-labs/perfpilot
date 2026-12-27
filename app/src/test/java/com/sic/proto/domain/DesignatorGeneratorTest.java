package com.sic.proto.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.sic.proto.data.model.ComponentCategory;
import com.sic.proto.data.seed.BuiltInTemplates;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class DesignatorGeneratorTest {

    @Test
    public void firstDesignatorPerCategory() {
        List<String> none = Collections.emptyList();
        assertEquals("R1", DesignatorGenerator.next(ComponentCategory.RESISTOR, none));
        assertEquals("C1", DesignatorGenerator.next(ComponentCategory.CAPACITOR, none));
        assertEquals("D1", DesignatorGenerator.next(ComponentCategory.DIODE, none));
        assertEquals("LED1", DesignatorGenerator.next(ComponentCategory.LED, none));
        assertEquals("Q1", DesignatorGenerator.next(ComponentCategory.TRANSISTOR, none));
        assertEquals("U1", DesignatorGenerator.next(ComponentCategory.IC, none));
        assertEquals("J1", DesignatorGenerator.next(ComponentCategory.CONNECTOR, none));
        assertEquals("X1", DesignatorGenerator.next(ComponentCategory.OTHER, none));
        assertEquals("X1", DesignatorGenerator.next(null, none));
    }

    @Test
    public void libraryPartsWithTheirOwnPrefixes() {
        List<String> used = Arrays.asList("R4", "RV1", "LDR2", "D3", "ZD1", "LED5");
        assertEquals("RV2", nextFor(BuiltInTemplates.CODE_POT_TRIMPOT_RM065, used));
        assertEquals("LDR3", nextFor(BuiltInTemplates.CODE_LDR_5MM_100MIL, used));
        assertEquals("ZD2", nextFor(BuiltInTemplates.CODE_DIODE_ZENER_DO41, used));
        assertEquals("LED6", nextFor(BuiltInTemplates.CODE_LED_IR_TX_5MM, used));
        assertEquals("D4", nextFor(BuiltInTemplates.CODE_PHOTODIODE_IR_RX_5MM, used));
        // Old parts keep their numbering: RV1 and ZD1 do not count as R or D.
        assertEquals("R5", nextFor(BuiltInTemplates.CODE_RES_AXIAL_400MIL, used));
        assertEquals("D4", nextFor(BuiltInTemplates.CODE_DIODE_DO41_400MIL, used));
    }

    @Test
    public void popularPartsHaveCustomaryPrefixes() {
        List<String> used = Arrays.asList("SW1", "K2", "J3", "U4", "D9", "X5");
        assertEquals("SW2", nextFor(BuiltInTemplates.CODE_SWITCH_TACTILE_6MM, used));
        assertEquals("SW2", nextFor(BuiltInTemplates.CODE_SWITCH_SLIDE_SPDT, used));
        assertEquals("BZ1", nextFor(BuiltInTemplates.CODE_BUZZER_ACTIVE_12MM, used));
        assertEquals("DISP1", nextFor(BuiltInTemplates.CODE_DISPLAY_7SEG_1DIGIT, used));
        assertEquals("K3", nextFor(BuiltInTemplates.CODE_RELAY_SRD_5PIN, used));
        assertEquals("J4", nextFor(BuiltInTemplates.CODE_CONN_TERMINAL_3P_508, used));
        assertEquals("U5", nextFor(BuiltInTemplates.CODE_IC_DIP_28, used));
        assertEquals("Y1", nextFor(BuiltInTemplates.CODE_CRYSTAL_HC49S, used));
    }

    private static String nextFor(String code, List<String> used) {
        for (BuiltInTemplates.TemplateSpec spec : BuiltInTemplates.createAll()) {
            if (spec.template.code.equals(code)) {
                return DesignatorGenerator.nextForPart(spec.template, used);
            }
        }
        throw new AssertionError("no built-in " + code);
    }

    @Test
    public void incrementsWithoutDuplicates() {
        List<String> used = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            String next = DesignatorGenerator.next(ComponentCategory.RESISTOR, used);
            assertFalse(DesignatorGenerator.isTaken(next, used));
            used.add(next);
        }
        assertEquals(Arrays.asList("R1", "R2", "R3"), used);
        assertEquals("U1", DesignatorGenerator.next(ComponentCategory.IC, used));
    }

    @Test
    public void neverReusesNumberAfterDeletingR1() {
        List<String> used = new ArrayList<>(Arrays.asList("R1", "R2"));
        used.remove("R1");
        String next = DesignatorGenerator.next(ComponentCategory.RESISTOR, used);
        assertEquals("R3", next);
        assertFalse(DesignatorGenerator.isTaken(next, used));
    }

    @Test
    public void prefixesDoNotCollide() {
        // LED5 must not count as an "L…" or "D…" designator; D2 must not count for LED.
        List<String> used = Arrays.asList("LED5", "D2", "r7", "U1A", "Q");
        assertEquals("D3", DesignatorGenerator.next(ComponentCategory.DIODE, used));
        assertEquals("LED6", DesignatorGenerator.next(ComponentCategory.LED, used));
        assertEquals("R8", DesignatorGenerator.next(ComponentCategory.RESISTOR, used));
        assertEquals("U1", DesignatorGenerator.next(ComponentCategory.IC, used));
        assertEquals("Q1", DesignatorGenerator.next(ComponentCategory.TRANSISTOR, used));
    }

    @Test
    public void isTakenIsCaseInsensitive() {
        assertTrue(DesignatorGenerator.isTaken(" r1 ", Arrays.asList("R1")));
        assertFalse(DesignatorGenerator.isTaken("R10", Arrays.asList("R1")));
    }
}
