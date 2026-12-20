package com.sic.proto.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class BoardSizeInputTest {

    @Test
    public void parsesWholeAndDecimalMillimetres() {
        assertEquals(7000, BoardSizeInput.parseMm("70").units);
        assertEquals(2540, BoardSizeInput.parseMm("25.4").units);
        assertEquals(2540, BoardSizeInput.parseMm(" 25,4 ").units);
        assertEquals(12346, BoardSizeInput.parseMm("123.456").units);
        assertTrue(BoardSizeInput.parseMm("500").isOk());
    }

    @Test
    public void rejectsEmptyAndGarbage() {
        assertEquals(BoardSizeInput.Status.EMPTY, BoardSizeInput.parseMm(null).status);
        assertEquals(BoardSizeInput.Status.EMPTY, BoardSizeInput.parseMm("  ").status);
        assertEquals(BoardSizeInput.Status.NOT_A_NUMBER, BoardSizeInput.parseMm("7x9").status);
        assertEquals(BoardSizeInput.Status.NOT_A_NUMBER, BoardSizeInput.parseMm(".").status);
    }

    @Test
    public void enforcesLimits() {
        assertEquals(BoardSizeInput.Status.TOO_SMALL, BoardSizeInput.parseMm("25.39").status);
        assertEquals(BoardSizeInput.Status.TOO_SMALL, BoardSizeInput.parseMm("-10").status);
        assertEquals(BoardSizeInput.Status.TOO_LARGE, BoardSizeInput.parseMm("500.01").status);
        assertEquals(BoardSizeInput.Status.TOO_LARGE, BoardSizeInput.parseMm("1e12").status);
    }

    @Test
    public void formatsUnitsWithoutTrailingZeros() {
        assertEquals("70", BoardFormat.unitsToMmText(7000));
        assertEquals("25.4", BoardFormat.unitsToMmText(2540));
        assertEquals("123.46", BoardFormat.unitsToMmText(12346));
    }
}
