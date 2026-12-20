package com.sic.proto.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.sic.proto.data.model.ComponentCategory;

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
