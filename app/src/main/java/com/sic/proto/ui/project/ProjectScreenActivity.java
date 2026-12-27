package com.sic.proto.ui.project;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import com.sic.proto.R;
import com.sic.proto.data.entity.ProjectEntity;
import com.sic.proto.data.model.ProjectWithDetails;
import com.sic.proto.data.repository.ProtoRepository;
import com.sic.proto.data.sync.OpenProjects;
import com.sic.proto.ui.BaseActivity;
import com.sic.proto.ui.UiCallback;

/**
 * Base for every screen that works on one opened project (screens 3–8 and the workspace).
 * The project id is passed via {@link #EXTRA_PROJECT_ID}; a missing or deleted project closes
 * the screen.
 */
public abstract class ProjectScreenActivity extends BaseActivity {

    public static final String EXTRA_PROJECT_ID = "com.sic.proto.extra.PROJECT_ID";

    protected ProtoRepository repository;
    protected long projectId;

    /** {@code true} while this screen is counted in {@link OpenProjects}. */
    private boolean open;

    /** Creates an intent that opens {@code screen} for the given project. */
    @NonNull
    public static Intent intentFor(
            @NonNull Context context, @NonNull Class<? extends ProjectScreenActivity> screen,
            long projectId) {
        return new Intent(context, screen).putExtra(EXTRA_PROJECT_ID, projectId);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (isFinishing()) {
            return;
        }
        projectId = getIntent().getLongExtra(EXTRA_PROJECT_ID, -1L);
        if (projectId <= 0) {
            Toast.makeText(this, R.string.error_project_not_found, Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        repository = new ProtoRepository(getApplicationContext());
        OpenProjects.open(projectId);
        open = true;
        setContentView(getLayoutRes());
        setupToolbar(getString(getTitleRes()), true);
        onScreenCreated(savedInstanceState);
    }

    @Override
    protected void onResume() {
        super.onResume();
        reload();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (isFinishing()) {
            closeProject(); // before the list of projects resumes and starts a sync
        }
    }

    @Override
    protected void onDestroy() {
        closeProject();
        super.onDestroy();
    }

    private void closeProject() {
        if (open) {
            open = false;
            OpenProjects.close(projectId);
        }
    }

    /** Re-reads the project with all components, pins and nets, then calls the load hooks. */
    protected void reload() {
        if (repository == null) {
            return;
        }
        repository.getProjectWithDetails(projectId, UiCallback.of(this, details -> {
            if (details == null || details.project == null) {
                Toast.makeText(this, R.string.error_project_not_found, Toast.LENGTH_LONG).show();
                finish();
                return;
            }
            setToolbarSubtitle(details.project.name);
            onProjectLoaded(details.project);
            onDetailsLoaded(details);
        }, error -> Toast.makeText(this, R.string.error_project_not_found,
                Toast.LENGTH_LONG).show()));
    }

    /** Opens another project screen for the same project. */
    protected void openScreen(@NonNull Class<? extends ProjectScreenActivity> screen) {
        startActivity(intentFor(this, screen, projectId));
    }

    protected abstract int getLayoutRes();

    @StringRes
    protected abstract int getTitleRes();

    /** Called once after the layout and toolbar are set up. */
    protected void onScreenCreated(@Nullable Bundle savedInstanceState) {
    }

    /** Called on the main thread each time the project is (re)loaded in {@link #onResume()}. */
    protected void onProjectLoaded(@NonNull ProjectEntity project) {
    }

    /** Called right after {@link #onProjectLoaded} with the full project aggregate. */
    protected void onDetailsLoaded(@NonNull ProjectWithDetails details) {
    }
}
