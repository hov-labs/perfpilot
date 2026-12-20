package com.sic.proto.ui.board;

import androidx.annotation.NonNull;

import com.sic.proto.data.model.IntPoint;
import com.sic.proto.data.model.IntRect;

/**
 * Mutable editor state of one component plus cached absolute geometry. The cache is refreshed by
 * {@link #recompute()} whenever position or rotation change, so drawing needs no math or
 * allocation.
 */
public final class BoardPart {

    public final long id;
    @NonNull
    public final String designator;
    @NonNull
    public final String valueLabel;
    @NonNull
    public final PartShape shape;
    /** Pin index drawn as a square pad: anode / "+" for polar parts, otherwise pin 1. */
    public final int markerPin;
    /** Net id per pin index, or {@code -1} if the pin is unconnected. */
    @NonNull
    final long[] pinNetIds;

    public int xUnits;
    public int yUnits;
    public int rotationDeg;
    public boolean locked;
    public boolean placed;

    /** Cached body bounds (top view). */
    @NonNull
    IntRect bounds;
    /** Cached absolute pin coordinates (top view). */
    @NonNull
    final int[] pinX;
    @NonNull
    final int[] pinY;
    boolean overlapping;

    BoardPart(long id, @NonNull String designator, @NonNull String valueLabel,
            @NonNull PartShape shape, int markerPin, @NonNull long[] pinNetIds,
            int xUnits, int yUnits, int rotationDeg, boolean locked, boolean placed) {
        this.id = id;
        this.designator = designator;
        this.valueLabel = valueLabel;
        this.shape = shape;
        this.markerPin = markerPin;
        this.pinNetIds = pinNetIds;
        this.xUnits = xUnits;
        this.yUnits = yUnits;
        this.rotationDeg = rotationDeg;
        this.locked = locked;
        this.placed = placed;
        this.pinX = new int[shape.pinCount()];
        this.pinY = new int[shape.pinCount()];
        this.bounds = shape.bounds(xUnits, yUnits, rotationDeg);
        recompute();
    }

    /** Refreshes cached bounds and pin positions. */
    public void recompute() {
        bounds = shape.bounds(xUnits, yUnits, rotationDeg);
        for (int i = 0; i < pinX.length; i++) {
            IntPoint p = shape.pin(i, xUnits, yUnits, rotationDeg);
            pinX[i] = p.xUnits;
            pinY[i] = p.yUnits;
        }
    }

    @NonNull
    public IntRect getBounds() {
        return bounds;
    }

    public boolean isOverlapping() {
        return overlapping;
    }
}
