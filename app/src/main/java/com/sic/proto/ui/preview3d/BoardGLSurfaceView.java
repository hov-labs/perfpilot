package com.sic.proto.ui.preview3d;

import android.content.Context;
import android.opengl.GLSurfaceView;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.color.MaterialColors;
import com.sic.proto.data.model.ProjectWithDetails;

/**
 * {@link GLSurfaceView} of Screen 6: one finger orbits the camera, two fingers zoom
 * ({@link ScaleGestureDetector}). Renders only when something changed. The scene is built from
 * the project on the GL thread, so the UI thread never waits for it.
 */
public class BoardGLSurfaceView extends GLSurfaceView {

    /** Orbit speed, degrees per dp of finger travel. */
    private static final float DEG_PER_DP = 0.45f;

    private final OrbitCamera camera = new OrbitCamera();
    private final Board3DRenderer renderer;
    private final ScaleGestureDetector scaleDetector;
    private final float density;
    /** Component models from {@code assets/models/}, parsed once per process (ADR-009). */
    private final ObjModelCache models;

    private float lastX;
    private float lastY;
    private int activePointerId = MotionEvent.INVALID_POINTER_ID;

    /** GL thread only: the board size of the last scene, to decide whether to refit. */
    private float lastBoardW = -1f;
    private float lastBoardH = -1f;
    /** Camera state to restore when the first scene arrives (after a configuration change). */
    @Nullable
    private volatile float[] pendingCameraState;

    public BoardGLSurfaceView(@NonNull Context context) {
        this(context, null);
    }

    public BoardGLSurfaceView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        density = context.getResources().getDisplayMetrics().density;
        models = ObjModelCache.shared(context);
        int background = MaterialColors.getColor(context,
                com.google.android.material.R.attr.colorSurface, 0xFFF4F7F4);
        setEGLContextClientVersion(2);
        setPreserveEGLContextOnPause(true);
        renderer = new Board3DRenderer(camera, background);
        setRenderer(renderer);
        setRenderMode(RENDERMODE_WHEN_DIRTY);
        scaleDetector = new ScaleGestureDetector(context,
                new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    @Override
                    public boolean onScale(@NonNull ScaleGestureDetector detector) {
                        synchronized (camera) {
                            camera.zoomBy(detector.getScaleFactor());
                        }
                        requestRender();
                        return true;
                    }
                });
    }

    /**
     * Rebuilds the 3D scene from the project (on the GL thread). The camera is refitted the first
     * time and whenever the board size changes; otherwise the user's view is kept.
     */
    public void setProject(@NonNull ProjectWithDetails details) {
        queueEvent(() -> {
            Board3DScene scene;
            try {
                scene = Board3DSceneBuilder.build(details, models);
            } catch (RuntimeException e) {
                return;
            }
            boolean sizeChanged = scene.boardWidthMm != lastBoardW
                    || scene.boardHeightMm != lastBoardH;
            lastBoardW = scene.boardWidthMm;
            lastBoardH = scene.boardHeightMm;
            synchronized (camera) {
                camera.setSceneRadius(scene.radiusMm);
                float[] restore = pendingCameraState;
                if (restore != null) {
                    pendingCameraState = null;
                    camera.set(restore[0], restore[1], restore[2]);
                } else if (sizeChanged) {
                    camera.reset();
                }
            }
            renderer.uploadScene(scene);
            requestRender();
        });
    }

    public void applyPreset(@NonNull OrbitCamera.Preset preset) {
        synchronized (camera) {
            camera.applyPreset(preset);
        }
        requestRender();
    }

    public void resetCamera() {
        synchronized (camera) {
            camera.reset();
        }
        requestRender();
    }

    /** {@code {yawDeg, pitchDeg, distanceMm}} for saving across configuration changes. */
    @NonNull
    public float[] getCameraState() {
        synchronized (camera) {
            return new float[] {camera.getYawDeg(), camera.getPitchDeg(),
                    camera.getDistanceMm()};
        }
    }

    /** Restores a state from {@link #getCameraState()} once the scene is known. */
    public void restoreCameraState(@Nullable float[] state) {
        if (state != null && state.length == 3) {
            pendingCameraState = state.clone();
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        scaleDetector.onTouchEvent(event);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                activePointerId = event.getPointerId(0);
                lastX = event.getX();
                lastY = event.getY();
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
            case MotionEvent.ACTION_POINTER_UP:
                // Re-anchor on a remaining finger so the view does not jump.
                int keep = event.getActionMasked() == MotionEvent.ACTION_POINTER_UP
                        && event.getActionIndex() == 0 ? 1 : 0;
                if (keep < event.getPointerCount()) {
                    activePointerId = event.getPointerId(keep);
                    lastX = event.getX(keep);
                    lastY = event.getY(keep);
                }
                return true;
            case MotionEvent.ACTION_MOVE:
                int index = event.findPointerIndex(activePointerId);
                if (index < 0) {
                    return true;
                }
                float x = event.getX(index);
                float y = event.getY(index);
                if (!scaleDetector.isInProgress() && event.getPointerCount() == 1) {
                    float dx = (x - lastX) / density;
                    float dy = (y - lastY) / density;
                    synchronized (camera) {
                        camera.rotateBy(-dx * DEG_PER_DP, dy * DEG_PER_DP);
                    }
                    requestRender();
                }
                lastX = x;
                lastY = y;
                return true;
            case MotionEvent.ACTION_UP:
                performClick();
                activePointerId = MotionEvent.INVALID_POINTER_ID;
                return true;
            case MotionEvent.ACTION_CANCEL:
                activePointerId = MotionEvent.INVALID_POINTER_ID;
                return true;
            default:
                return super.onTouchEvent(event);
        }
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }
}
