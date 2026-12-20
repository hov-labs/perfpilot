package com.sic.proto.ui.preview3d;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class OrbitCameraTest {

    private static final float EPS = 1e-3f;

    private static OrbitCamera camera() {
        OrbitCamera c = new OrbitCamera();
        c.setSceneRadius(60f);
        c.setAspect(0.5f);
        c.reset();
        return c;
    }

    @Test
    public void pitchIsClampedToPlusMinus85() {
        OrbitCamera c = camera();
        c.rotateBy(0f, 500f);
        assertEquals(85f, c.getPitchDeg(), EPS);
        c.rotateBy(0f, -1000f);
        assertEquals(-85f, c.getPitchDeg(), EPS);
        c.set(10f, Float.NaN, c.getDistanceMm());
        assertTrue(c.getPitchDeg() >= -85f && c.getPitchDeg() <= 85f);
    }

    @Test
    public void yawWrapsAround() {
        OrbitCamera c = camera();
        c.set(350f, 0f, c.getDistanceMm());
        c.rotateBy(20f, 0f);
        assertEquals(10f, c.getYawDeg(), EPS);
        c.rotateBy(-30f, 0f);
        assertEquals(340f, c.getYawDeg(), EPS);
    }

    @Test
    public void zoomIsClamped() {
        OrbitCamera c = camera();
        for (int i = 0; i < 100; i++) {
            c.zoomBy(2f);
        }
        assertEquals(c.getMinDistanceMm(), c.getDistanceMm(), EPS);
        for (int i = 0; i < 100; i++) {
            c.zoomBy(0.5f);
        }
        assertEquals(c.getMaxDistanceMm(), c.getDistanceMm(), EPS);
        float d = c.getDistanceMm();
        c.zoomBy(0f);
        c.zoomBy(Float.NaN);
        assertEquals(d, c.getDistanceMm(), EPS);
    }

    @Test
    public void topPresetLooksDownWithEditorOrientation() {
        OrbitCamera c = camera();
        c.applyPreset(OrbitCamera.Preset.TOP);
        assertEquals(85f, c.getPitchDeg(), EPS);
        float[] eye = new float[3];
        c.computeEye(eye);
        assertTrue("eye above the board", eye[1] > 0.9f * c.getDistanceMm());

        // A point to the right on the board (+X) must appear to the right on screen,
        // a point "down" in the 2D editor (+Z) must appear lower on screen.
        float[] view = new float[16];
        c.computeViewMatrix(view, eye);
        float[] p = new float[4];
        Mat4.transformPoint(p, view, 10f, 0f, 0f);
        assertTrue(p[0] > 9f);
        Mat4.transformPoint(p, view, 0f, 0f, 10f);
        assertTrue(p[1] < -9f);
    }

    @Test
    public void bottomPresetLooksUpAndMirrorsLeftRight() {
        OrbitCamera c = camera();
        c.applyPreset(OrbitCamera.Preset.BOTTOM);
        assertEquals(-85f, c.getPitchDeg(), EPS);
        float[] eye = new float[3];
        c.computeEye(eye);
        assertTrue("eye below the board", eye[1] < 0f);

        float[] view = new float[16];
        c.computeViewMatrix(view, eye);
        float[] p = new float[4];
        // ADR-005: +X appears on the left, +Z still appears lower.
        Mat4.transformPoint(p, view, 10f, 0f, 0f);
        assertTrue(p[0] < -9f);
        Mat4.transformPoint(p, view, 0f, 0f, 10f);
        assertTrue(p[1] < -9f);
    }

    @Test
    public void isometricPresetAndResetFitTheScene() {
        OrbitCamera c = camera();
        c.rotateBy(77f, -40f);
        c.zoomBy(3f);
        c.reset();
        assertEquals(OrbitCamera.ISO_YAW_DEG, c.getYawDeg(), EPS);
        assertEquals(OrbitCamera.ISO_PITCH_DEG, c.getPitchDeg(), EPS);
        assertEquals(c.fitDistanceMm(), c.getDistanceMm(), EPS);

        c.applyPreset(OrbitCamera.Preset.ISOMETRIC);
        float[] eye = new float[3];
        c.computeEye(eye);
        assertTrue(eye[0] > 0f && eye[1] > 0f && eye[2] > 0f);
        float len = Mat4.length(eye[0], eye[1], eye[2]);
        assertEquals(c.getDistanceMm(), len, 1e-2f);
    }

    @Test
    public void viewMatrixPutsCenterInFrontOfCamera() {
        OrbitCamera c = camera();
        float[] view = new float[16];
        float[] eye = new float[3];
        c.computeViewMatrix(view, eye);
        float[] p = new float[4];
        Mat4.transformPoint(p, view, 0f, 0f, 0f);
        assertEquals(0f, p[0], 1e-3f);
        assertEquals(0f, p[1], 1e-3f);
        assertEquals(-c.getDistanceMm(), p[2], 1e-2f);
        assertTrue(c.nearPlaneMm() > 0f && c.nearPlaneMm() < c.farPlaneMm());
        assertTrue(c.getDistanceMm() - c.getSceneRadiusMm() > c.nearPlaneMm() - 1e-3f
                || c.nearPlaneMm() == 1f);
    }

    @Test
    public void narrowScreenNeedsLargerFitDistance() {
        OrbitCamera c = new OrbitCamera();
        c.setSceneRadius(50f);
        c.setAspect(2f);
        float landscape = c.fitDistanceMm();
        c.setAspect(0.5f);
        assertTrue(c.fitDistanceMm() > landscape);
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsInvalidSceneRadius() {
        new OrbitCamera().setSceneRadius(0f);
    }
}
