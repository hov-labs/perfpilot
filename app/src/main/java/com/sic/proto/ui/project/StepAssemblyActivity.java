package com.sic.proto.ui.project;

import android.os.Bundle;

import androidx.annotation.Nullable;

import com.sic.proto.R;

/**
 * Screen 8 — "Step-by-step assembly": activity with a fragment container that will host one
 * fragment per assembly step (ADR-006).
 */
public class StepAssemblyActivity extends ProjectScreenActivity {

    @Override
    protected int getLayoutRes() {
        return R.layout.activity_step_assembly;
    }

    @Override
    protected int getTitleRes() {
        return R.string.screen_step_assembly;
    }

    @Override
    protected void onScreenCreated(@Nullable Bundle savedInstanceState) {
        if (savedInstanceState == null) {
            getSupportFragmentManager().beginTransaction()
                    .replace(R.id.assembly_fragment_container, new AssemblyStepFragment())
                    .commit();
        }
    }
}
