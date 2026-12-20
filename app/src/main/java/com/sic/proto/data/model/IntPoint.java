package com.sic.proto.data.model;

import java.util.Objects;

/**
 * Immutable 2D integer coordinate in board units (1 unit = 0.01 mm, ADR-002).
 */
public final class IntPoint {
    public final int xUnits;
    public final int yUnits;

    public IntPoint(int xUnits, int yUnits) {
        this.xUnits = xUnits;
        this.yUnits = yUnits;
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof IntPoint)) {
            return false;
        }
        IntPoint other = (IntPoint) obj;
        return xUnits == other.xUnits && yUnits == other.yUnits;
    }

    @Override
    public int hashCode() {
        return Objects.hash(xUnits, yUnits);
    }

    @Override
    public String toString() {
        return "IntPoint(" + xUnits + ", " + yUnits + ")";
    }
}
