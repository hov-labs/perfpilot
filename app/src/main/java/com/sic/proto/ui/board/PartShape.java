package com.sic.proto.ui.board;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.sic.proto.data.model.BoardGeometry;
import com.sic.proto.data.model.IntPoint;
import com.sic.proto.data.model.IntRect;

import java.util.ArrayList;
import java.util.List;

/**
 * Footprint of one component: body size and local pin offsets relative to pin 1 (ADR-002).
 * Pure Java; answers "where are the pins / the body if the part sits at (x, y) rotated by r".
 */
public final class PartShape {

    public final int widthUnits;
    public final int heightUnits;
    private final int[] pinDx;
    private final int[] pinDy;
    private final List<IntPoint> localPins;

    public PartShape(int widthUnits, int heightUnits, @NonNull int[] pinDx, @NonNull int[] pinDy) {
        if (pinDx.length != pinDy.length) {
            throw new IllegalArgumentException("pinDx and pinDy must have the same length");
        }
        this.widthUnits = Math.max(0, widthUnits);
        this.heightUnits = Math.max(0, heightUnits);
        this.pinDx = pinDx.clone();
        this.pinDy = pinDy.clone();
        this.localPins = new ArrayList<>(pinDx.length);
        for (int i = 0; i < pinDx.length; i++) {
            localPins.add(new IntPoint(pinDx[i], pinDy[i]));
        }
    }

    public int pinCount() {
        return pinDx.length;
    }

    /** Local pin offsets relative to pin 1 at rotation 0 (read-only use). */
    @NonNull
    List<IntPoint> localPins() {
        return localPins;
    }

    /** Body bounds in board coordinates (top view), via {@link BoardGeometry#getComponentBounds}. */
    @NonNull
    public IntRect bounds(int xUnits, int yUnits, int rotationDeg) {
        return BoardGeometry.getComponentBounds(
                xUnits, yUnits, widthUnits, heightUnits, rotationDeg, localPins);
    }

    /** Absolute position of pin {@code index}. */
    @NonNull
    public IntPoint pin(int index, int xUnits, int yUnits, int rotationDeg) {
        return BoardGeometry.toBoardPinPosition(
                xUnits, yUnits, pinDx[index], pinDy[index], rotationDeg);
    }

    /**
     * {@code true} if the body lies inside the board and every pin is where holes can be, not on
     * the edge. Stricter than the repository, which still accepts edge pins of older projects.
     */
    public boolean fitsBoard(int xUnits, int yUnits, int rotationDeg, int boardW, int boardH) {
        if (!BoardGeometry.isRectInsideBoard(bounds(xUnits, yUnits, rotationDeg), boardW, boardH)) {
            return false;
        }
        return BoardGeometry.areAllPinsClearOfEdges(
                xUnits, yUnits, rotationDeg, localPins, boardW, boardH);
    }

    /**
     * Moves a grid-aligned position inward by whole grid steps until the part fits the board.
     *
     * @return {@code {x, y}} or {@code null} if the part cannot fit at this rotation at all
     */
    @Nullable
    public int[] clampToBoard(
            int xUnits, int yUnits, int rotationDeg, int boardW, int boardH, int gridStep) {
        IntRect b = boundsWithPads(xUnits, yUnits, rotationDeg);
        if (b.widthUnits() > boardW || b.heightUnits() > boardH) {
            return null;
        }
        int x = xUnits;
        int y = yUnits;
        if (b.leftUnits < 0) {
            x += ceilSteps(-b.leftUnits, gridStep);
        } else if (b.rightUnits > boardW) {
            x -= ceilSteps(b.rightUnits - boardW, gridStep);
        }
        if (b.topUnits < 0) {
            y += ceilSteps(-b.topUnits, gridStep);
        } else if (b.bottomUnits > boardH) {
            y -= ceilSteps(b.bottomUnits - boardH, gridStep);
        }
        return fitsBoard(x, y, rotationDeg, boardW, boardH) ? new int[] {x, y} : null;
    }

    /** Body bounds grown to keep every pin {@link BoardGeometry#EDGE_CLEARANCE_UNITS} inside. */
    @NonNull
    private IntRect boundsWithPads(int xUnits, int yUnits, int rotationDeg) {
        IntRect b = bounds(xUnits, yUnits, rotationDeg);
        int left = b.leftUnits;
        int top = b.topUnits;
        int right = b.rightUnits;
        int bottom = b.bottomUnits;
        int pad = BoardGeometry.EDGE_CLEARANCE_UNITS;
        for (int i = 0; i < pinDx.length; i++) {
            IntPoint p = pin(i, xUnits, yUnits, rotationDeg);
            left = Math.min(left, p.xUnits - pad);
            top = Math.min(top, p.yUnits - pad);
            right = Math.max(right, p.xUnits + pad);
            bottom = Math.max(bottom, p.yUnits + pad);
        }
        return new IntRect(left, top, right, bottom);
    }

    private static int ceilSteps(int distance, int step) {
        return ((distance + step - 1) / step) * step;
    }

    /** Strict overlap test: rectangles that only touch along an edge do not overlap. */
    public static boolean overlaps(@NonNull IntRect a, @NonNull IntRect b) {
        return a.leftUnits < b.rightUnits && b.leftUnits < a.rightUnits
                && a.topUnits < b.bottomUnits && b.topUnits < a.bottomUnits;
    }
}
