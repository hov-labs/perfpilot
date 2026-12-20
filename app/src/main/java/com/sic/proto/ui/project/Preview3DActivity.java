package com.sic.proto.ui.project;

import android.os.Bundle;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.sic.proto.R;
import com.sic.proto.data.model.ComponentWithPins;
import com.sic.proto.data.model.ProjectWithDetails;
import com.sic.proto.ui.preview3d.BoardGLSurfaceView;
import com.sic.proto.ui.preview3d.OrbitCamera;

/**
 * Screen 6 — "3D preview": a simplified OpenGL ES 2.0 view of the board layout (board, placed
 * parts, routes or air wires) with an orbit camera and Top / Bottom / Isometric / Reset presets.
 */
public class Preview3DActivity extends ProjectScreenActivity {

    private static final String STATE_CAMERA = "camera_state";

    private BoardGLSurfaceView surface;
    private View hint;

    @Override
    protected int getLayoutRes() {
        return R.layout.activity_preview_3d;
    }

    @Override
    protected int getTitleRes() {
        return R.string.screen_preview_3d;
    }

    @Override
    protected void onScreenCreated(@Nullable Bundle savedInstanceState) {
        surface = findViewById(R.id.preview3d_surface);
        hint = findViewById(R.id.preview3d_hint);
        if (savedInstanceState != null) {
            surface.restoreCameraState(savedInstanceState.getFloatArray(STATE_CAMERA));
        }
        findViewById(R.id.preview3d_top).setOnClickListener(
                v -> surface.applyPreset(OrbitCamera.Preset.TOP));
        findViewById(R.id.preview3d_bottom).setOnClickListener(
                v -> surface.applyPreset(OrbitCamera.Preset.BOTTOM));
        findViewById(R.id.preview3d_iso).setOnClickListener(
                v -> surface.applyPreset(OrbitCamera.Preset.ISOMETRIC));
        findViewById(R.id.preview3d_reset).setOnClickListener(v -> surface.resetCamera());
        hint.setOnClickListener(v -> openScreen(BoardEditorActivity.class));
    }

    @Override
    protected void onDetailsLoaded(@NonNull ProjectWithDetails details) {
        int placed = 0;
        for (ComponentWithPins c : details.getComponents()) {
            if (c != null && c.component != null && c.component.isPlaced) {
                placed++;
            }
        }
        hint.setVisibility(placed == 0 ? View.VISIBLE : View.GONE);
        surface.setProject(details);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (surface != null) {
            surface.onResume();
        }
    }

    @Override
    protected void onPause() {
        if (surface != null) {
            surface.onPause();
        }
        super.onPause();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if (surface != null) {
            outState.putFloatArray(STATE_CAMERA, surface.getCameraState());
        }
    }
}
