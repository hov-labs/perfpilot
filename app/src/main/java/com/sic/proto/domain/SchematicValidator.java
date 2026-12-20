package com.sic.proto.domain;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.sic.proto.data.entity.NetEntity;
import com.sic.proto.data.entity.PinInstanceEntity;
import com.sic.proto.data.model.ComponentCategory;
import com.sic.proto.data.model.ComponentWithPins;
import com.sic.proto.data.model.NetType;
import com.sic.proto.data.model.NetWithPins;
import com.sic.proto.data.model.PinRole;
import com.sic.proto.data.model.ProjectWithDetails;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Rule-based schematic checks (project bible, section 7). Pure Java: no Android UI, no database.
 *
 * <p>Pin membership is taken from the component pins ({@code PinInstanceEntity.netId}), which is
 * the single source of truth; the pin lists inside {@link NetWithPins} are not needed.
 */
public final class SchematicValidator {

    private SchematicValidator() {
    }

    /** Runs all checks. Errors come first, then warnings; order within a group is stable. */
    @NonNull
    public static List<ValidationIssue> validate(@Nullable ProjectWithDetails details) {
        List<ValidationIssue> errors = new ArrayList<>();
        List<ValidationIssue> warnings = new ArrayList<>();
        if (details == null) {
            return errors;
        }

        Map<Long, NetEntity> nets = new HashMap<>();
        for (NetWithPins nwp : details.getNets()) {
            if (nwp.net != null) {
                nets.put(nwp.net.id, nwp.net);
            }
        }
        Map<Long, List<PinInstanceEntity>> pinsByNet = new HashMap<>();
        for (Long netId : nets.keySet()) {
            pinsByNet.put(netId, new ArrayList<>());
        }

        for (ComponentWithPins cwp : details.getComponents()) {
            if (cwp.component == null) {
                continue;
            }
            for (PinInstanceEntity pin : cwp.getPins()) {
                List<PinInstanceEntity> netPins =
                        pin.netId != null ? pinsByNet.get(pin.netId) : null;
                if (netPins != null) {
                    netPins.add(pin);
                } else {
                    // netId == null, or points to a net that no longer exists.
                    warnings.add(new ValidationIssue(ValidationIssue.Severity.WARNING,
                            ValidationIssue.Code.UNCONNECTED_PIN,
                            cwp.component.designator, pinLabel(pin)));
                }
            }
        }

        for (NetWithPins nwp : details.getNets()) {
            if (nwp.net == null) {
                continue;
            }
            NetEntity net = nwp.net;
            List<PinInstanceEntity> pins = pinsByNet.get(net.id);
            if (pins.size() < 2) {
                warnings.add(new ValidationIssue(ValidationIssue.Severity.WARNING,
                        ValidationIssue.Code.SINGLE_PIN_NET, net.name, String.valueOf(pins.size())));
            }
            if (isPowerGroundShort(net, pins)) {
                errors.add(new ValidationIssue(ValidationIssue.Severity.ERROR,
                        ValidationIssue.Code.POWER_GROUND_SHORT, net.name));
            }
        }

        for (ComponentWithPins cwp : details.getComponents()) {
            if (cwp.component == null || cwp.template == null
                    || cwp.template.category != ComponentCategory.LED) {
                continue;
            }
            NetEntity powerNet = null;
            NetEntity groundNet = null;
            for (PinInstanceEntity pin : cwp.getPins()) {
                NetEntity net = pin.netId != null ? nets.get(pin.netId) : null;
                if (net == null) {
                    continue;
                }
                if (net.netType == NetType.POWER) {
                    powerNet = net;
                } else if (net.netType == NetType.GND) {
                    groundNet = net;
                }
            }
            // Both LED pins sit directly on the rails, so no resistor can be in series.
            if (powerNet != null && groundNet != null) {
                warnings.add(new ValidationIssue(ValidationIssue.Severity.WARNING,
                        ValidationIssue.Code.LED_NO_RESISTOR,
                        cwp.component.designator, powerNet.name, groundNet.name));
            }
        }

        errors.addAll(warnings);
        return errors;
    }

    private static boolean isPowerGroundShort(
            @NonNull NetEntity net, @NonNull List<PinInstanceEntity> pins) {
        boolean hasPos = false;
        boolean hasNeg = false;
        for (PinInstanceEntity pin : pins) {
            if (pin.role == PinRole.POWER_POS) {
                hasPos = true;
            } else if (pin.role == PinRole.POWER_NEG) {
                hasNeg = true;
            }
        }
        return (hasPos && hasNeg)
                || (net.netType == NetType.POWER && hasNeg)
                || (net.netType == NetType.GND && hasPos);
    }

    /** {@code "8 (VCC)"} when the pin has a name, otherwise just {@code "1"}. */
    @NonNull
    public static String pinLabel(@NonNull PinInstanceEntity pin) {
        String number = String.valueOf(pin.pinNumber);
        String name = pin.pinName.trim();
        return name.isEmpty() || name.equals(number) ? number : number + " (" + name + ")";
    }

    /** Count issues of the given severity. */
    public static int count(
            @NonNull List<ValidationIssue> issues, @NonNull ValidationIssue.Severity severity) {
        int n = 0;
        for (ValidationIssue issue : issues) {
            if (issue.severity == severity) {
                n++;
            }
        }
        return n;
    }
}
