package com.sic.proto.ui;

import android.content.Intent;
import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.os.LocaleListCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.sic.proto.R;
import com.sic.proto.data.entity.ProjectEntity;
import com.sic.proto.data.repository.ProtoRepository;
import com.sic.proto.data.sync.CloudProjectSync;
import com.sic.proto.data.sync.SyncReport;
import com.sic.proto.ui.ai.AiSettingsDialog;
import com.sic.proto.ui.auth.AccountDialog;
import com.sic.proto.ui.project.ProjectScreenActivity;
import com.sic.proto.ui.project.ProjectWorkspaceActivity;
import com.sic.proto.ui.reminder.NotificationSettingsDialog;

import java.util.Locale;

/**
 * Screen 1 — "My projects": list of saved projects, create / open / delete, cloud sync,
 * account, language and notification settings.
 */
public class MainActivity extends BaseActivity implements ProjectsAdapter.Listener {

    private static final String LANG_EN = "en";
    private static final String LANG_RU = "ru";

    private ProtoRepository repository;
    private ProjectsAdapter adapter;
    private RecyclerView list;
    private View emptyState;
    private NotificationSettingsDialog notificationSettings;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (isFinishing()) {
            return;
        }
        setContentView(R.layout.activity_main);
        setupToolbar(getString(R.string.screen_my_projects), false);

        notificationSettings = new NotificationSettingsDialog(this);
        repository = new ProtoRepository(getApplicationContext());
        list = findViewById(R.id.projects_list);
        emptyState = findViewById(R.id.empty_state);
        adapter = new ProjectsAdapter(this);
        list.setLayoutManager(new LinearLayoutManager(this));
        list.setAdapter(adapter);

        View.OnClickListener create = v -> startActivity(new Intent(this, NewProjectActivity.class));
        findViewById(R.id.fab_new_project).setOnClickListener(create);
        findViewById(R.id.empty_new_project).setOnClickListener(create);
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadProjects();
        CloudProjectSync.getInstance(this).syncIfDue(UiCallback.of(this, report -> {
            if (report.changedPhone()) {
                loadProjects();
            }
        }, error -> { }));
    }

    /** "Sync now" from the menu, with a short report. */
    private void syncNow() {
        showMessage(getString(R.string.sync_running), Snackbar.LENGTH_INDEFINITE);
        CloudProjectSync.getInstance(this).syncNow(UiCallback.of(this, report -> {
            if (report.changedPhone()) {
                loadProjects();
            }
            showMessage(describe(report), Snackbar.LENGTH_LONG);
        }, error -> { }));
    }

    @NonNull
    private String describe(@NonNull SyncReport report) {
        if (report.status == SyncReport.Status.OFFLINE) {
            return getString(R.string.sync_offline);
        }
        if (report.status == SyncReport.Status.ERROR) {
            return getString(R.string.sync_failed);
        }
        if (report.failed > 0) {
            return getString(R.string.sync_partial, report.failed);
        }
        return report.deleted > 0
                ? getString(R.string.sync_done_deleted,
                        report.downloaded, report.uploaded, report.deleted)
                : getString(R.string.sync_done, report.downloaded, report.uploaded);
    }

    private void showMessage(@NonNull String text, int duration) {
        Snackbar.make(findViewById(R.id.root), text, duration)
                .setAnchorView(R.id.fab_new_project)
                .show();
    }

    private void loadProjects() {
        repository.getAllProjects(UiCallback.of(this, projects -> {
            adapter.submit(projects);
            boolean empty = projects == null || projects.isEmpty();
            emptyState.setVisibility(empty ? View.VISIBLE : View.GONE);
            list.setVisibility(empty ? View.GONE : View.VISIBLE);
        }, error -> Toast.makeText(this, R.string.error_load_projects, Toast.LENGTH_LONG).show()));
    }

    @Override
    public void onOpen(@NonNull ProjectEntity project) {
        Intent intent = new Intent(this, ProjectWorkspaceActivity.class);
        intent.putExtra(ProjectScreenActivity.EXTRA_PROJECT_ID, project.id);
        startActivity(intent);
    }

    @Override
    public void onDelete(@NonNull ProjectEntity project) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.delete_project_title)
                .setMessage(getString(R.string.delete_project_message, project.name))
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.action_delete, (d, w) ->
                        repository.deleteProject(project.id, UiCallback.of(this,
                                count -> loadProjects(),
                                error -> Toast.makeText(this, R.string.error_delete_project,
                                        Toast.LENGTH_LONG).show())))
                .show();
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.menu_main, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (item.getItemId() == R.id.action_sync) {
            syncNow();
            return true;
        }
        if (item.getItemId() == R.id.action_language) {
            showLanguageDialog();
            return true;
        }
        if (item.getItemId() == R.id.action_notifications) {
            notificationSettings.show();
            return true;
        }
        if (item.getItemId() == R.id.action_account) {
            AccountDialog.show(this);
            return true;
        }
        if (item.getItemId() == R.id.action_ai_settings) {
            AiSettingsDialog.show(this, null);
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void showLanguageDialog() {
        String[] tags = {LANG_EN, LANG_RU};
        // Endonyms so each language is recognisable regardless of the current UI language.
        String[] labels = {"English", "Русский"};
        int checked = LANG_RU.equals(currentLanguage()) ? 1 : 0;
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.settings_language)
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    dialog.dismiss();
                    if (which != checked) {
                        AppCompatDelegate.setApplicationLocales(
                                LocaleListCompat.forLanguageTags(tags[which]));
                    }
                })
                .setNegativeButton(R.string.action_cancel, null)
                .show();
    }

    @NonNull
    private String currentLanguage() {
        LocaleListCompat appLocales = AppCompatDelegate.getApplicationLocales();
        Locale locale = !appLocales.isEmpty() && appLocales.get(0) != null
                ? appLocales.get(0)
                : getResources().getConfiguration().getLocales().get(0);
        return locale.getLanguage();
    }
}
