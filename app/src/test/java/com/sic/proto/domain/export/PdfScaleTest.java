package com.sic.proto.domain.export;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * Unit tests for {@link PdfScale}: exact 1:1 mm/units-to-PostScript-point conversion, A4 fit
 * planning (upright, auto-rotated 90°, oversized), and perfboard grid column letters.
 */
public class PdfScaleTest {

    @Test
    public void scaleConversion_50mmEquals141Point732Pt() {
        // Required acceptance check: 50 mm == 141.732 pt ± 0.01
        assertEquals(141.732f, PdfScale.mmToPt(50.0), 0.01f);
        assertEquals(141.732f, PdfScale.unitsToPt(5000), 0.01f);

        // 1 inch = 25.4 mm = 2540 units = 72 pt
        assertEquals(72.0f, PdfScale.mmToPt(25.4), 0.001f);
        assertEquals(72.0f, PdfScale.unitsToPt(2540), 0.001f);
        assertEquals(50.0, PdfScale.ptToMm(PdfScale.mmToPt(50.0)), 1e-4);
    }

    @Test
    public void planA4BoardFit_handlesUprightRotatedAndOversizedBoards() {
        float availW = PdfScale.A4_WIDTH_PT - 2f * PdfScale.DEFAULT_MARGIN_PT;   // ~523 pt (~184.5 mm)
        float availH = PdfScale.A4_HEIGHT_PT - 92f - 76f;                         // ~674 pt (~237.7 mm)

        // 70 x 90 mm fits upright at exact 1:1
        PdfScale.FitPlan normal = PdfScale.planA4BoardFit(7000, 9000, availW, availH);
        assertTrue(normal.fitsOneToOne);
        assertFalse(normal.rotated90);

        // 210 x 150 mm does not fit upright (210 > 184.5 mm) but fits when auto-rotated 90° (150 <= 184.5, 210 <= 237.7)
        PdfScale.FitPlan rotated = PdfScale.planA4BoardFit(21000, 15000, availW, availH);
        assertTrue(rotated.fitsOneToOne);
        assertTrue(rotated.rotated90);

        // 260 x 260 mm exceeds A4 in both orientations
        PdfScale.FitPlan oversized = PdfScale.planA4BoardFit(26000, 26000, availW, availH);
        assertFalse(oversized.fitsOneToOne);
    }

    @Test
    public void columnLetter_generatesExcelStyleGridLabels() {
        assertEquals("A", PdfScale.columnLetter(0));
        assertEquals("Z", PdfScale.columnLetter(25));
        assertEquals("AA", PdfScale.columnLetter(26));
        assertEquals("AB", PdfScale.columnLetter(27));
    }
}
