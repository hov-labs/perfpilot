package com.sic.proto.ui;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.sic.proto.data.model.BoardGeometry;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Parses and validates a user-entered board dimension in millimetres and converts it to integer
 * {@code 0.01 mm} units (ADR-002). Pure Java, covered by JVM unit tests.
 */
public final class BoardSizeInput {

    /** Largest accepted board side, in millimetres. */
    public static final int MAX_BOARD_SIZE_MM = 500;
    /** Largest accepted board side, in {@code 0.01 mm} units. */
    public static final int MAX_BOARD_SIZE_UNITS = MAX_BOARD_SIZE_MM * BoardGeometry.UNITS_PER_MM;

    /** Validation outcome. */
    public enum Status {
        OK,
        EMPTY,
        NOT_A_NUMBER,
        TOO_SMALL,
        TOO_LARGE
    }

    /** Parse result: a status and, if {@link Status#OK}, the value in units. */
    public static final class Result {
        @NonNull
        public final Status status;
        public final int units;

        private Result(@NonNull Status status, int units) {
            this.status = status;
            this.units = units;
        }

        public boolean isOk() {
            return status == Status.OK;
        }
    }

    private BoardSizeInput() {
    }

    /**
     * Parses a millimetre value. Accepts both {@code .} and {@code ,} as decimal separator and
     * rounds to the nearest {@code 0.01 mm}.
     */
    @NonNull
    public static Result parseMm(@Nullable String text) {
        if (text == null || text.trim().isEmpty()) {
            return new Result(Status.EMPTY, 0);
        }
        BigDecimal mm;
        try {
            mm = new BigDecimal(text.trim().replace(',', '.'));
        } catch (NumberFormatException e) {
            return new Result(Status.NOT_A_NUMBER, 0);
        }
        BigDecimal unitsExact = mm.movePointRight(2).setScale(0, RoundingMode.HALF_UP);
        if (unitsExact.compareTo(BigDecimal.valueOf(MAX_BOARD_SIZE_UNITS)) > 0) {
            return new Result(Status.TOO_LARGE, 0);
        }
        int units = unitsExact.intValueExact();
        if (units < BoardGeometry.MIN_BOARD_SIZE_UNITS) {
            return new Result(Status.TOO_SMALL, 0);
        }
        return new Result(Status.OK, units);
    }
}
