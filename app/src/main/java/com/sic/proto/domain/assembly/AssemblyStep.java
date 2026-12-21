package com.sic.proto.domain.assembly;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.sic.proto.data.model.ComponentCategory;
import com.sic.proto.data.model.NetType;
import com.sic.proto.domain.export.ContinuityCheckBuilder;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * One step of the step-by-step assembly plan (Screen 8). Immutable, pure Java; texts are built
 * by the UI from these fields (no localized strings here).
 */
public final class AssemblyStep {

    /** What the user does in this step. */
    public enum Kind {
        /** Phase 1: a wire jumper on the component side. */
        JUMPER,
        /** Phase 2: insert and solder one component. */
        COMPONENT,
        /** Phase 3 (perfboards only): solder all bottom wires of one net. */
        BOTTOM_NET,
        /** Phase 4: multimeter check before powering on. */
        FINAL_CHECK
    }

    /** Which pin the user must orient for a polarized part. */
    public enum PolarityMark {
        NONE,
        /** Pin 1 / key of an IC, transistor or connector. */
        PIN1,
        /** Anode of a diode or LED. */
        ANODE,
        /** "+" lead of an electrolytic capacitor. */
        PLUS
    }

    /** A hole / solder point with its grid label (e.g. {@code D4}). */
    public static final class Hole {
        public final int xUnits;
        public final int yUnits;
        @NonNull
        public final String label;

        public Hole(int xUnits, int yUnits, @NonNull String label) {
            this.xUnits = xUnits;
            this.yUnits = yUnits;
            this.label = label;
        }
    }

    @NonNull
    public final Kind kind;
    public final boolean completed;

    /** Component steps: the component; {@code -1} otherwise. */
    public final long componentId;
    @NonNull
    public final String designator;
    @NonNull
    public final String valueLabel;
    @Nullable
    public final ComponentCategory category;
    public final boolean polarized;
    @NonNull
    public final PolarityMark polarityMark;
    /** Hole of the pin to orient (marker pin), or {@code null}. */
    @Nullable
    public final Hole markerHole;

    /** Jumper / bottom-net steps: the net; {@code -1} otherwise. */
    public final long netId;
    @NonNull
    public final String netName;
    @Nullable
    public final NetType netType;
    /** Route segments done in this step (jumper or bottom wires). */
    @NonNull
    public final List<Long> segmentIds;
    /** Pin labels of a bottom-net step, e.g. {@code J1:2, U1:1}. */
    @NonNull
    public final List<String> pinLabels;

    /** Holes to highlight (component pins, jumper ends or the net's solder points). */
    @NonNull
    public final List<Hole> holes;

    /** Final step: multimeter pairs. */
    @NonNull
    public final List<ContinuityCheckBuilder.CheckPair> checks;

    private AssemblyStep(@NonNull Builder b) {
        kind = b.kind;
        completed = b.completed;
        componentId = b.componentId;
        designator = b.designator;
        valueLabel = b.valueLabel;
        category = b.category;
        polarized = b.polarized;
        polarityMark = b.polarityMark;
        markerHole = b.markerHole;
        netId = b.netId;
        netName = b.netName;
        netType = b.netType;
        segmentIds = Collections.unmodifiableList(new ArrayList<>(b.segmentIds));
        pinLabels = Collections.unmodifiableList(new ArrayList<>(b.pinLabels));
        holes = Collections.unmodifiableList(new ArrayList<>(b.holes));
        checks = Collections.unmodifiableList(new ArrayList<>(b.checks));
    }

    /** Hole labels joined with ", " (e.g. {@code "D4, D8"}). */
    @NonNull
    public String holeLabels() {
        StringBuilder sb = new StringBuilder();
        for (Hole h : holes) {
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(h.label);
        }
        return sb.toString();
    }

    @Override
    public String toString() {
        return kind + (kind == Kind.COMPONENT ? " " + designator : " " + netName)
                + (completed ? " ✓" : "");
    }

    /** Mutable builder used by {@link AssemblyPlanBuilder}. */
    static final class Builder {
        final Kind kind;
        boolean completed;
        long componentId = -1L;
        String designator = "";
        String valueLabel = "";
        ComponentCategory category;
        boolean polarized;
        PolarityMark polarityMark = PolarityMark.NONE;
        Hole markerHole;
        long netId = -1L;
        String netName = "";
        NetType netType;
        final List<Long> segmentIds = new ArrayList<>();
        final List<String> pinLabels = new ArrayList<>();
        final List<Hole> holes = new ArrayList<>();
        final List<ContinuityCheckBuilder.CheckPair> checks = new ArrayList<>();

        Builder(@NonNull Kind kind) {
            this.kind = kind;
        }

        AssemblyStep build() {
            return new AssemblyStep(this);
        }
    }
}
