package com.sic.proto.domain.engineering;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.sic.proto.data.entity.ComponentInstanceEntity;
import com.sic.proto.data.entity.ComponentTemplateEntity;
import com.sic.proto.data.entity.NetEntity;
import com.sic.proto.data.entity.PinInstanceEntity;
import com.sic.proto.data.model.ComponentCategory;
import com.sic.proto.data.model.ComponentWithPins;
import com.sic.proto.data.model.NetType;
import com.sic.proto.data.model.NetWithPins;
import com.sic.proto.data.model.PinRole;
import com.sic.proto.data.model.ProjectWithDetails;
import com.sic.proto.domain.PartTraits;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Checks polarized components for reverse polarity connections and verifies component voltage
 * ratings against the circuit supply voltage (including 20% headroom for electrolytic capacitors).
 */
public final class PolarityAndVoltageChecker {
    /** Recommended minimum voltage rating multiplier for electrolytic capacitors (+20% headroom). */
    public static final double ELECTROLYTIC_MIN_HEADROOM_MULTIPLIER = 1.20;

    private PolarityAndVoltageChecker() {
    }

    /**
     * Runs polarity and voltage rating checks on all components in {@code project}.
     *
     * @param project        project with components and nets
     * @param supplyVoltageV nominal supply voltage in volts ({@code <= 0} disables voltage checks)
     * @return list of polarity and voltage findings
     */
    @NonNull
    public static List<EngineeringFinding> check(
            @NonNull ProjectWithDetails project, double supplyVoltageV) {
        Map<Long, NetEntity> netsById = new HashMap<>();
        for (NetWithPins nwp : project.getNets()) {
            if (nwp != null && nwp.net != null) {
                netsById.put(nwp.net.id, nwp.net);
            }
        }

        List<EngineeringFinding> findings = new ArrayList<>();
        boolean projectHasNets = !netsById.isEmpty();

        for (ComponentWithPins cwp : project.getComponents()) {
            if (cwp == null || cwp.component == null) {
                continue;
            }
            ComponentInstanceEntity comp = cwp.component;
            ComponentTemplateEntity tmpl = cwp.template;
            ComponentCategory category = tmpl != null ? tmpl.category : ComponentCategory.OTHER;

            checkPolarity(cwp, category, tmpl, netsById, findings);

            if (supplyVoltageV > 0.0 && comp.ratedVoltageV > 0.0) {
                boolean connected = hasConnectedPin(cwp, netsById);
                if (connected || !projectHasNets) {
                    checkVoltage(comp, category, tmpl, supplyVoltageV, findings);
                }
            }
        }

        return findings;
    }

    private static void checkPolarity(
            @NonNull ComponentWithPins cwp,
            @NonNull ComponentCategory category,
            @Nullable ComponentTemplateEntity tmpl,
            @NonNull Map<Long, NetEntity> netsById,
            @NonNull List<EngineeringFinding> findings) {
        ComponentInstanceEntity comp = cwp.component;

        if (category == ComponentCategory.LED || category == ComponentCategory.DIODE) {
            if (PartTraits.worksInReverseBias(tmpl)) {
                return; // Cathode to plus is how a Zener diode or a photodiode is meant to work.
            }
            NetEntity anodeNet = null;
            NetEntity cathodeNet = null;
            String anodeName = "A";
            for (PinInstanceEntity pin : cwp.getPins()) {
                NetEntity net = pin.netId != null ? netsById.get(pin.netId) : null;
                if (pin.role == PinRole.ANODE) {
                    anodeNet = net;
                    anodeName = pin.pinName;
                } else if (pin.role == PinRole.CATHODE) {
                    cathodeNet = net;
                }
            }
            if (anodeNet != null && cathodeNet != null
                    && anodeNet.netType == NetType.GND
                    && isPowerLike(cathodeNet.netType)) {
                findings.add(new EngineeringFinding(
                        EngineeringFinding.Severity.ERROR,
                        EngineeringFinding.Category.POLARITY,
                        EngineeringFinding.Code.REVERSE_POLARITY,
                        comp.designator,
                        comp.designator,
                        anodeName,
                        anodeNet.name));
            }
            return;
        }

        if (ThermalAnalyzer.isElectrolyticCapacitor(category, tmpl)) {
            for (PinInstanceEntity pin : cwp.getPins()) {
                NetEntity net = pin.netId != null ? netsById.get(pin.netId) : null;
                if (net == null) {
                    continue;
                }
                if (pin.role == PinRole.POWER_POS && net.netType == NetType.GND) {
                    findings.add(new EngineeringFinding(
                            EngineeringFinding.Severity.ERROR,
                            EngineeringFinding.Category.POLARITY,
                            EngineeringFinding.Code.REVERSE_POLARITY,
                            comp.designator,
                            comp.designator,
                            pin.pinName,
                            net.name));
                    return;
                }
                if (pin.role == PinRole.POWER_NEG && isPowerLike(net.netType)) {
                    findings.add(new EngineeringFinding(
                            EngineeringFinding.Severity.ERROR,
                            EngineeringFinding.Category.POLARITY,
                            EngineeringFinding.Code.REVERSE_POLARITY,
                            comp.designator,
                            comp.designator,
                            pin.pinName,
                            net.name));
                    return;
                }
            }
        }
    }

    private static void checkVoltage(
            @NonNull ComponentInstanceEntity comp,
            @NonNull ComponentCategory category,
            @Nullable ComponentTemplateEntity tmpl,
            double supplyVoltageV,
            @NonNull List<EngineeringFinding> findings) {
        if (supplyVoltageV > comp.ratedVoltageV + 1e-9) {
            findings.add(new EngineeringFinding(
                    EngineeringFinding.Severity.ERROR,
                    EngineeringFinding.Category.VOLTAGE,
                    EngineeringFinding.Code.VOLTAGE_EXCEEDED,
                    comp.designator,
                    comp.designator,
                    fmt1(supplyVoltageV),
                    fmt1(comp.ratedVoltageV)));
            return;
        }

        if (ThermalAnalyzer.isElectrolyticCapacitor(category, tmpl)) {
            double minRecommendedV = supplyVoltageV * ELECTROLYTIC_MIN_HEADROOM_MULTIPLIER;
            if (comp.ratedVoltageV + 1e-9 < minRecommendedV) {
                findings.add(new EngineeringFinding(
                        EngineeringFinding.Severity.WARNING,
                        EngineeringFinding.Category.VOLTAGE,
                        EngineeringFinding.Code.ELECTROLYTIC_VOLTAGE_MARGIN_LOW,
                        comp.designator,
                        comp.designator,
                        fmt1(supplyVoltageV),
                        fmt1(comp.ratedVoltageV),
                        fmt1(minRecommendedV)));
            }
        }
    }

    private static boolean hasConnectedPin(
            @NonNull ComponentWithPins cwp, @NonNull Map<Long, NetEntity> netsById) {
        for (PinInstanceEntity pin : cwp.getPins()) {
            if (pin.netId != null && netsById.containsKey(pin.netId)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isPowerLike(@NonNull NetType netType) {
        return netType == NetType.POWER || netType == NetType.HIGH_CURRENT;
    }

    private static String fmt1(double value) {
        return String.format(Locale.US, "%.1f", value);
    }
}
