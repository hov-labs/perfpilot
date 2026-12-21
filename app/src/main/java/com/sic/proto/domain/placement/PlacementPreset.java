package com.sic.proto.domain.placement;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.List;
import java.util.Locale;

/**
 * Named weight sets for the placement cost (ADR-010). Annealing parameters stay at the ADR-004
 * defaults; only the five weights change.
 */
public enum PlacementPreset {
    /** ADR-004 weights plus a moderate neatness weight. */
    BALANCED(1.0, 25.0, 10.0, 2.0, 1.0),
    /** Fewer jumpers above all. */
    MIN_JUMPERS(1.0, 45.0, 8.0, 1.5, 0.5),
    /** Short connections, compact board. */
    COMPACT(2.5, 20.0, 6.0, 1.5, 0.5),
    /** A neat, "pretty" board: rows, columns and groups matter most. */
    NEAT_AESTHETIC(1.0, 22.0, 12.0, 3.0, 3.0);

    public final double wireLength;
    public final double crossings;
    public final double clearance;
    public final double connectorEdge;
    public final double aesthetics;

    PlacementPreset(double wireLength, double crossings, double clearance, double connectorEdge,
            double aesthetics) {
        this.wireLength = wireLength;
        this.crossings = crossings;
        this.clearance = clearance;
        this.connectorEdge = connectorEdge;
        this.aesthetics = aesthetics;
    }

    /** A config builder with this preset's weights and ADR-004 annealing defaults. */
    @NonNull
    public PlacementConfig.Builder builder() {
        return PlacementConfig.builder()
                .weightWireLength(wireLength)
                .weightCrossings(crossings)
                .weightClearance(clearance)
                .weightConnectorEdge(connectorEdge)
                .weightAesthetics(aesthetics);
    }

    /** This preset's config without aesthetic rules. */
    @NonNull
    public PlacementConfig toConfig() {
        return builder().build();
    }

    /** This preset's config with the given aesthetic rules. */
    @NonNull
    public PlacementConfig toConfig(@NonNull List<AestheticRule> rules) {
        return builder().aestheticRules(rules).build();
    }

    /** Parses a preset name case-insensitively; unknown or {@code null} → {@code fallback}. */
    @NonNull
    public static PlacementPreset parse(@Nullable String name, @NonNull PlacementPreset fallback) {
        if (name != null) {
            String k = name.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
            for (PlacementPreset p : values()) {
                if (p.name().equals(k)) {
                    return p;
                }
            }
        }
        return fallback;
    }
}
