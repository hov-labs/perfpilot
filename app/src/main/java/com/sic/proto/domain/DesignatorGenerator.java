package com.sic.proto.domain;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.sic.proto.data.entity.ComponentTemplateEntity;
import com.sic.proto.data.model.ComponentCategory;
import com.sic.proto.data.seed.BuiltInTemplates;

import java.util.Collection;
import java.util.Locale;

/**
 * Generates reference designators ({@code R1}, {@code C2}, {@code LED1}, {@code U1}, ...) for
 * components added to a project. Pure Java, no Android dependencies.
 *
 * <p>The next designator is {@code prefix + (max existing number + 1)}, so numbers are never
 * reused even after a component is deleted from the middle of the sequence (R1, R3 → R4).
 */
public final class DesignatorGenerator {

    private DesignatorGenerator() {
    }

    /** Reference designator prefix for a component category. */
    @NonNull
    public static String prefixFor(@Nullable ComponentCategory category) {
        if (category == null) {
            return "X";
        }
        switch (category) {
            case RESISTOR:
                return "R";
            case CAPACITOR:
                return "C";
            case DIODE:
                return "D";
            case LED:
                return "LED";
            case TRANSISTOR:
                return "Q";
            case IC:
                return "U";
            case CONNECTOR:
                return "J";
            case OTHER:
            default:
                return "X";
        }
    }

    /** Prefix for a library part: its own customary letters if it has them, else its category's. */
    @NonNull
    public static String prefixForPart(@NonNull ComponentTemplateEntity template) {
        switch (template.code) {
            case BuiltInTemplates.CODE_POT_TRIMPOT_RM065:
                return "RV";
            case BuiltInTemplates.CODE_LDR_5MM_100MIL:
                return "LDR";
            case BuiltInTemplates.CODE_DIODE_ZENER_DO41:
                return "ZD";
            case BuiltInTemplates.CODE_LED_IR_TX_5MM:
                return "LED";
            case BuiltInTemplates.CODE_SWITCH_TACTILE_6MM:
            case BuiltInTemplates.CODE_SWITCH_SLIDE_SPDT:
                return "SW";
            case BuiltInTemplates.CODE_BUZZER_ACTIVE_12MM:
                return "BZ";
            case BuiltInTemplates.CODE_DISPLAY_7SEG_1DIGIT:
                return "DISP";
            case BuiltInTemplates.CODE_RELAY_SRD_5PIN:
                return "K";
            case BuiltInTemplates.CODE_CRYSTAL_HC49S:
                return "Y";
            default:
                return prefixFor(template.category);
        }
    }

    /** Returns the next free designator for a library part ({@code RV1}, {@code ZD2}, ...). */
    @NonNull
    public static String nextForPart(
            @NonNull ComponentTemplateEntity template, @NonNull Collection<String> existing) {
        return nextNumber(prefixForPart(template), existing);
    }

    /**
     * Returns the next free designator for {@code category} given the designators already used in
     * the project (compared case-insensitively).
     */
    @NonNull
    public static String next(
            @Nullable ComponentCategory category, @NonNull Collection<String> existing) {
        return nextNumber(prefixFor(category), existing);
    }

    @NonNull
    private static String nextNumber(@NonNull String prefix, @NonNull Collection<String> existing) {
        int max = 0;
        for (String designator : existing) {
            int number = numberFor(prefix, designator);
            if (number > max) {
                max = number;
            }
        }
        return prefix + (max + 1);
    }

    /**
     * Returns the numeric part if {@code designator} is exactly {@code prefix} followed by digits,
     * otherwise {@code 0}. {@code LED3} does not match prefix {@code L}.
     */
    static int numberFor(@NonNull String prefix, @Nullable String designator) {
        if (designator == null) {
            return 0;
        }
        String d = designator.trim().toUpperCase(Locale.ROOT);
        if (d.length() <= prefix.length() || !d.startsWith(prefix)) {
            return 0;
        }
        String digits = d.substring(prefix.length());
        if (digits.length() > 6) {
            return 0;
        }
        for (int i = 0; i < digits.length(); i++) {
            if (!Character.isDigit(digits.charAt(i))) {
                return 0;
            }
        }
        return Integer.parseInt(digits);
    }

    /** Case-insensitive check whether {@code designator} is already used. */
    public static boolean isTaken(@NonNull String designator, @NonNull Collection<String> existing) {
        String needle = designator.trim();
        for (String d : existing) {
            if (d != null && d.trim().equalsIgnoreCase(needle)) {
                return true;
            }
        }
        return false;
    }
}
