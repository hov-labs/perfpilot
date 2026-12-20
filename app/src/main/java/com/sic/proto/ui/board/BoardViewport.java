package com.sic.proto.ui.board;

import com.sic.proto.data.model.BoardGeometry;

/**
 * Camera of the board editor: converts board units (0.01 mm, top-view coordinates) to screen
 * pixels and back, with pan, zoom and the mirrored bottom view of ADR-005
 * ({@code x_display = boardWidth - x_top}, {@code y_display = y_top}). Pure Java.
 */
public final class BoardViewport {

    /** Smallest zoom relative to "whole board fits". */
    static final float MIN_ZOOM_OF_FIT = 0.5f;
    /** Largest absolute zoom: pixels per board unit (1 mm = 60 px). */
    static final float MAX_SCALE = 0.6f;

    private int boardWidthUnits = 1;
    private int boardHeightUnits = 1;
    private boolean bottomView;
    /** Pixels per board unit. */
    private float scale = 0.05f;
    /** Screen position of display-space point (0, 0). */
    private float offsetX;
    private float offsetY;
    private float fitScale = 0.05f;

    public void setBoard(int widthUnits, int heightUnits) {
        boardWidthUnits = Math.max(1, widthUnits);
        boardHeightUnits = Math.max(1, heightUnits);
    }

    public void setBottomView(boolean bottomView) {
        this.bottomView = bottomView;
    }

    public boolean isBottomView() {
        return bottomView;
    }

    public float getScale() {
        return scale;
    }

    public int getBoardWidthUnits() {
        return boardWidthUnits;
    }

    public int getBoardHeightUnits() {
        return boardHeightUnits;
    }

    /** Fits the whole board into a {@code viewW × viewH} view with {@code paddingPx} margins. */
    public void fit(int viewW, int viewH, float paddingPx) {
        float availW = Math.max(1f, viewW - 2 * paddingPx);
        float availH = Math.max(1f, viewH - 2 * paddingPx);
        fitScale = Math.min(availW / boardWidthUnits, availH / boardHeightUnits);
        scale = fitScale;
        offsetX = (viewW - boardWidthUnits * scale) / 2f;
        offsetY = (viewH - boardHeightUnits * scale) / 2f;
    }

    /** Display-space x (mirrored on the bottom view) for a top-view x. */
    public float displayX(float xTopUnits) {
        return bottomView ? boardWidthUnits - xTopUnits : xTopUnits;
    }

    public float toScreenX(float xTopUnits) {
        return offsetX + displayX(xTopUnits) * scale;
    }

    public float toScreenY(float yUnits) {
        return offsetY + yUnits * scale;
    }

    /** Top-view board x under a screen x (mirror undone). */
    public float toBoardX(float screenX) {
        float display = (screenX - offsetX) / scale;
        return bottomView ? boardWidthUnits - display : display;
    }

    public float toBoardY(float screenY) {
        return (screenY - offsetY) / scale;
    }

    /** Length in pixels of {@code units} board units. */
    public float toPx(float units) {
        return units * scale;
    }

    public void panBy(float dxPx, float dyPx) {
        offsetX += dxPx;
        offsetY += dyPx;
    }

    /** Zooms by {@code factor} keeping the board point under {@code (focusX, focusY)} fixed. */
    public void zoomBy(float factor, float focusX, float focusY) {
        float newScale = clamp(scale * factor, fitScale * MIN_ZOOM_OF_FIT, Math.max(MAX_SCALE, fitScale));
        float applied = newScale / scale;
        offsetX = focusX - (focusX - offsetX) * applied;
        offsetY = focusY - (focusY - offsetY) * applied;
        scale = newScale;
    }

    /** Nearest grid node, see {@link BoardGeometry#snapToGrid}. */
    public static int snapToGrid(float units, int gridStepUnits) {
        return BoardGeometry.snapToGrid(Math.round(units), gridStepUnits);
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }
}
