package com.sic.proto.ui;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.math.BigDecimal;

/**
 * Parsing / formatting of optional non-negative decimal parameters (voltage, power, current).
 * Pure Java, covered by JVM unit tests.
 */
public final class NumberInput {

    /** Upper bound that keeps values sane for engineering checks (1 000 000). */
    public static final double MAX_VALUE = 1_000_000d;

    private NumberInput() {
    }

    /**
     * Parses a non-negative number; {@code ,} and {@code .} are both accepted. An empty field means
     * {@code 0}. Returns {@code null} if the text is not a number, negative or too large.
     */
    @Nullable
    public static Double parseNonNegative(@Nullable String text) {
        if (text == null || text.trim().isEmpty()) {
            return 0d;
        }
        try {
            double value = new BigDecimal(text.trim().replace(',', '.')).doubleValue();
            return value >= 0 && value <= MAX_VALUE ? value : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** {@code 0 -> ""} (field left empty), {@code 0.25 -> "0.25"}, {@code 5.0 -> "5"}. */
    @NonNull
    public static String formatForField(double value) {
        return value == 0 ? "" : format(value);
    }

    /** Formats without trailing zeros: {@code 5.0 -> "5"}, {@code 0.25 -> "0.25"}. */
    @NonNull
    public static String format(double value) {
        return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
    }
}
