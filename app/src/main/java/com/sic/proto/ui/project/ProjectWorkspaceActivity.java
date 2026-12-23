package com.sic.proto.ui.project;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import com.sic.proto.R;
import com.sic.proto.data.entity.ProjectEntity;
import com.sic.proto.ui.BoardFormat;
import com.sic.proto.ui.schematic.SchematicImportLauncher;

/**
 * Project workspace: summary of the opened project and navigation to its six working screens.
 */
public class ProjectWorkspaceActivity extends ProjectScreenActivity {

    private static final class Step {
        final Class<? extends ProjectScreenActivity> screen;
        @StringRes final int title;
        @StringRes final int description;

        Step(Class<? extends ProjectScreenActivity> screen, int title, int description) {
            this.screen = screen;
            this.title = title;
            this.description = description;
        }
    }

    private static final Step[] STEPS = {
            new Step(PartsLibraryActivity.class, R.string.screen_parts_library,
                    R.string.screen_parts_library_desc),
            new Step(ConnectionsEditorActivity.class, R.string.screen_connections,
                    R.string.screen_connections_desc),
            new Step(BoardEditorActivity.class, R.string.screen_board_editor,
                    R.string.screen_board_editor_desc),
            new Step(Preview3DActivity.class, R.string.screen_preview_3d,
                    R.string.screen_preview_3d_desc),
            new Step(ExportBomActivity.class, R.string.screen_export_bom,
                    R.string.screen_export_bom_desc),
            new Step(StepAssemblyActivity.class, R.string.screen_step_assembly,
                    R.string.screen_step_assembly_desc),
    };

    private TextView summary;
    private SchematicImportLauncher importLauncher;

    @Override
    protected int getLayoutRes() {
        return R.layout.activity_project_workspace;
    }

    @Override
    protected int getTitleRes() {
        return R.string.screen_workspace;
    }

    @Override
    protected void onScreenCreated(@Nullable Bundle savedInstanceState) {
        summary = findViewById(R.id.project_summary);
        importLauncher = new SchematicImportLauncher(this, projectId, savedInstanceState);
        findViewById(R.id.workspace_import).setOnClickListener(v -> importLauncher.start());
        ViewGroup container = findViewById(R.id.steps_container);
        LayoutInflater inflater = LayoutInflater.from(this);
        for (int i = 0; i < STEPS.length; i++) {
            Step step = STEPS[i];
            View card = inflater.inflate(R.layout.item_workspace_step, container, false);
            ((TextView) card.findViewById(R.id.step_number)).setText(String.valueOf(i + 3));
            ((TextView) card.findViewById(R.id.step_title)).setText(step.title);
            ((TextView) card.findViewById(R.id.step_description)).setText(step.description);
            card.setOnClickListener(v -> startActivity(intentFor(this, step.screen, projectId)));
            container.addView(card);
        }
    }

    @Override
    protected void onProjectLoaded(@NonNull ProjectEntity project) {
        summary.setText(getString(R.string.project_item_details,
                getString(BoardFormat.boardTypeLabel(project.boardType)),
                BoardFormat.sizeMm(this, project.boardWidthUnits, project.boardHeightUnits)));
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if (importLauncher != null) {
            importLauncher.saveState(outState);
        }
    }
}
