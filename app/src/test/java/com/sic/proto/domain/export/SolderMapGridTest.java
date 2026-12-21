package com.sic.proto.domain.export;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.sic.proto.domain.assembly.AssemblyPlanBuilder;

import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

/**
 * Unit tests for {@link SolderMapGrid}: the solder map PDF grid sits exactly under mirrored pins
 * (ADR-005) and carries the same physical hole labels as Screen 8 (ADR-008).
 */
public class SolderMapGridTest {

    private static final int W = 7000;   // 70 mm
    private static final int H = 9000;   // 90 mm
    private static final int STEP = 254; // 2.54 mm

    @Test
    public void interiorRange_matchesBoardEditorRule() {
        SolderMapGrid grid = SolderMapGrid.of(W, H, STEP);
        // (7000 − 90) / 254 = 27.2 → columns 1..27; (9000 − 90) / 254 = 35.08 → rows 1..35
        assertEquals(27, grid.lastColumn);
        assertEquals(35, grid.lastRow);
        assertEquals(1, SolderMapGrid.firstIndex());
        // No hole is closer to an edge than a pad radius.
        assertTrue(grid.topX(1) >= SolderMapGrid.EDGE_CLEARANCE_UNITS);
        assertTrue(grid.topX(grid.lastColumn) <= W - SolderMapGrid.EDGE_CLEARANCE_UNITS);
        assertTrue(grid.y(grid.lastRow) <= H - SolderMapGrid.EDGE_CLEARANCE_UNITS);
        assertTrue(grid.bottomX(grid.lastColumn) >= SolderMapGrid.EDGE_CLEARANCE_UNITS);
        // The next column/row would break the clearance.
        assertTrue(grid.topX(grid.lastColumn + 1) > W - SolderMapGrid.EDGE_CLEARANCE_UNITS);
        assertTrue(grid.y(grid.lastRow + 1) > H - SolderMapGrid.EDGE_CLEARANCE_UNITS);
        // Degenerate boards have no interior holes; bad step falls back to 2.54 mm.
        assertEquals(0, SolderMapGrid.of(80, 80, STEP).lastColumn);
        assertEquals(STEP, SolderMapGrid.of(W, H, 0).stepUnits);
    }

    @Test
    public void mirroredPin_landsExactlyOnGridHole_on70x90Board() {
        SolderMapGrid grid = SolderMapGrid.of(W, H, STEP);
        // 7000 is not a multiple of 254 (remainder 142): the grid must still follow the pins.
        assertTrue(W % STEP != 0);
        for (int c = 1; c <= grid.lastColumn; c++) {
            for (int r = 1; r <= grid.lastRow; r++) {
                int pinTopX = c * STEP;
                int pinY = r * STEP;
                // Pins are drawn by the exporter at mirrorX(W, x); holes at bottomX(c).
                assertEquals(0, SolderMapGrid.mirrorX(W, pinTopX) - grid.bottomX(c));
                assertEquals(0, pinY - grid.y(r));
            }
        }
        assertEquals(7000 - 254, grid.bottomX(1));
        assertEquals(7000 - 27 * 254, grid.bottomX(27));
    }

    @Test
    public void labels_matchAssemblyHoleLabels_forEveryInteriorHole() {
        SolderMapGrid grid = SolderMapGrid.of(W, H, STEP);
        Set<String> seen = new HashSet<>();
        for (int c = 1; c <= grid.lastColumn; c++) {
            for (int r = 1; r <= grid.lastRow; r++) {
                String pdf = SolderMapGrid.holeLabel(c, r);
                assertEquals(AssemblyPlanBuilder.holeLabel(grid.topX(c), grid.y(r), STEP), pdf);
                assertTrue("labels must be unique: " + pdf, seen.add(pdf));
            }
        }
        assertEquals(27 * 35, seen.size());
        // The first interior hole is A1; 27 columns end at AA, 35 rows at 35.
        assertEquals("A1", SolderMapGrid.holeLabel(1, 1));
        assertEquals("Z", SolderMapGrid.columnLabel(26));
        assertEquals("AA", SolderMapGrid.columnLabel(grid.lastColumn));
        assertEquals("35", SolderMapGrid.rowLabel(grid.lastRow));
        // Etched board step (1.27 mm) uses the same formula.
        SolderMapGrid etched = SolderMapGrid.of(5000, 5000, 127);
        assertEquals(AssemblyPlanBuilder.holeLabel(etched.topX(3), etched.y(7), 127),
                SolderMapGrid.holeLabel(3, 7));
    }

    @Test
    public void bottomView_lettersRunRightToLeft() {
        SolderMapGrid grid = SolderMapGrid.of(W, H, STEP);
        // Column A (index 1) is right of column B (index 2) on the mirrored bottom view.
        assertEquals("A", SolderMapGrid.columnLabel(1));
        assertEquals("B", SolderMapGrid.columnLabel(2));
        assertTrue(grid.bottomX(1) > grid.bottomX(2));
        assertEquals(W - STEP, grid.bottomX(1));
        for (int c = 1; c < grid.lastColumn; c++) {
            assertTrue(grid.bottomX(c) > grid.bottomX(c + 1));
            assertTrue(grid.topX(c) < grid.topX(c + 1));
        }
    }

    @Test
    public void rotation90_keepsLabelsOnTheirAxes() {
        float drawnW = 300f;
        float[] p = new float[2];
        // Upright: identity.
        SolderMapGrid.toPage(false, drawnW, 12f, 34f, p);
        assertEquals(12f, p[0], 0f);
        assertEquals(34f, p[1], 0f);

        // Rotated 90° clockwise: (x, y) → (drawnW − y, x).
        SolderMapGrid.toPage(true, drawnW, 12f, 34f, p);
        assertEquals(266f, p[0], 0f);
        assertEquals(12f, p[1], 0f);

        // A column label (board y = −5, above the top edge) shares the page row of its holes and
        // sits outside the board's right edge; a row label (board x = −10) shares the page column
        // of its holes and sits above the board.
        float colX = 120f;
        float[] hole = new float[2];
        float[] label = new float[2];
        SolderMapGrid.toPage(true, drawnW, colX, 50f, hole);
        SolderMapGrid.toPage(true, drawnW, colX, -5f, label);
        assertEquals(hole[1], label[1], 0f);
        assertTrue(label[0] > drawnW);

        float rowY = 80f;
        SolderMapGrid.toPage(true, drawnW, 40f, rowY, hole);
        SolderMapGrid.toPage(true, drawnW, -10f, rowY, label);
        assertEquals(hole[0], label[0], 0f);
        assertTrue(label[1] < 0f);
    }
}
