package com.sic.proto.domain.export;

import androidx.annotation.NonNull;

import com.sic.proto.data.model.BoardGeometry;

/**
 * Pure Java unit-conversion and A4 fit-planning math for exact 1:1 PDF export
 * ({@code 1 inch = 72 pt = 25.4 mm}).
 */
public final class PdfScale {
    public static final double POINTS_PER_INCH = 72.0;
    public static final double MM_PER_INCH = 25.4;
    /** Exact PostScript points per millimeter ({@code 72 / 25.4 ≈ 2.8346457 pt/mm}). */
    public static final double POINTS_PER_MM = POINTS_PER_INCH / MM_PER_INCH;

    /** Standard A4 page size in PostScript points (210 × 297 mm). */
    public static final int A4_WIDTH_PT = 595;
    public static final int A4_HEIGHT_PT = 842;
    /** Default printable page margin in points (~12.7 mm). */
    public static final float DEFAULT_MARGIN_PT = 36f;
    /** Calibration ruler length printed on 1:1 etched PCB exports (50.0 mm). */
    public static final double CALIBRATION_RULER_MM = 50.0;

    private PdfScale() {
    }

    /** Converts millimeters to exact PDF PostScript points at 1:1 scale. */
    public static float mmToPt(double millimeters) {
        return (float) (millimeters * POINTS_PER_MM);
    }

    /** Converts integer board units ({@code 0.01 mm}) to exact PDF points at 1:1 scale. */
    public static float unitsToPt(int units) {
        return (float) ((units / (double) BoardGeometry.UNITS_PER_MM) * POINTS_PER_MM);
    }

    /** Converts PDF PostScript points back to millimeters. */
    public static double ptToMm(double points) {
        return points / POINTS_PER_MM;
    }

    /** Result of checking whether a board fits on A4 at exact 1:1 scale. */
    public static final class FitPlan {
        /** {@code true} if the full board fits at exact 1:1 scale (upright or rotated 90°). */
        public final boolean fitsOneToOne;
        /** {@code true} if rotating the board 90° clockwise was needed to fit on the page. */
        public final boolean rotated90;
        /** Drawn board width on the page in PDF points (at 1:1 scale). */
        public final float widthPt;
        /** Drawn board height on the page in PDF points (at 1:1 scale). */
        public final float heightPt;

        public FitPlan(boolean fitsOneToOne, boolean rotated90, float widthPt, float heightPt) {
            this.fitsOneToOne = fitsOneToOne;
            this.rotated90 = rotated90;
            this.widthPt = widthPt;
            this.heightPt = heightPt;
        }
    }

    /**
     * Checks whether a board fits within {@code availableWidthPt × availableHeightPt} at exact 1:1
     * scale, choosing a 90° rotation automatically when that makes it fit.
     */
    @NonNull
    public static FitPlan planA4BoardFit(
            int boardWidthUnits,
            int boardHeightUnits,
            float availableWidthPt,
            float availableHeightPt) {
        float wPt = unitsToPt(boardWidthUnits);
        float hPt = unitsToPt(boardHeightUnits);
        if (wPt <= availableWidthPt + 0.01f && hPt <= availableHeightPt + 0.01f) {
            return new FitPlan(true, false, wPt, hPt);
        }
        if (hPt <= availableWidthPt + 0.01f && wPt <= availableHeightPt + 0.01f) {
            return new FitPlan(true, true, hPt, wPt);
        }
        // Does not fit at 1:1 in either orientation; pick orientation with smaller overflow.
        float overflowUpright = Math.max(0f, wPt - availableWidthPt)
                + Math.max(0f, hPt - availableHeightPt);
        float overflowRot = Math.max(0f, hPt - availableWidthPt)
                + Math.max(0f, wPt - availableHeightPt);
        boolean rotate = overflowRot < overflowUpright;
        return new FitPlan(false, rotate, rotate ? hPt : wPt, rotate ? wPt : hPt);
    }

    /**
     * Converts a 0-based grid column index to spreadsheet-style letters
     * ({@code 0 → "A"}, {@code 25 → "Z"}, {@code 26 → "AA"}).
     */
    @NonNull
    public static String columnLetter(int zeroBasedIndex) {
        if (zeroBasedIndex < 0) {
            throw new IllegalArgumentException("Column index must be >= 0");
        }
        StringBuilder sb = new StringBuilder();
        int n = zeroBasedIndex;
        while (true) {
            sb.append((char) ('A' + (n % 26)));
            n = (n / 26) - 1;
            if (n < 0) {
                break;
            }
        }
        return sb.reverse().toString();
    }
}
