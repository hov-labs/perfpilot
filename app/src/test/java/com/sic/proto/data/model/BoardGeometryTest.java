package com.sic.proto.data.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Unit tests for {@link BoardGeometry} pin rotation, angle normalization, and board validation.
 */
public class BoardGeometryTest {

    @Test
    public void rotateOffset_rotatesClockwiseFor0_90_180_270() {
        int dx = 508;
        int dy = 254;

        assertEquals(new IntPoint(508, 254), BoardGeometry.rotateOffset(dx, dy, 0));
        assertEquals(new IntPoint(-254, 508), BoardGeometry.rotateOffset(dx, dy, 90));
        assertEquals(new IntPoint(-508, -254), BoardGeometry.rotateOffset(dx, dy, 180));
        assertEquals(new IntPoint(254, -508), BoardGeometry.rotateOffset(dx, dy, 270));
    }

    @Test
    public void rotateOffset_fourQuarterTurnsReturnOriginalPoint() {
        IntPoint point = new IntPoint(762, -254);
        IntPoint current = point;
        for (int i = 0; i < 4; i++) {
            current = BoardGeometry.rotateOffset(current.xUnits, current.yUnits, 90);
        }
        assertEquals(point, current);
    }

    @Test
    public void normalizeRotationDeg_handlesNegativeAndMultiTurnAngles() {
        assertEquals(0, BoardGeometry.normalizeRotationDeg(0));
        assertEquals(90, BoardGeometry.normalizeRotationDeg(90));
        assertEquals(180, BoardGeometry.normalizeRotationDeg(180));
        assertEquals(270, BoardGeometry.normalizeRotationDeg(270));
        assertEquals(0, BoardGeometry.normalizeRotationDeg(360));
        assertEquals(90, BoardGeometry.normalizeRotationDeg(450));
        assertEquals(270, BoardGeometry.normalizeRotationDeg(-90));
        assertEquals(180, BoardGeometry.normalizeRotationDeg(-180));
        assertEquals(90, BoardGeometry.normalizeRotationDeg(-270));
        assertEquals(0, BoardGeometry.normalizeRotationDeg(-360));
    }

    @Test
    public void normalizeRotationDeg_rejectsNonRightAngles() {
        int[] invalidAngles = {1, 45, -45, 89, 91, 135, 359};
        for (int angle : invalidAngles) {
            assertFalse(BoardGeometry.isValidRotationDeg(angle));
            try {
                BoardGeometry.normalizeRotationDeg(angle);
                fail("Expected IllegalArgumentException for angle: " + angle);
            } catch (IllegalArgumentException expected) {
                // Expected.
            }
        }
    }

    @Test
    public void toBoardPinPosition_appliesComponentOriginAndRotation() {
        // Component at (2540, 2540), pin offset (508, 0) rotated 90 deg -> (0, 508)
        IntPoint pinPos = BoardGeometry.toBoardPinPosition(2540, 2540, 508, 0, 90);
        assertEquals(new IntPoint(2540, 3048), pinPos);

        // Same pin rotated 270 deg -> (0, -508)
        IntPoint pinPos270 = BoardGeometry.toBoardPinPosition(2540, 2540, 508, 0, 270);
        assertEquals(new IntPoint(2540, 2032), pinPos270);
    }

    @Test
    public void getComponentBounds_computesMinMaxPinsAndBodyOverhang() {
        assertEquals(1016, BoardGeometry.getRotatedWidthUnits(1016, 254, 0));
        assertEquals(254, BoardGeometry.getRotatedHeightUnits(1016, 254, 0));
        assertEquals(254, BoardGeometry.getRotatedWidthUnits(1016, 254, 90));
        assertEquals(1016, BoardGeometry.getRotatedHeightUnits(1016, 254, 90));
        assertEquals(1016, BoardGeometry.getRotatedWidthUnits(1016, 254, 180));
        assertEquals(254, BoardGeometry.getRotatedHeightUnits(1016, 254, 180));
        assertEquals(254, BoardGeometry.getRotatedWidthUnits(1016, 254, 270));
        assertEquals(1016, BoardGeometry.getRotatedHeightUnits(1016, 254, 270));

        // Axial resistor anchored at pin 1 (0, 0), pin 2 at (1016, 0), body 1016 x 254
        List<IntPoint> resistorPins = Arrays.asList(new IntPoint(0, 0), new IntPoint(1016, 0));

        IntRect r0 = BoardGeometry.getComponentBounds(2540, 2540, 1016, 254, 0, resistorPins);
        assertEquals(new IntRect(2540, 2413, 3556, 2667), r0);
        assertTrue(BoardGeometry.isRectInsideBoard(r0, 7000, 9000));

        IntRect r90 = BoardGeometry.getComponentBounds(2540, 2540, 1016, 254, 90, resistorPins);
        assertEquals(new IntRect(2413, 2540, 2667, 3556), r90);

        IntRect r180 = BoardGeometry.getComponentBounds(2540, 2540, 1016, 254, 180, resistorPins);
        assertEquals(new IntRect(1524, 2413, 2540, 2667), r180);

        IntRect r270 = BoardGeometry.getComponentBounds(2540, 2540, 1016, 254, 270, resistorPins);
        assertEquals(new IntRect(2413, 1524, 2667, 2540), r270);

        // LED 5mm: pins (0,0) & (254,0), body 508 x 508 -> body extends past pins symmetrically
        List<IntPoint> ledPins = Arrays.asList(new IntPoint(0, 0), new IntPoint(254, 0));
        IntRect ledBounds = BoardGeometry.getComponentBounds(1016, 1016, 508, 508, 0, ledPins);
        assertEquals(new IntRect(889, 762, 1397, 1270), ledBounds);
        assertEquals(508, ledBounds.widthUnits());
        assertEquals(508, ledBounds.heightUnits());

        // LED at (0, 0) has all pins inside [0, 7000]x[0, 9000], but body overhangs negative coords
        assertTrue(BoardGeometry.areAllPinsInsideBoard(0, 0, 0, ledPins, 7000, 9000));
        assertFalse(BoardGeometry.isRectInsideBoard(
                BoardGeometry.getComponentBounds(0, 0, 508, 508, 0, ledPins), 7000, 9000));

        // Rotating resistor 180 deg at x = 254 sends pin 2 to x = -762 (outside board)
        assertFalse(BoardGeometry.areAllPinsInsideBoard(254, 2540, 180, resistorPins, 7000, 9000));

        // Empty pin list fallback centers body on reference point
        IntRect fallback = BoardGeometry.getComponentBounds(
                1000, 1000, 508, 254, 90, Collections.emptyList());
        assertEquals(new IntRect(873, 746, 1127, 1254), fallback);
    }

    @Test
    public void validateBoardDimensions_enforcesMinimum10x10GridSteps() {
        assertTrue(BoardGeometry.isValidBoardDimensions(2540, 2540, 254));
        assertTrue(BoardGeometry.isValidBoardDimensions(7000, 9000, 254));
        assertTrue(BoardGeometry.isValidBoardDimensions(5000, 5000, 127));
        assertTrue(BoardGeometry.isValidBoardDimensions(5000, 5000, 10));

        assertFalse(BoardGeometry.isValidBoardDimensions(2539, 2540, 254));
        assertFalse(BoardGeometry.isValidBoardDimensions(2540, 2539, 254));
        assertFalse(BoardGeometry.isValidBoardDimensions(-7000, 9000, 254));
        assertFalse(BoardGeometry.isValidBoardDimensions(7000, 9000, 0));
        assertFalse(BoardGeometry.isValidBoardDimensions(7000, 9000, -254));
        assertFalse(BoardGeometry.isValidBoardDimensions(2540, 2540, 3000));

        try {
            BoardGeometry.validateBoardDimensions(2000, 2000, 254);
            fail("Expected IllegalArgumentException for undersized board");
        } catch (IllegalArgumentException expected) {
            // Expected.
        }
    }

    @Test
    public void snapToGrid_andUnitConversions_workAccurately() {
        assertEquals(254, BoardGeometry.snapToGrid(250, 254));
        assertEquals(508, BoardGeometry.snapToGrid(400, 254));
        assertEquals(0, BoardGeometry.snapToGrid(100, 254));

        assertEquals(254, BoardGeometry.mmToUnits(2.54));
        assertEquals(7000, BoardGeometry.mmToUnits(70.0));
        assertEquals(2.54, BoardGeometry.unitsToMm(254), 1e-6);
    }
}
