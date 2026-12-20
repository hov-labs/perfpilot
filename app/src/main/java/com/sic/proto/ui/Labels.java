package com.sic.proto.ui;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import com.sic.proto.R;
import com.sic.proto.data.model.ComponentCategory;
import com.sic.proto.data.model.NetType;
import com.sic.proto.domain.ValidationIssue;
import com.sic.proto.domain.engineering.EngineeringFinding;

import java.util.List;

/** Localized labels for domain enums and validation issues. */
public final class Labels {

    private Labels() {
    }

    @StringRes
    public static int category(@Nullable ComponentCategory category) {
        if (category == null) {
            return R.string.category_other;
        }
        switch (category) {
            case RESISTOR:
                return R.string.category_resistor;
            case CAPACITOR:
                return R.string.category_capacitor;
            case DIODE:
                return R.string.category_diode;
            case LED:
                return R.string.category_led;
            case TRANSISTOR:
                return R.string.category_transistor;
            case IC:
                return R.string.category_ic;
            case CONNECTOR:
                return R.string.category_connector;
            case OTHER:
            default:
                return R.string.category_other;
        }
    }

    @StringRes
    public static int netType(@NonNull NetType type) {
        switch (type) {
            case POWER:
                return R.string.net_type_power;
            case GND:
                return R.string.net_type_gnd;
            case HIGH_CURRENT:
                return R.string.net_type_high_current;
            case SENSITIVE:
                return R.string.net_type_sensitive;
            case SIGNAL:
            default:
                return R.string.net_type_signal;
        }
    }

    /** Full localized message for one validation issue. */
    @NonNull
    public static String issue(@NonNull Context context, @NonNull ValidationIssue issue) {
        List<String> p = issue.params;
        switch (issue.code) {
            case UNCONNECTED_PIN:
                return context.getString(R.string.issue_unconnected_pin, p.get(0), p.get(1));
            case SINGLE_PIN_NET:
                return context.getString(R.string.issue_single_pin_net, p.get(0), p.get(1));
            case POWER_GROUND_SHORT:
                return context.getString(R.string.issue_power_ground_short, p.get(0));
            case LED_NO_RESISTOR:
            default:
                return context.getString(R.string.issue_led_no_resistor,
                        p.get(0), p.get(1), p.get(2));
        }
    }

    @StringRes
    public static int findingCategory(@NonNull EngineeringFinding.Category category) {
        switch (category) {
            case CURRENT:
                return R.string.eng_cat_current;
            case THERMAL:
                return R.string.eng_cat_thermal;
            case EMC:
                return R.string.eng_cat_emc;
            case POLARITY:
                return R.string.eng_cat_polarity;
            case VOLTAGE:
            default:
                return R.string.eng_cat_voltage;
        }
    }

    /** Full localized message for one {@link EngineeringFinding}. */
    @NonNull
    public static String finding(
            @NonNull Context context, @NonNull EngineeringFinding finding) {
        List<String> p = finding.params;
        switch (finding.code) {
            case RESISTOR_HIGH_LOAD:
                return context.getString(R.string.eng_resistor_high_load,
                        p.get(0), p.get(1), p.get(2), p.get(3));
            case HEATSINK_RECOMMENDED:
                return context.getString(R.string.eng_heatsink_recommended,
                        p.get(0), p.get(1), p.get(2), p.get(3));
            case THERMAL_CLEARANCE_LOW:
                return context.getString(R.string.eng_thermal_clearance_low,
                        p.get(0), p.get(1), p.get(2), p.get(3));
            case MISSING_DECOUPLING_CAP:
                return context.getString(R.string.eng_missing_decoupling_cap,
                        p.get(0), p.get(1));
            case SENSITIVE_NET_TOO_LONG:
                return context.getString(R.string.eng_sensitive_net_too_long,
                        p.get(0), p.get(1), p.get(2));
            case SENSITIVE_NEAR_HIGH_CURRENT:
                return context.getString(R.string.eng_sensitive_near_high_current,
                        p.get(0), p.get(1), p.get(2), p.get(3));
            case REVERSE_POLARITY:
                return context.getString(R.string.eng_reverse_polarity,
                        p.get(0), p.get(1), p.get(2));
            case VOLTAGE_EXCEEDED:
                return context.getString(R.string.eng_voltage_exceeded,
                        p.get(0), p.get(1), p.get(2));
            case ELECTROLYTIC_VOLTAGE_MARGIN_LOW:
            default:
                return context.getString(R.string.eng_electrolytic_voltage_margin_low,
                        p.get(0), p.get(1), p.get(2), p.get(3));
        }
    }
}
