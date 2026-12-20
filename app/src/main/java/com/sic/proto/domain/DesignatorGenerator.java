package com.sic.proto.domain;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.sic.proto.data.model.ComponentCategory;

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

    /**
     * Returns the next free designator for {@code category} given the designators already used in
     * the project (compared case-insensitively).
     */
    @NonNull
    public static String next(
            @Nullable ComponentCategory category, @NonNull Collection<String> existing) {
        String prefix = prefixFor(category);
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
