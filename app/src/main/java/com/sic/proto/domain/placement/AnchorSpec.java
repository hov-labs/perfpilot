package com.sic.proto.domain.placement;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * A group of key parts the layout advisor wants pinned to a fixed place before the annealer
 * arranges everything else around them (TASK-012, ADR-010): an LED bar in a row at the top, a
 * terminal block at an edge, a TO-220 regulator at an edge, the main IC in the centre.
 * Immutable, pure Java.
 */
public final class AnchorSpec {

    /** Where the group goes. */
    public enum AnchorZone {
        /** One horizontal line along the top edge, in the given order, left to right. */
        TOP_ROW,
        /** One horizontal line along the bottom edge, left to right. */
        BOTTOM_ROW,
        /** One vertical line along the left edge, top to bottom. */
        LEFT_COLUMN,
        /** One vertical line along the right edge, top to bottom. */
        RIGHT_COLUMN,
        /** Each part at the middle of the top edge (moved along the edge if taken). */
        TOP_EDGE,
        BOTTOM_EDGE,
        LEFT_EDGE,
        RIGHT_EDGE,
        /** Each part as close to the board centre as possible. */
        CENTER;

        /** Case-insensitive name, {@code null} if unknown. */
        @Nullable
        public static AnchorZone parse(@Nullable String name) {
            if (name == null) {
                return null;
            }
            String key = name.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
            for (AnchorZone z : values()) {
                if (z.name().equals(key)) {
                    return z;
                }
            }
            return null;
        }

        public boolean isLine() {
            return this == TOP_ROW || this == BOTTOM_ROW || this == LEFT_COLUMN
                    || this == RIGHT_COLUMN;
        }
    }

    /** Parts in order (trimmed, no blanks or duplicates, never empty). */
    @NonNull
    public final List<String> designators;
    @NonNull
    public final AnchorZone zone;
    /** All parts of the group get the same rotation. */
    public final boolean uniformRotation;

    public AnchorSpec(@NonNull List<String> designators, @NonNull AnchorZone zone,
            boolean uniformRotation) {
        Set<String> clean = new LinkedHashSet<>();
        for (String d : designators) {
            if (d != null && !d.trim().isEmpty()) {
                clean.add(d.trim());
            }
        }
        if (clean.isEmpty()) {
            throw new IllegalArgumentException("AnchorSpec needs at least one designator");
        }
        this.designators = Collections.unmodifiableList(new ArrayList<>(clean));
        this.zone = Objects.requireNonNull(zone, "zone");
        this.uniformRotation = uniformRotation;
    }

    public AnchorSpec(@NonNull List<String> designators, @NonNull AnchorZone zone) {
        this(designators, zone, true);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof AnchorSpec)) {
            return false;
        }
        AnchorSpec that = (AnchorSpec) o;
        return uniformRotation == that.uniformRotation && zone == that.zone
                && designators.equals(that.designators);
    }

    @Override
    public int hashCode() {
        return Objects.hash(designators, zone, uniformRotation);
    }

    @NonNull
    @Override
    public String toString() {
        return "AnchorSpec{" + zone + " " + designators + (uniformRotation ? "" : ", free rot")
                + "}";
    }
}
