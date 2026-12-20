package com.sic.proto.ui;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.StringRes;

import com.sic.proto.R;
import com.sic.proto.data.model.BoardType;

import java.math.BigDecimal;

/**
 * Formatting helpers for board types and dimensions shown in the UI.
 */
public final class BoardFormat {

    private BoardFormat() {
    }

    @StringRes
    public static int boardTypeLabel(@NonNull BoardType type) {
        switch (type) {
            case GREEN_PERFBOARD:
                return R.string.board_type_green;
            case ETCHED_SINGLE:
                return R.string.board_type_etched;
            case BROWN_PERFBOARD:
            default:
                return R.string.board_type_brown;
        }
    }

    /**
     * Formats {@code 0.01 mm} units as a plain millimetre number without trailing zeros
     * ({@code 7000 -> "70"}, {@code 2540 -> "25.4"}).
     */
    @NonNull
    public static String unitsToMmText(int units) {
        return BigDecimal.valueOf(units, 2).stripTrailingZeros().toPlainString();
    }

    /** Returns e.g. {@code "70 × 90 mm"} (unit localized). */
    @NonNull
    public static String sizeMm(@NonNull Context context, int widthUnits, int heightUnits) {
        return context.getString(
                R.string.board_size_mm, unitsToMmText(widthUnits), unitsToMmText(heightUnits));
    }
}
