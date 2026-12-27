package com.sic.proto.domain.export;

import androidx.annotation.NonNull;

import com.sic.proto.data.model.BoardGeometry;

/**
 * Pure Java hole-grid geometry of the mirrored bottom-view "solder map" PDF.
 *
 * <p>Holes sit on {@code (c · step, r · step)} in top-view board units, for the interior indices
 * only: the first column/row is one step in from the edge and no hole is closer to the far edge
 * than {@link #EDGE_CLEARANCE_UNITS} (the same rule as the 2D editor, so no half pad sticks out of
 * the outline). On the bottom view a hole is drawn at {@code x_bottom = boardWidth − x_top}
 * (ADR-005) but keeps the label of its physical hole (ADR-008): the first interior hole
 * {@code (step, step)} is {@code A1}, column {@code c} is {@link PdfScale#columnLetter(int)
 * columnLetter(c − 1)} and row {@code r} is {@code r}, so the letters run right to left on the
 * bottom view and every label equals the one on Screen 8.
 */
public final class SolderMapGrid {
    /** Copper pad diameter of a perfboard hole (1.8 mm), shared with the board editor. */
    public static final int PAD_DIAMETER_UNITS = 2 * BoardGeometry.EDGE_CLEARANCE_UNITS;
    /** Minimum distance from a hole centre to the board edge (a pad radius). */
    public static final int EDGE_CLEARANCE_UNITS = BoardGeometry.EDGE_CLEARANCE_UNITS;

    public final int boardWidthUnits;
    public final int boardHeightUnits;
    public final int stepUnits;
    /** Last interior column index ({@code 0} when the board has no interior hole). */
    public final int lastColumn;
    /** Last interior row index ({@code 0} when the board has no interior hole). */
    public final int lastRow;

    private SolderMapGrid(int boardWidthUnits, int boardHeightUnits, int stepUnits) {
        this.boardWidthUnits = boardWidthUnits;
        this.boardHeightUnits = boardHeightUnits;
        this.stepUnits = stepUnits;
        this.lastColumn = lastInteriorIndex(boardWidthUnits, stepUnits);
        this.lastRow = lastInteriorIndex(boardHeightUnits, stepUnits);
    }

    /** Grid of a board; a non-positive step falls back to the 2.54 mm default (ADR-001). */
    @NonNull
    public static SolderMapGrid of(int boardWidthUnits, int boardHeightUnits, int gridStepUnits) {
        int step = gridStepUnits > 0 ? gridStepUnits : BoardGeometry.DEFAULT_GRID_STEP_UNITS;
        return new SolderMapGrid(Math.max(0, boardWidthUnits), Math.max(0, boardHeightUnits), step);
    }

    /**
     * Last interior hole index along an edge of {@code sizeUnits}: holes {@code 1..n} satisfy
     * {@code i · step ≤ size − EDGE_CLEARANCE_UNITS}.
     */
    public static int lastInteriorIndex(int sizeUnits, int stepUnits) {
        if (stepUnits <= 0 || sizeUnits <= EDGE_CLEARANCE_UNITS) {
            return 0;
        }
        return (sizeUnits - EDGE_CLEARANCE_UNITS) / stepUnits;
    }

    /** First interior column / row index (one step in from the edge). */
    public static int firstIndex() {
        return 1;
    }

    /** Top-view (component side) x of column {@code c}. */
    public int topX(int column) {
        return column * stepUnits;
    }

    /** Mirrored bottom-view x of column {@code c} (ADR-005): {@code boardWidth − c · step}. */
    public int bottomX(int column) {
        return mirrorX(boardWidthUnits, topX(column));
    }

    /** y of row {@code r}; the bottom view mirrors left-right only, so it is the same on both. */
    public int y(int row) {
        return row * stepUnits;
    }

    /** Mirrors any top-view x onto the bottom view (ADR-005). */
    public static int mirrorX(int boardWidthUnits, int topXUnits) {
        return boardWidthUnits - topXUnits;
    }

    /** Nearest grid index of a coordinate: {@code round(units / step)}. */
    public static int indexAt(int units, int stepUnits) {
        int step = stepUnits > 0 ? stepUnits : BoardGeometry.DEFAULT_GRID_STEP_UNITS;
        return Math.round(units / (float) step);
    }

    /**
     * Column label of the physical hole column {@code c} (ADR-008): {@code 1 → "A"},
     * {@code 26 → "Z"}, {@code 27 → "AA"}. Edge index {@code 0} (no hole there) clamps to "A".
     */
    @NonNull
    public static String columnLabel(int column) {
        return PdfScale.columnLetter(Math.max(1, column) - 1);
    }

    /** Row label of the physical hole row {@code r} (ADR-008): {@code 1 → "1"}; {@code 0} clamps to 1. */
    @NonNull
    public static String rowLabel(int row) {
        return String.valueOf(Math.max(1, row));
    }

    /** Full label of the hole at column {@code c}, row {@code r}, e.g. {@code (4, 4) → "D4"}. */
    @NonNull
    public static String holeLabel(int column, int row) {
        return columnLabel(column) + rowLabel(row);
    }

    /**
     * Affine page transform of the board drawing, as {@code android.graphics.Matrix} values
     * ({@code [scaleX, skewX, transX, skewY, scaleY, transY, 0, 0, 1]}). Upright: identity.
     * Auto-rotated 90° clockwise on A4: {@code (x, y) → (drawnWidth − y, x)}, so the board's top
     * edge (the column-label axis) becomes its right edge and the left edge (row labels) its top.
     */
    @NonNull
    public static float[] pageMatrixValues(boolean rotated90, float drawnWidthPt) {
        if (!rotated90) {
            return new float[]{1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f};
        }
        return new float[]{0f, -1f, drawnWidthPt, 1f, 0f, 0f, 0f, 0f, 1f};
    }

    /** Applies {@link #pageMatrixValues} to a board-space point (in points), into {@code out}. */
    public static void toPage(boolean rotated90, float drawnWidthPt, float x, float y,
            @NonNull float[] out) {
        float[] m = pageMatrixValues(rotated90, drawnWidthPt);
        out[0] = m[0] * x + m[1] * y + m[2];
        out[1] = m[3] * x + m[4] * y + m[5];
    }
}
