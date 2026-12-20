package com.sic.proto.ui.preview3d;

import androidx.annotation.NonNull;

/**
 * Spherical orbit camera around the board center {@code (0, 0, 0)}. Pure Java.
 *
 * <p>Scene axes (see {@link Board3DSceneBuilder}): X = board x (right), Y = up (out of the top
 * side), Z = board y (down in the 2D editor). The eye is at
 * {@code distance · (cos(pitch)·sin(yaw), sin(pitch), cos(pitch)·cos(yaw))}.
 *
 * <ul>
 *   <li>{@link Preset#TOP}: yaw 0°, pitch +85° — the same orientation as the 2D top view.</li>
 *   <li>{@link Preset#BOTTOM}: yaw 180°, pitch −85° — looking at the solder side, which mirrors
 *       the board left ↔ right exactly like ADR-005 ({@code x_bottom = W − x_top}).</li>
 *   <li>{@link Preset#ISOMETRIC}: yaw 45°, pitch ≈ 35.26°.</li>
 * </ul>
 */
public final class OrbitCamera {

    /** Camera presets of Screen 6. */
    public enum Preset {
        TOP, BOTTOM, ISOMETRIC
    }

    public static final float MIN_PITCH_DEG = -85f;
    public static final float MAX_PITCH_DEG = 85f;
    public static final float FOV_Y_DEG = 40f;
    public static final float ISO_YAW_DEG = 45f;
    public static final float ISO_PITCH_DEG = 35.264f;

    /** Minimal absolute camera distance, mm. */
    static final float MIN_DISTANCE_FLOOR_MM = 15f;
    /** Margin around the scene when fitting it into the view. */
    static final float FIT_MARGIN = 1.08f;

    private float sceneRadiusMm = 60f;
    private float aspect = 1f;
    private float yawDeg = ISO_YAW_DEG;
    private float pitchDeg = ISO_PITCH_DEG;
    private float distanceMm;

    public OrbitCamera() {
        distanceMm = fitDistanceMm();
    }

    /**
     * Sets the radius of a sphere around the center that contains the whole scene (board plus
     * parts); defines the fit distance and the zoom limits. Keeps the current distance clamped.
     */
    public void setSceneRadius(float radiusMm) {
        if (!(radiusMm > 0f) || Float.isInfinite(radiusMm)) {
            throw new IllegalArgumentException("Scene radius must be positive: " + radiusMm);
        }
        sceneRadiusMm = radiusMm;
        distanceMm = clampDistance(distanceMm);
    }

    /** Viewport width / height; narrow (portrait) screens need a larger fit distance. */
    public void setAspect(float aspect) {
        if (aspect > 0f && !Float.isInfinite(aspect)) {
            this.aspect = aspect;
        }
    }

    public float getSceneRadiusMm() {
        return sceneRadiusMm;
    }

    public float getYawDeg() {
        return yawDeg;
    }

    public float getPitchDeg() {
        return pitchDeg;
    }

    public float getDistanceMm() {
        return distanceMm;
    }

    /** Distance at which the whole scene sphere fits the narrower field of view. */
    public float fitDistanceMm() {
        double halfV = Math.toRadians(FOV_Y_DEG) / 2.0;
        double halfH = Math.atan(Math.tan(halfV) * aspect);
        double half = Math.min(halfV, halfH);
        return (float) (sceneRadiusMm * FIT_MARGIN / Math.sin(half));
    }

    public float getMinDistanceMm() {
        return Math.max(MIN_DISTANCE_FLOOR_MM, sceneRadiusMm * 0.35f);
    }

    public float getMaxDistanceMm() {
        return Math.max(getMinDistanceMm() * 2f, fitDistanceMm() * 3f);
    }

    /** Sets all three parameters at once (e.g. restored state); values are clamped. */
    public void set(float yawDeg, float pitchDeg, float distanceMm) {
        this.yawDeg = normalizeYaw(yawDeg);
        this.pitchDeg = clampPitch(pitchDeg);
        this.distanceMm = clampDistance(distanceMm);
    }

    /** Orbits by the given angle deltas (degrees). */
    public void rotateBy(float deltaYawDeg, float deltaPitchDeg) {
        yawDeg = normalizeYaw(yawDeg + deltaYawDeg);
        pitchDeg = clampPitch(pitchDeg + deltaPitchDeg);
    }

    /** Zooms by a pinch factor: {@code factor > 1} moves closer. */
    public void zoomBy(float factor) {
        if (factor > 0f && !Float.isInfinite(factor) && !Float.isNaN(factor)) {
            distanceMm = clampDistance(distanceMm / factor);
        }
    }

    /** Applies a preset angle and fits the scene. */
    public void applyPreset(@NonNull Preset preset) {
        switch (preset) {
            case TOP:
                yawDeg = 0f;
                pitchDeg = MAX_PITCH_DEG;
                break;
            case BOTTOM:
                yawDeg = 180f;
                pitchDeg = MIN_PITCH_DEG;
                break;
            case ISOMETRIC:
            default:
                yawDeg = ISO_YAW_DEG;
                pitchDeg = ISO_PITCH_DEG;
                break;
        }
        distanceMm = clampDistance(fitDistanceMm());
    }

    /** Back to the default isometric view that shows the whole board. */
    public void reset() {
        applyPreset(Preset.ISOMETRIC);
    }

    /** Writes the eye position into {@code out[0..2]}. */
    public void computeEye(@NonNull float[] out) {
        double yaw = Math.toRadians(yawDeg);
        double pitch = Math.toRadians(pitchDeg);
        double cosPitch = Math.cos(pitch);
        out[0] = (float) (distanceMm * cosPitch * Math.sin(yaw));
        out[1] = (float) (distanceMm * Math.sin(pitch));
        out[2] = (float) (distanceMm * cosPitch * Math.cos(yaw));
    }

    /** View matrix (world → camera) into {@code out}; {@code eyeTmp} is a 3-float scratch array. */
    public void computeViewMatrix(@NonNull float[] out, @NonNull float[] eyeTmp) {
        computeEye(eyeTmp);
        Mat4.lookAt(out, eyeTmp[0], eyeTmp[1], eyeTmp[2], 0f, 0f, 0f, 0f, 1f, 0f);
    }

    /** Near clip plane that keeps depth precision high but never cuts the scene. */
    public float nearPlaneMm() {
        return Math.max(1f, (distanceMm - sceneRadiusMm * 1.2f) * 0.9f);
    }

    public float farPlaneMm() {
        return distanceMm + sceneRadiusMm * 1.5f + 10f;
    }

    private float clampDistance(float d) {
        if (Float.isNaN(d)) {
            d = fitDistanceMm();
        }
        return Math.max(getMinDistanceMm(), Math.min(getMaxDistanceMm(), d));
    }

    static float clampPitch(float pitch) {
        if (Float.isNaN(pitch)) {
            return ISO_PITCH_DEG;
        }
        return Math.max(MIN_PITCH_DEG, Math.min(MAX_PITCH_DEG, pitch));
    }

    static float normalizeYaw(float yaw) {
        if (Float.isNaN(yaw) || Float.isInfinite(yaw)) {
            return 0f;
        }
        float r = yaw % 360f;
        if (r < 0f) {
            r += 360f;
        }
        return r;
    }
}
