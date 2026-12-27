package com.sic.proto.data.model;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.List;

/**
 * Integer-based geometry and validation utilities for board coordinates (ADR-001, ADR-002).
 *
 * <p>All linear values are stored in {@code 0.01 mm} units ({@code 2.54 mm = 254} units).
 * The board coordinate system has its origin {@code (0, 0)} at the top-left corner with
 * {@code +X} pointing right, {@code +Y} pointing downward, and positive angles rotating clockwise.
 */
public final class BoardGeometry {
    /** Number of integer board units in 1 millimeter (1 unit = 0.01 mm). */
    public static final int UNITS_PER_MM = 100;
    /** Standard perfboard / DIP pitch: 2.54 mm (100 mil). */
    public static final int DEFAULT_GRID_STEP_UNITS = 254;
    /** Half-step pitch for etched PCBs: 1.27 mm (50 mil). */
    public static final int HALF_GRID_STEP_UNITS = 127;
    /** Fine etched PCB grid pitch: 0.10 mm. */
    public static final int FINE_ETCHED_GRID_STEP_UNITS = 10;
    /** Minimum allowed board dimension in standard grid steps (10 x 10). */
    public static final int MIN_BOARD_GRID_STEPS = 10;
    /** Minimum allowed board dimension in units (10 * 254 = 2540 units = 25.4 mm). */
    public static final int MIN_BOARD_SIZE_UNITS = MIN_BOARD_GRID_STEPS * DEFAULT_GRID_STEP_UNITS;
    /** Minimum distance from a hole centre to the board edge: the radius of a 1.8 mm pad. */
    public static final int EDGE_CLEARANCE_UNITS = 90;

    private BoardGeometry() {
        // Utility class.
    }

    /**
     * Checks whether an angle is a multiple of 90 degrees.
     *
     * @param rotationDeg rotation angle in degrees
     * @return {@code true} if {@code rotationDeg % 90 == 0}
     */
    public static boolean isValidRotationDeg(int rotationDeg) {
        return rotationDeg % 90 == 0;
    }

    /**
     * Checks whether an angle is already normalized to {@code 0, 90, 180,} or {@code 270}.
     *
     * @param rotationDeg rotation angle in degrees
     * @return {@code true} if normalized
     */
    public static boolean isNormalizedRotationDeg(int rotationDeg) {
        return rotationDeg == 0 || rotationDeg == 90 || rotationDeg == 180 || rotationDeg == 270;
    }

    /**
     * Validates that {@code rotationDeg} is a multiple of 90 degrees and normalizes it
     * into the canonical range {@code {0, 90, 180, 270}}.
     *
     * @param rotationDeg angle in degrees (must be a multiple of 90)
     * @return normalized angle: {@code 0}, {@code 90}, {@code 180}, or {@code 270}
     * @throws IllegalArgumentException if {@code rotationDeg} is not a multiple of 90
     */
    public static int normalizeRotationDeg(int rotationDeg) {
        if (!isValidRotationDeg(rotationDeg)) {
            throw new IllegalArgumentException(
                    "Rotation angle must be a multiple of 90 degrees, got: " + rotationDeg);
        }
        int normalized = rotationDeg % 360;
        if (normalized < 0) {
            normalized += 360;
        }
        return normalized;
    }

    /**
     * Rotates a local pin offset {@code (dxUnits, dyUnits)} clockwise around the component
     * reference point by a multiple of 90 degrees.
     *
     * @param dxUnits     local X offset in 0.01 mm units
     * @param dyUnits     local Y offset in 0.01 mm units
     * @param rotationDeg clockwise rotation in degrees (multiple of 90)
     * @return rotated offset in board units
     * @throws IllegalArgumentException if {@code rotationDeg} is not a multiple of 90
     */
    @NonNull
    public static IntPoint rotateOffset(int dxUnits, int dyUnits, int rotationDeg) {
        int normalized = normalizeRotationDeg(rotationDeg);
        switch (normalized) {
            case 0:
                return new IntPoint(dxUnits, dyUnits);
            case 90:
                return new IntPoint(-dyUnits, dxUnits);
            case 180:
                return new IntPoint(-dxUnits, -dyUnits);
            case 270:
                return new IntPoint(dyUnits, -dxUnits);
            default:
                throw new IllegalStateException("Unexpected normalized rotation: " + normalized);
        }
    }

    /**
     * Computes absolute board coordinates of a pin given component position, local offset,
     * and component rotation.
     *
     * @param componentXUnits component reference X in 0.01 mm units
     * @param componentYUnits component reference Y in 0.01 mm units
     * @param dxUnits         pin local X offset in 0.01 mm units
     * @param dyUnits         pin local Y offset in 0.01 mm units
     * @param rotationDeg     component clockwise rotation in degrees (multiple of 90)
     * @return absolute board coordinate of the pin
     */
    @NonNull
    public static IntPoint toBoardPinPosition(
            int componentXUnits,
            int componentYUnits,
            int dxUnits,
            int dyUnits,
            int rotationDeg) {
        IntPoint rotated = rotateOffset(dxUnits, dyUnits, rotationDeg);
        return new IntPoint(componentXUnits + rotated.xUnits, componentYUnits + rotated.yUnits);
    }

    /**
     * Returns component bounding width after rotation by {@code rotationDeg}.
     *
     * @param widthUnits  unrotated width in 0.01 mm units
     * @param heightUnits unrotated height in 0.01 mm units
     * @param rotationDeg rotation in degrees (multiple of 90)
     * @return effective width along the board X axis
     */
    public static int getRotatedWidthUnits(int widthUnits, int heightUnits, int rotationDeg) {
        int normalized = normalizeRotationDeg(rotationDeg);
        return (normalized == 90 || normalized == 270) ? heightUnits : widthUnits;
    }

    /**
     * Returns component bounding height after rotation by {@code rotationDeg}.
     *
     * @param widthUnits  unrotated width in 0.01 mm units
     * @param heightUnits unrotated height in 0.01 mm units
     * @param rotationDeg rotation in degrees (multiple of 90)
     * @return effective height along the board Y axis
     */
    public static int getRotatedHeightUnits(int widthUnits, int heightUnits, int rotationDeg) {
        int normalized = normalizeRotationDeg(rotationDeg);
        return (normalized == 90 || normalized == 270) ? widthUnits : heightUnits;
    }

    /**
     * Computes the axis-aligned bounding rectangle of a component on the board from the rotated
     * min/max extent of its pins expanded symmetrically (when needed) to account for the
     * component body dimensions {@code (widthUnits, heightUnits)}.
     *
     * <p>The resulting rectangle is guaranteed to enclose every rotated pin as well as have at
     * least the rotated body width and height. If {@code localPinOffsets} is {@code null} or
     * empty, the body rectangle is centered on {@code (componentXUnits, componentYUnits)}.
     *
     * @param componentXUnits component reference X (pin 1) in 0.01 mm units
     * @param componentYUnits component reference Y (pin 1) in 0.01 mm units
     * @param widthUnits      unrotated body width in 0.01 mm units (non-negative)
     * @param heightUnits     unrotated body height in 0.01 mm units (non-negative)
     * @param rotationDeg     clockwise rotation in degrees (multiple of 90)
     * @param localPinOffsets local pin offsets {@code (dx, dy)} relative to component origin
     * @return bounding rectangle in board coordinates
     */
    @NonNull
    public static IntRect getComponentBounds(
            int componentXUnits,
            int componentYUnits,
            int widthUnits,
            int heightUnits,
            int rotationDeg,
            @Nullable List<IntPoint> localPinOffsets) {
        if (widthUnits < 0 || heightUnits < 0) {
            throw new IllegalArgumentException("Component dimensions must be non-negative");
        }
        int normalized = normalizeRotationDeg(rotationDeg);
        int effectiveW = getRotatedWidthUnits(widthUnits, heightUnits, normalized);
        int effectiveH = getRotatedHeightUnits(widthUnits, heightUnits, normalized);

        int minX;
        int maxX;
        int minY;
        int maxY;

        if (localPinOffsets == null || localPinOffsets.isEmpty()) {
            minX = componentXUnits;
            maxX = componentXUnits;
            minY = componentYUnits;
            maxY = componentYUnits;
        } else {
            minX = Integer.MAX_VALUE;
            maxX = Integer.MIN_VALUE;
            minY = Integer.MAX_VALUE;
            maxY = Integer.MIN_VALUE;
            for (IntPoint localPin : localPinOffsets) {
                IntPoint absPin = toBoardPinPosition(
                        componentXUnits, componentYUnits,
                        localPin.xUnits, localPin.yUnits, normalized);
                if (absPin.xUnits < minX) {
                    minX = absPin.xUnits;
                }
                if (absPin.xUnits > maxX) {
                    maxX = absPin.xUnits;
                }
                if (absPin.yUnits < minY) {
                    minY = absPin.yUnits;
                }
                if (absPin.yUnits > maxY) {
                    maxY = absPin.yUnits;
                }
            }
        }

        int pinSpanX = maxX - minX;
        int pinSpanY = maxY - minY;
        int extraW = Math.max(0, effectiveW - pinSpanX);
        int extraH = Math.max(0, effectiveH - pinSpanY);
        int padLeft = extraW / 2;
        int padRight = extraW - padLeft;
        int padTop = extraH / 2;
        int padBottom = extraH - padTop;

        return new IntRect(
                minX - padLeft,
                minY - padTop,
                maxX + padRight,
                maxY + padBottom);
    }

    /**
     * Checks whether all rotated component pins lie inside the board bounds.
     *
     * @param componentXUnits  component reference X in 0.01 mm units
     * @param componentYUnits  component reference Y in 0.01 mm units
     * @param rotationDeg      clockwise rotation in degrees (multiple of 90)
     * @param localPinOffsets  local pin offsets relative to component origin
     * @param boardWidthUnits  board width in 0.01 mm units
     * @param boardHeightUnits board height in 0.01 mm units
     * @return {@code true} if every pin lies within {@code [0, boardWidth] x [0, boardHeight]}
     */
    public static boolean areAllPinsInsideBoard(
            int componentXUnits,
            int componentYUnits,
            int rotationDeg,
            @Nullable List<IntPoint> localPinOffsets,
            int boardWidthUnits,
            int boardHeightUnits) {
        int normalized = normalizeRotationDeg(rotationDeg);
        if (localPinOffsets == null || localPinOffsets.isEmpty()) {
            return isPointInsideBoard(
                    componentXUnits, componentYUnits, boardWidthUnits, boardHeightUnits);
        }
        for (IntPoint localPin : localPinOffsets) {
            IntPoint absPin = toBoardPinPosition(
                    componentXUnits, componentYUnits,
                    localPin.xUnits, localPin.yUnits, normalized);
            if (!isPointInsideBoard(
                    absPin.xUnits, absPin.yUnits, boardWidthUnits, boardHeightUnits)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Checks whether every rotated pin keeps {@link #EDGE_CLEARANCE_UNITS} to the board edges. For
     * grid-aligned parts these are exactly the positions of real holes: a perfboard has none at
     * {@code x = 0} or {@code y = 0}. A part without pins always passes.
     */
    public static boolean areAllPinsClearOfEdges(
            int componentXUnits,
            int componentYUnits,
            int rotationDeg,
            @NonNull List<IntPoint> localPinOffsets,
            int boardWidthUnits,
            int boardHeightUnits) {
        int normalized = normalizeRotationDeg(rotationDeg);
        for (IntPoint localPin : localPinOffsets) {
            IntPoint pin = toBoardPinPosition(componentXUnits, componentYUnits,
                    localPin.xUnits, localPin.yUnits, normalized);
            if (pin.xUnits < EDGE_CLEARANCE_UNITS
                    || pin.yUnits < EDGE_CLEARANCE_UNITS
                    || pin.xUnits > boardWidthUnits - EDGE_CLEARANCE_UNITS
                    || pin.yUnits > boardHeightUnits - EDGE_CLEARANCE_UNITS) {
                return false;
            }
        }
        return true;
    }

    /**
     * Validates board dimensions and grid step according to project rules (minimum 10x10 standard
     * grid steps = {@code 2540 x 2540} units).
     *
     * @param boardWidthUnits  board width in 0.01 mm units
     * @param boardHeightUnits board height in 0.01 mm units
     * @param gridStepUnits    grid step in 0.01 mm units
     * @return {@code true} if all dimensions are valid
     */
    public static boolean isValidBoardDimensions(
            int boardWidthUnits, int boardHeightUnits, int gridStepUnits) {
        return boardWidthUnits >= MIN_BOARD_SIZE_UNITS
                && boardHeightUnits >= MIN_BOARD_SIZE_UNITS
                && gridStepUnits > 0
                && gridStepUnits <= boardWidthUnits
                && gridStepUnits <= boardHeightUnits;
    }

    /**
     * Validates board dimensions and throws {@link IllegalArgumentException} on violation.
     *
     * @param boardWidthUnits  board width in 0.01 mm units
     * @param boardHeightUnits board height in 0.01 mm units
     * @param gridStepUnits    grid step in 0.01 mm units
     * @throws IllegalArgumentException if dimensions or grid step are invalid
     */
    public static void validateBoardDimensions(
            int boardWidthUnits, int boardHeightUnits, int gridStepUnits) {
        if (!isValidBoardDimensions(boardWidthUnits, boardHeightUnits, gridStepUnits)) {
            throw new IllegalArgumentException(
                    "Invalid board dimensions: width=" + boardWidthUnits
                            + ", height=" + boardHeightUnits
                            + ", gridStep=" + gridStepUnits
                            + " (minimum size is " + MIN_BOARD_SIZE_UNITS + "x"
                            + MIN_BOARD_SIZE_UNITS + " units)");
        }
    }

    /**
     * Checks whether a point lies within the board bounds {@code [0, boardWidth] x [0, boardHeight]}.
     */
    public static boolean isPointInsideBoard(
            int xUnits, int yUnits, int boardWidthUnits, int boardHeightUnits) {
        return xUnits >= 0
                && yUnits >= 0
                && xUnits <= boardWidthUnits
                && yUnits <= boardHeightUnits;
    }

    /**
     * Checks whether a rectangle lies completely inside the board bounds.
     */
    public static boolean isRectInsideBoard(
            @NonNull IntRect rect, int boardWidthUnits, int boardHeightUnits) {
        return rect.leftUnits >= 0
                && rect.topUnits >= 0
                && rect.rightUnits <= boardWidthUnits
                && rect.bottomUnits <= boardHeightUnits;
    }

    /**
     * Snaps a coordinate in board units to the nearest multiple of {@code gridStepUnits}.
     *
     * @param coordUnits    coordinate in 0.01 mm units
     * @param gridStepUnits positive grid step in 0.01 mm units
     * @return snapped coordinate
     * @throws IllegalArgumentException if {@code gridStepUnits <= 0}
     */
    public static int snapToGrid(int coordUnits, int gridStepUnits) {
        if (gridStepUnits <= 0) {
            throw new IllegalArgumentException("Grid step must be positive, got: " + gridStepUnits);
        }
        return (int) (Math.round((double) coordUnits / gridStepUnits) * gridStepUnits);
    }

    /**
     * Converts millimeters to integer board units ({@code 0.01 mm}).
     */
    public static int mmToUnits(double millimeters) {
        return (int) Math.round(millimeters * UNITS_PER_MM);
    }

    /**
     * Converts integer board units ({@code 0.01 mm}) to millimeters.
     */
    public static double unitsToMm(int units) {
        return units / (double) UNITS_PER_MM;
    }
}
