package com.sic.proto.domain.routing;

import androidx.annotation.NonNull;

import com.sic.proto.data.entity.RouteSegmentEntity;
import com.sic.proto.data.model.BoardGeometry;
import com.sic.proto.data.model.RouteLayer;

import java.util.Objects;

/**
 * Immutable orthogonal routed segment on {@link RouteLayer#BOTTOM} or {@link RouteLayer#JUMPER}
 * with coordinates and trace width in integer {@code 0.01 mm} board units.
 */
public final class RoutedSegment {
    public final long netId;
    @NonNull
    public final RouteLayer layer;
    public final int x1Units;
    public final int y1Units;
    public final int x2Units;
    public final int y2Units;
    public final int widthUnits;

    public RoutedSegment(
            long netId,
            @NonNull RouteLayer layer,
            int x1Units,
            int y1Units,
            int x2Units,
            int y2Units,
            int widthUnits) {
        this.netId = netId;
        this.layer = layer;
        this.x1Units = x1Units;
        this.y1Units = y1Units;
        this.x2Units = x2Units;
        this.y2Units = y2Units;
        this.widthUnits = widthUnits;
    }

    /** Returns Manhattan length of this orthogonal segment in {@code 0.01 mm} units. */
    public int lengthUnits() {
        return Math.abs(x2Units - x1Units) + Math.abs(y2Units - y1Units);
    }

    /** Returns segment length in millimeters. */
    public double lengthMm() {
        return lengthUnits() / (double) BoardGeometry.UNITS_PER_MM;
    }

    /** Converts this routed segment into a Room {@link RouteSegmentEntity}. */
    @NonNull
    public RouteSegmentEntity toEntity(long projectId) {
        return new RouteSegmentEntity(
                projectId, netId, layer, x1Units, y1Units, x2Units, y2Units, widthUnits, false);
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof RoutedSegment)) {
            return false;
        }
        RoutedSegment other = (RoutedSegment) obj;
        return netId == other.netId
                && layer == other.layer
                && x1Units == other.x1Units
                && y1Units == other.y1Units
                && x2Units == other.x2Units
                && y2Units == other.y2Units
                && widthUnits == other.widthUnits;
    }

    @Override
    public int hashCode() {
        return Objects.hash(netId, layer, x1Units, y1Units, x2Units, y2Units, widthUnits);
    }

    @Override
    public String toString() {
        return "RoutedSegment{net=" + netId + ", " + layer
                + ", (" + x1Units + "," + y1Units + ")->(" + x2Units + "," + y2Units
                + "), w=" + widthUnits + "}";
    }
}
