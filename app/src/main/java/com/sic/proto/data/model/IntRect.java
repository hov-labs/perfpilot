package com.sic.proto.data.model;

import java.util.Objects;

/**
 * Immutable axis-aligned rectangle in board units (1 unit = 0.01 mm, ADR-002).
 */
public final class IntRect {
    public final int leftUnits;
    public final int topUnits;
    public final int rightUnits;
    public final int bottomUnits;

    public IntRect(int leftUnits, int topUnits, int rightUnits, int bottomUnits) {
        this.leftUnits = leftUnits;
        this.topUnits = topUnits;
        this.rightUnits = rightUnits;
        this.bottomUnits = bottomUnits;
    }

    public int widthUnits() {
        return rightUnits - leftUnits;
    }

    public int heightUnits() {
        return bottomUnits - topUnits;
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof IntRect)) {
            return false;
        }
        IntRect other = (IntRect) obj;
        return leftUnits == other.leftUnits
                && topUnits == other.topUnits
                && rightUnits == other.rightUnits
                && bottomUnits == other.bottomUnits;
    }

    @Override
    public int hashCode() {
        return Objects.hash(leftUnits, topUnits, rightUnits, bottomUnits);
    }

    @Override
    public String toString() {
        return "IntRect(" + leftUnits + ", " + topUnits + ", " + rightUnits + ", " + bottomUnits + ")";
    }
}
