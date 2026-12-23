package com.sic.proto.domain;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.sic.proto.data.entity.ComponentTemplateEntity;
import com.sic.proto.data.model.ComponentCategory;
import com.sic.proto.data.seed.BuiltInTemplates;

/**
 * Electrical and mechanical traits of built-in parts that their {@link ComponentCategory} alone
 * does not tell (a Zener diode and an IR LED are both {@code DIODE}). Pure Java.
 */
public final class PartTraits {

    private PartTraits() {
    }

    /**
     * {@code true} for diodes whose normal connection is reverse bias (cathode to plus): Zener
     * diodes and photodiodes. For them that is not a polarity mistake.
     */
    public static boolean worksInReverseBias(@Nullable ComponentTemplateEntity template) {
        return is(template, BuiltInTemplates.CODE_DIODE_ZENER_DO41)
                || is(template, BuiltInTemplates.CODE_PHOTODIODE_IR_RX_5MM);
    }

    /** {@code true} for parts that emit light and so need a series resistor: LEDs and IR LEDs. */
    public static boolean needsSeriesResistor(@Nullable ComponentTemplateEntity template) {
        return template != null && (template.category == ComponentCategory.LED
                || is(template, BuiltInTemplates.CODE_LED_IR_TX_5MM));
    }

    /** {@code true} for upright 5 mm diodes, which stand as tall as an LED. */
    public static boolean isUprightDiode(@Nullable ComponentTemplateEntity template) {
        return is(template, BuiltInTemplates.CODE_LED_IR_TX_5MM)
                || is(template, BuiltInTemplates.CODE_PHOTODIODE_IR_RX_5MM);
    }

    /** {@code true} for the trimmer potentiometer. */
    public static boolean isTrimmer(@Nullable ComponentTemplateEntity template) {
        return is(template, BuiltInTemplates.CODE_POT_TRIMPOT_RM065);
    }

    private static boolean is(@Nullable ComponentTemplateEntity template, @NonNull String code) {
        return template != null && code.equalsIgnoreCase(template.code);
    }
}
