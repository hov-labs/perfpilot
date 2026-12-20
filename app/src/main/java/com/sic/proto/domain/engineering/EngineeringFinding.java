package com.sic.proto.domain.engineering;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Structured engineering analysis finding (severity, category, localizable code, and raw parameters)
 * without hardcoded UI text.
 */
public final class EngineeringFinding {

    public enum Severity {
        ERROR,
        WARNING,
        INFO
    }

    public enum Category {
        CURRENT,
        THERMAL,
        EMC,
        POLARITY,
        VOLTAGE
    }

    public enum Code {
        /** Resistor estimated power exceeds 70% of its rated power. */
        RESISTOR_HIGH_LOAD,
        /** TO-220 (>1.0 W) or TO-92 (>0.5 W) power dissipation requires a heatsink or derating. */
        HEATSINK_RECOMMENDED,
        /** Electrolytic capacitor is placed closer than 5 mm to a hot component. */
        THERMAL_CLEARANCE_LOW,
        /** Placed IC has no POWER/GND decoupling capacitor within 15 mm. */
        MISSING_DECOUPLING_CAP,
        /** Sensitive signal net exceeds 50 mm total length. */
        SENSITIVE_NET_TOO_LONG,
        /** Sensitive signal net runs closer than 5 mm to a high-current net. */
        SENSITIVE_NEAR_HIGH_CURRENT,
        /** Polarized LED, diode, or electrolytic capacitor is connected in reverse polarity. */
        REVERSE_POLARITY,
        /** Circuit supply voltage exceeds component rated maximum voltage. */
        VOLTAGE_EXCEEDED,
        /** Electrolytic capacitor has less than 20% voltage rating headroom above supply voltage. */
        ELECTROLYTIC_VOLTAGE_MARGIN_LOW
    }

    @NonNull
    public final Severity severity;
    @NonNull
    public final Category category;
    @NonNull
    public final Code code;
    @Nullable
    public final String target;
    @NonNull
    public final List<String> params;

    public EngineeringFinding(
            @NonNull Severity severity,
            @NonNull Category category,
            @NonNull Code code,
            @Nullable String target,
            @NonNull String... params) {
        this.severity = severity;
        this.category = category;
        this.code = code;
        this.target = target;
        this.params = Collections.unmodifiableList(new ArrayList<>(Arrays.asList(params)));
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof EngineeringFinding)) {
            return false;
        }
        EngineeringFinding other = (EngineeringFinding) obj;
        return severity == other.severity
                && category == other.category
                && code == other.code
                && Objects.equals(target, other.target)
                && params.equals(other.params);
    }

    @Override
    public int hashCode() {
        return Objects.hash(severity, category, code, target, params);
    }

    @Override
    public String toString() {
        return severity + "/" + category + "/" + code
                + (target != null ? " [" + target + "]" : "")
                + (params.isEmpty() ? "" : " " + params);
    }
}
