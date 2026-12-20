package com.sic.proto.domain.placement;

import com.sic.proto.data.model.BoardGeometry;

import java.util.Objects;

/**
 * Immutable placement pose (pin-1 anchor coordinates and normalized rotation) of a component.
 */
public final class ComponentPose {
    public final long componentId;
    public final int xUnits;
    public final int yUnits;
    public final int rotationDeg;

    public ComponentPose(long componentId, int xUnits, int yUnits, int rotationDeg) {
        this.componentId = componentId;
        this.xUnits = xUnits;
        this.yUnits = yUnits;
        this.rotationDeg = BoardGeometry.normalizeRotationDeg(rotationDeg);
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof ComponentPose)) {
            return false;
        }
        ComponentPose other = (ComponentPose) obj;
        return componentId == other.componentId
                && xUnits == other.xUnits
                && yUnits == other.yUnits
                && rotationDeg == other.rotationDeg;
    }

    @Override
    public int hashCode() {
        return Objects.hash(componentId, xUnits, yUnits, rotationDeg);
    }

    @Override
    public String toString() {
        return "ComponentPose{id=" + componentId
                + ", x=" + xUnits
                + ", y=" + yUnits
                + ", rot=" + rotationDeg + "}";
    }
}
