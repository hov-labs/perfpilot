package com.sic.proto.domain.engineering;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.sic.proto.data.entity.ComponentInstanceEntity;
import com.sic.proto.data.entity.ComponentTemplateEntity;
import com.sic.proto.data.entity.NetEntity;
import com.sic.proto.data.entity.PinInstanceEntity;
import com.sic.proto.data.model.BoardGeometry;
import com.sic.proto.data.model.ComponentCategory;
import com.sic.proto.data.model.ComponentWithPins;
import com.sic.proto.data.model.IntPoint;
import com.sic.proto.data.model.IntRect;
import com.sic.proto.data.model.NetType;
import com.sic.proto.data.model.NetWithPins;
import com.sic.proto.data.model.ProjectWithDetails;
import com.sic.proto.data.seed.BuiltInTemplates;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Rule-based thermal dissipation and clearance analyzer for resistors, transistors, voltage
 * regulators, ICs, and nearby electrolytic capacitors (no SPICE simulation).
 */
public final class ThermalAnalyzer {
    /** Resistor power load warning threshold (70% of rated wattage). */
    public static final double RESISTOR_LOAD_WARNING_RATIO = 0.70;
    /** Heatsink recommendation threshold for TO-220 packages (Watts). */
    public static final double TO220_HEATSINK_THRESHOLD_W = 1.0;
    /** Heatsink / derating threshold for TO-92 packages (Watts). */
    public static final double TO92_HEATSINK_THRESHOLD_W = 0.5;
    /** Minimum dissipation (Watts) for a component to be treated as a heat source for clearance. */
    public static final double HOT_COMPONENT_MIN_POWER_W = 0.5;
    /** Minimum clearance between an electrolytic capacitor and a hot component (5.0 mm = 500 u). */
    public static final int MIN_THERMAL_CLEARANCE_UNITS = 500;

    // Matches values like "330", "330R", "4.7k", "4,7 кОм", "10kOhm", "1M", "4k7", "2R2"
    private static final Pattern RESISTANCE_SHORTHAND =
            Pattern.compile("(?iu)^\\s*(\\d+)([rkmк])(\\d+)\\s*$");
    private static final Pattern RESISTANCE_STANDARD =
            Pattern.compile("(?iu)^\\s*(\\d+(?:[.,]\\d+)?)\\s*(kohm|ком|mohm|мом|ohm|ом|m|k|к|r)?\\s*$");

    private ThermalAnalyzer() {
    }

    /** Per-component power estimation summary. */
    public static final class ComponentThermalInfo {
        public final long componentId;
        @NonNull
        public final String designator;
        public final double estimatedPowerW;
        public final double ratedPowerW;
        public final boolean hot;

        public ComponentThermalInfo(
                long componentId,
                @NonNull String designator,
                double estimatedPowerW,
                double ratedPowerW,
                boolean hot) {
            this.componentId = componentId;
            this.designator = designator;
            this.estimatedPowerW = estimatedPowerW;
            this.ratedPowerW = ratedPowerW;
            this.hot = hot;
        }
    }

    /** Result of running {@link ThermalAnalyzer}. */
    public static final class ThermalResult {
        @NonNull
        public final List<ComponentThermalInfo> componentInfos;
        @NonNull
        public final List<EngineeringFinding> findings;

        public ThermalResult(
                @NonNull List<ComponentThermalInfo> componentInfos,
                @NonNull List<EngineeringFinding> findings) {
            this.componentInfos = Collections.unmodifiableList(componentInfos);
            this.findings = Collections.unmodifiableList(findings);
        }
    }

    /**
     * Analyzes thermal load, heatsink requirements, and electrolytic capacitor thermal clearance.
     *
     * @param project        project with components and nets
     * @param supplyVoltageV nominal supply voltage in volts ({@code <= 0} if unknown)
     * @return thermal estimation info and structured findings
     */
    @NonNull
    public static ThermalResult analyze(
            @NonNull ProjectWithDetails project, double supplyVoltageV) {
        Map<Long, NetEntity> netsById = new HashMap<>();
        for (NetWithPins nwp : project.getNets()) {
            if (nwp != null && nwp.net != null) {
                netsById.put(nwp.net.id, nwp.net);
            }
        }

        List<ComponentWithPins> components = project.getComponents();
        List<ComponentThermalInfo> infos = new ArrayList<>(components.size());
        List<EngineeringFinding> findings = new ArrayList<>();

        List<PlacedHotComponent> hotComponents = new ArrayList<>();
        List<PlacedCapacitor> electrolyticCaps = new ArrayList<>();

        for (ComponentWithPins cwp : components) {
            if (cwp == null || cwp.component == null) {
                continue;
            }
            ComponentInstanceEntity comp = cwp.component;
            ComponentTemplateEntity tmpl = cwp.template;
            ComponentCategory category = tmpl != null ? tmpl.category : ComponentCategory.OTHER;
            String tmplCode = tmpl != null ? tmpl.code : "";
            double ratedPowerW = comp.ratedPowerW > 0.0
                    ? comp.ratedPowerW
                    : (tmpl != null ? tmpl.defaultPowerMaxW : 0.0);

            double estPowerW = estimatePowerW(cwp, category, tmplCode, supplyVoltageV, netsById);
            boolean flaggedHot = estPowerW >= HOT_COMPONENT_MIN_POWER_W;

            if (category == ComponentCategory.RESISTOR && ratedPowerW > 0.0
                    && estPowerW > RESISTOR_LOAD_WARNING_RATIO * ratedPowerW) {
                double loadPercent = (estPowerW / ratedPowerW) * 100.0;
                findings.add(new EngineeringFinding(
                        EngineeringFinding.Severity.WARNING,
                        EngineeringFinding.Category.THERMAL,
                        EngineeringFinding.Code.RESISTOR_HIGH_LOAD,
                        comp.designator,
                        comp.designator,
                        fmt2(estPowerW),
                        fmt2(ratedPowerW),
                        String.format(Locale.US, "%.0f", loadPercent)));
                flaggedHot = true;
            }

            if (isTo220(tmplCode) && estPowerW > TO220_HEATSINK_THRESHOLD_W) {
                findings.add(new EngineeringFinding(
                        EngineeringFinding.Severity.WARNING,
                        EngineeringFinding.Category.THERMAL,
                        EngineeringFinding.Code.HEATSINK_RECOMMENDED,
                        comp.designator,
                        comp.designator,
                        "TO-220",
                        fmt2(estPowerW),
                        fmt2(TO220_HEATSINK_THRESHOLD_W)));
                flaggedHot = true;
            } else if (isTo92(tmplCode) && estPowerW > TO92_HEATSINK_THRESHOLD_W) {
                findings.add(new EngineeringFinding(
                        EngineeringFinding.Severity.WARNING,
                        EngineeringFinding.Category.THERMAL,
                        EngineeringFinding.Code.HEATSINK_RECOMMENDED,
                        comp.designator,
                        comp.designator,
                        "TO-92",
                        fmt2(estPowerW),
                        fmt2(TO92_HEATSINK_THRESHOLD_W)));
                flaggedHot = true;
            }

            infos.add(new ComponentThermalInfo(
                    comp.id, comp.designator, estPowerW, ratedPowerW, flaggedHot));

            if (comp.isPlaced) {
                IntRect bounds = computeBounds(cwp);
                if (flaggedHot) {
                    hotComponents.add(new PlacedHotComponent(comp.id, comp.designator, bounds));
                }
                if (isElectrolyticCapacitor(category, tmpl)) {
                    electrolyticCaps.add(new PlacedCapacitor(comp.id, comp.designator, bounds));
                }
            }
        }

        // Check thermal clearance between every placed electrolytic capacitor and every hot component.
        for (PlacedCapacitor cap : electrolyticCaps) {
            for (PlacedHotComponent hot : hotComponents) {
                if (cap.id == hot.id) {
                    continue;
                }
                double distUnits = rectDistanceUnits(cap.bounds, hot.bounds);
                if (distUnits < MIN_THERMAL_CLEARANCE_UNITS) {
                    findings.add(new EngineeringFinding(
                            EngineeringFinding.Severity.WARNING,
                            EngineeringFinding.Category.THERMAL,
                            EngineeringFinding.Code.THERMAL_CLEARANCE_LOW,
                            cap.designator,
                            cap.designator,
                            hot.designator,
                            fmt2(distUnits / BoardGeometry.UNITS_PER_MM),
                            fmt2(MIN_THERMAL_CLEARANCE_UNITS / (double) BoardGeometry.UNITS_PER_MM)));
                }
            }
        }

        return new ThermalResult(infos, findings);
    }

    /**
     * Parses a resistor value label (e.g. {@code "330R"}, {@code "4.7k"}, {@code "10 кОм"},
     * {@code "4k7"}, {@code "1M"}) into Ohms, or returns {@code -1.0} if not parseable.
     */
    public static double parseResistanceOhms(@Nullable String valueLabel) {
        if (valueLabel == null) {
            return -1.0;
        }
        String trimmed = valueLabel.trim();
        if (trimmed.isEmpty()) {
            return -1.0;
        }

        Matcher shorthand = RESISTANCE_SHORTHAND.matcher(trimmed);
        if (shorthand.matches()) {
            String whole = shorthand.group(1);
            String mult = shorthand.group(2).toLowerCase(Locale.ROOT);
            String frac = shorthand.group(3);
            double base = Double.parseDouble(whole + "." + frac);
            if ("k".equals(mult) || "к".equals(mult)) {
                return base * 1_000.0;
            }
            if ("m".equals(mult)) {
                return base * 1_000_000.0;
            }
            return base;
        }

        Matcher std = RESISTANCE_STANDARD.matcher(trimmed);
        if (std.matches()) {
            String numStr = std.group(1).replace(',', '.');
            double base = Double.parseDouble(numStr);
            String unit = std.group(2);
            if (unit == null || unit.isEmpty()) {
                return base;
            }
            String u = unit.toLowerCase(Locale.ROOT);
            if (u.startsWith("k") || u.startsWith("к")) {
                return base * 1_000.0;
            }
            if (u.startsWith("m") || u.startsWith("м")) {
                return base * 1_000_000.0;
            }
            return base;
        }
        return -1.0;
    }

    private static double estimatePowerW(
            @NonNull ComponentWithPins cwp,
            @NonNull ComponentCategory category,
            @NonNull String tmplCode,
            double supplyVoltageV,
            @NonNull Map<Long, NetEntity> netsById) {
        ComponentInstanceEntity comp = cwp.component;
        double currentA = Math.max(0.0, comp.expectedCurrentMa) / 1000.0;

        if (category == ComponentCategory.RESISTOR) {
            double ohms = parseResistanceOhms(comp.valueLabel);
            if (currentA > 0.0 && ohms > 0.0) {
                return currentA * currentA * ohms;
            }
            if (currentA > 0.0) {
                double refV = supplyVoltageV > 0.0 ? supplyVoltageV : Math.max(0.0, comp.ratedVoltageV);
                return currentA * refV;
            }
            if (ohms > 0.0 && supplyVoltageV > 0.0 && connectsPowerToGround(cwp, netsById)) {
                return (supplyVoltageV * supplyVoltageV) / ohms;
            }
            return 0.0;
        }

        if (category == ComponentCategory.TRANSISTOR || category == ComponentCategory.IC) {
            if (currentA <= 0.0) {
                return 0.0;
            }
            double dropV = estimateVoltageDropV(comp, tmplCode, supplyVoltageV);
            return currentA * dropV;
        }

        return 0.0;
    }

    private static double estimateVoltageDropV(
            @NonNull ComponentInstanceEntity comp,
            @NonNull String tmplCode,
            double supplyVoltageV) {
        double regOutV = inferLinearRegulatorOutputV(comp.valueLabel);
        if (regOutV > 0.0 && supplyVoltageV > regOutV) {
            return supplyVoltageV - regOutV;
        }
        if (supplyVoltageV > 0.0) {
            return supplyVoltageV;
        }
        if (comp.ratedVoltageV > 0.0 && regOutV > 0.0 && comp.ratedVoltageV > regOutV) {
            return comp.ratedVoltageV - regOutV;
        }
        return Math.max(0.0, comp.ratedVoltageV);
    }

    private static double inferLinearRegulatorOutputV(@Nullable String valueLabel) {
        if (valueLabel == null) {
            return -1.0;
        }
        String upper = valueLabel.toUpperCase(Locale.US);
        if (upper.contains("7805")) {
            return 5.0;
        }
        if (upper.contains("7809")) {
            return 9.0;
        }
        if (upper.contains("7812")) {
            return 12.0;
        }
        if (upper.contains("7833") || upper.contains("1117-3.3") || upper.contains("3.3V")) {
            return 3.3;
        }
        return -1.0;
    }

    private static boolean connectsPowerToGround(
            @NonNull ComponentWithPins cwp, @NonNull Map<Long, NetEntity> netsById) {
        boolean hasPower = false;
        boolean hasGnd = false;
        for (PinInstanceEntity pin : cwp.getPins()) {
            NetEntity net = pin.netId != null ? netsById.get(pin.netId) : null;
            if (net == null) {
                continue;
            }
            if (net.netType == NetType.POWER || net.netType == NetType.HIGH_CURRENT) {
                hasPower = true;
            } else if (net.netType == NetType.GND) {
                hasGnd = true;
            }
        }
        return hasPower && hasGnd;
    }

    static boolean isElectrolyticCapacitor(
            @NonNull ComponentCategory category, @Nullable ComponentTemplateEntity tmpl) {
        if (category != ComponentCategory.CAPACITOR) {
            return false;
        }
        if (tmpl == null) {
            return false;
        }
        return tmpl.isPolarized
                || tmpl.code.toUpperCase(Locale.US).contains("CAP_ELEC");
    }

    private static boolean isTo220(@NonNull String code) {
        if (BuiltInTemplates.CODE_REGULATOR_TO220.equals(code)) {
            return true;
        }
        String u = code.toUpperCase(Locale.US);
        return u.contains("TO220") || u.contains("TO-220");
    }

    private static boolean isTo92(@NonNull String code) {
        if (BuiltInTemplates.CODE_TRANSISTOR_TO92.equals(code)) {
            return true;
        }
        String u = code.toUpperCase(Locale.US);
        return u.contains("TO92") || u.contains("TO-92");
    }

    @NonNull
    static IntRect computeBounds(@NonNull ComponentWithPins cwp) {
        ComponentInstanceEntity comp = cwp.component;
        List<PinInstanceEntity> pins = cwp.getPins();
        List<IntPoint> local = new ArrayList<>(pins.size());
        for (PinInstanceEntity p : pins) {
            local.add(new IntPoint(p.dxUnits, p.dyUnits));
        }
        int rot = BoardGeometry.isValidRotationDeg(comp.rotationDeg)
                ? BoardGeometry.normalizeRotationDeg(comp.rotationDeg)
                : 0;
        return BoardGeometry.getComponentBounds(
                comp.xUnits, comp.yUnits,
                Math.max(0, comp.widthUnits), Math.max(0, comp.heightUnits),
                rot, local);
    }

    static double rectDistanceUnits(@NonNull IntRect a, @NonNull IntRect b) {
        int gapX = Math.max(0, Math.max(a.leftUnits - b.rightUnits, b.leftUnits - a.rightUnits));
        int gapY = Math.max(0, Math.max(a.topUnits - b.bottomUnits, b.topUnits - a.bottomUnits));
        return Math.hypot(gapX, gapY);
    }

    private static String fmt2(double value) {
        return String.format(Locale.US, "%.2f", value);
    }

    private static final class PlacedHotComponent {
        final long id;
        final String designator;
        final IntRect bounds;

        PlacedHotComponent(long id, String designator, IntRect bounds) {
            this.id = id;
            this.designator = designator;
            this.bounds = bounds;
        }
    }

    private static final class PlacedCapacitor {
        final long id;
        final String designator;
        final IntRect bounds;

        PlacedCapacitor(long id, String designator, IntRect bounds) {
            this.id = id;
            this.designator = designator;
            this.bounds = bounds;
        }
    }
}
