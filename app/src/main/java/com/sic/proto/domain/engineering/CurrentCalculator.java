package com.sic.proto.domain.engineering;

import androidx.annotation.NonNull;

import com.sic.proto.data.entity.NetEntity;
import com.sic.proto.data.model.BoardGeometry;
import com.sic.proto.data.model.NetType;
import com.sic.proto.data.model.NetWithPins;
import com.sic.proto.data.model.ProjectWithDetails;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Pure Java trace width and hookup wire gauge calculator.
 *
 * <p>For single-sided etched PCBs uses the IPC-2221 external-layer formula
 * ({@code k = 0.048}, {@code b = 0.44}, {@code c = 0.725}) for 1 oz (35 µm) copper at
 * {@code ΔT = 10 °C}, clamped to a DIY etching minimum of {@code 0.40 mm} ({@code 40} units).
 *
 * <p>For perfboard wiring selects the smallest standard hookup wire gauge from
 * {@code AWG 28, 26, 24, 22, 20, 18} meeting a conservative {@code 3.0 A/mm²} copper current
 * density.
 */
public final class CurrentCalculator {
    /** IPC-2221 constant for external copper layers. */
    public static final double IPC_K_EXTERNAL = 0.048;
    public static final double IPC_B = 0.44;
    public static final double IPC_C = 0.725;
    /** Target temperature rise in degrees Celsius. */
    public static final double DEFAULT_TEMP_RISE_C = 10.0;
    /** 1 oz/ft² copper thickness in mils (35 µm ≈ 1.378 mil). */
    public static final double COPPER_1OZ_MILS = 35.0 / 25.4;
    /** Millimeters per mil. */
    private static final double MM_PER_MIL = 0.0254;
    /** Minimum manufacturable trace width for DIY home etching (0.40 mm = 40 board units). */
    public static final double MIN_ETCHED_TRACE_WIDTH_MM = 0.40;
    public static final int MIN_ETCHED_TRACE_WIDTH_UNITS = 40;
    /** Conservative current density for perfboard hookup wire sizing (A/mm²). */
    public static final double WIRE_CURRENT_DENSITY_A_PER_MM2 = 3.0;

    private static final int[] STANDARD_AWGS = {28, 26, 24, 22, 20, 18};
    private static final double[] STANDARD_AWG_AREAS_MM2 = {
            0.081, // AWG 28
            0.129, // AWG 26
            0.205, // AWG 24
            0.326, // AWG 22
            0.518, // AWG 20
            0.823  // AWG 18
    };

    private CurrentCalculator() {
    }

    /** Immutable trace width and wire gauge recommendation for a given current. */
    public static final class CurrentSpec {
        public final double currentMa;
        /** Raw IPC-2221 width in mm before applying the DIY 0.40 mm floor. */
        public final double theoreticalTraceWidthMm;
        /** Recommended etched PCB trace width in mm ({@code >= 0.40 mm}). */
        public final double recommendedTraceWidthMm;
        /** Recommended etched PCB trace width in board units ({@code 0.01 mm}, {@code >= 40}). */
        public final int recommendedTraceWidthUnits;
        /** Minimum copper wire cross-section in mm² for perfboard wiring. */
        public final double minWireCrossSectionMm2;
        /** Recommended standard wire gauge (one of 28, 26, 24, 22, 20, 18). */
        public final int recommendedAwg;
        /** Nominal cross-sectional area of {@link #recommendedAwg} in mm². */
        public final double recommendedAwgAreaMm2;

        public CurrentSpec(
                double currentMa,
                double theoreticalTraceWidthMm,
                double recommendedTraceWidthMm,
                int recommendedTraceWidthUnits,
                double minWireCrossSectionMm2,
                int recommendedAwg,
                double recommendedAwgAreaMm2) {
            this.currentMa = currentMa;
            this.theoreticalTraceWidthMm = theoreticalTraceWidthMm;
            this.recommendedTraceWidthMm = recommendedTraceWidthMm;
            this.recommendedTraceWidthUnits = recommendedTraceWidthUnits;
            this.minWireCrossSectionMm2 = minWireCrossSectionMm2;
            this.recommendedAwg = recommendedAwg;
            this.recommendedAwgAreaMm2 = recommendedAwgAreaMm2;
        }

        @Override
        public String toString() {
            return String.format(
                    Locale.US,
                    "CurrentSpec{%.1fmA -> trace=%.2fmm (%du), wire>=%.3fmm2 (AWG %d)}",
                    currentMa, recommendedTraceWidthMm, recommendedTraceWidthUnits,
                    minWireCrossSectionMm2, recommendedAwg);
        }
    }

    /** Per-net current sizing summary. */
    public static final class NetCurrentSpec {
        public final long netId;
        @NonNull
        public final String netName;
        @NonNull
        public final NetType netType;
        @NonNull
        public final CurrentSpec spec;

        public NetCurrentSpec(
                long netId,
                @NonNull String netName,
                @NonNull NetType netType,
                @NonNull CurrentSpec spec) {
            this.netId = netId;
            this.netName = netName;
            this.netType = netType;
            this.spec = spec;
        }
    }

    /**
     * Computes IPC-2221 trace width (1 oz copper, ΔT = 10 °C, floor 0.40 mm) and perfboard
     * hookup wire cross-section / AWG for {@code currentMa}.
     *
     * @param currentMa expected current in milliamperes (negative values are clamped to 0)
     * @return immutable sizing specification
     */
    @NonNull
    public static CurrentSpec calculate(double currentMa) {
        double safeMa = Math.max(0.0, currentMa);
        double currentA = safeMa / 1000.0;

        double theoreticalWidthMm;
        if (currentA <= 0.0) {
            theoreticalWidthMm = 0.0;
        } else {
            double areaMil2 = Math.pow(
                    currentA / (IPC_K_EXTERNAL * Math.pow(DEFAULT_TEMP_RISE_C, IPC_B)),
                    1.0 / IPC_C);
            double widthMils = areaMil2 / COPPER_1OZ_MILS;
            theoreticalWidthMm = widthMils * MM_PER_MIL;
        }

        double recommendedWidthMm = Math.max(MIN_ETCHED_TRACE_WIDTH_MM, theoreticalWidthMm);
        int recommendedWidthUnits = Math.max(
                MIN_ETCHED_TRACE_WIDTH_UNITS,
                (int) Math.ceil(recommendedWidthMm * BoardGeometry.UNITS_PER_MM - 1e-9));

        double minWireAreaMm2 = currentA / WIRE_CURRENT_DENSITY_A_PER_MM2;
        int chosenIdx = STANDARD_AWGS.length - 1;
        for (int i = 0; i < STANDARD_AWGS.length; i++) {
            if (STANDARD_AWG_AREAS_MM2[i] >= minWireAreaMm2 - 1e-9) {
                chosenIdx = i;
                break;
            }
        }

        return new CurrentSpec(
                safeMa,
                theoreticalWidthMm,
                recommendedWidthMm,
                recommendedWidthUnits,
                minWireAreaMm2,
                STANDARD_AWGS[chosenIdx],
                STANDARD_AWG_AREAS_MM2[chosenIdx]);
    }

    /** Convenience method returning recommended trace width in board units ({@code 0.01 mm}). */
    public static int recommendedTraceWidthUnits(double currentMa) {
        return calculate(currentMa).recommendedTraceWidthUnits;
    }

    /** Computes current sizing specifications for all nets in a project. */
    @NonNull
    public static List<NetCurrentSpec> calculateForProject(@NonNull ProjectWithDetails project) {
        List<NetWithPins> nets = project.getNets();
        List<NetCurrentSpec> result = new ArrayList<>(nets.size());
        for (NetWithPins nwp : nets) {
            if (nwp == null || nwp.net == null) {
                continue;
            }
            NetEntity net = nwp.net;
            result.add(new NetCurrentSpec(
                    net.id,
                    net.name,
                    net.netType,
                    calculate(net.expectedCurrentMa)));
        }
        return Collections.unmodifiableList(result);
    }
}
