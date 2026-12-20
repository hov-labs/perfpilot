package com.sic.proto.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class NumberInputTest {

    @Test
    public void parsesOptionalNonNegativeNumbers() {
        assertEquals(0d, NumberInput.parseNonNegative(null), 0);
        assertEquals(0d, NumberInput.parseNonNegative("  "), 0);
        assertEquals(0.25, NumberInput.parseNonNegative("0,25"), 1e-12);
        assertEquals(16d, NumberInput.parseNonNegative("16"), 0);
    }

    @Test
    public void rejectsNegativeGarbageAndHugeValues() {
        assertNull(NumberInput.parseNonNegative("-1"));
        assertNull(NumberInput.parseNonNegative("abc"));
        assertNull(NumberInput.parseNonNegative("1e9"));
    }

    @Test
    public void formatsWithoutTrailingZeros() {
        assertEquals("5", NumberInput.format(5.0));
        assertEquals("0.25", NumberInput.format(0.25));
        assertEquals("", NumberInput.formatForField(0));
    }
}
