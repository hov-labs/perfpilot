package com.sic.proto.ui.project;

import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.google.android.material.snackbar.Snackbar;
import com.sic.proto.R;
import com.sic.proto.data.model.ProjectWithDetails;
import com.sic.proto.data.repository.DataCallback;
import com.sic.proto.domain.assembly.AssemblyPlanBuilder;
import com.sic.proto.domain.assembly.AssemblyStep;
import com.sic.proto.ui.UiCallback;
import com.sic.proto.ui.board.BoardModel;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Screen 8 — "Step-by-step assembly" (user steps 12–13): the plan from
 * {@link AssemblyPlanBuilder} (jumpers → parts from low to high → bottom nets → multimeter
 * check), progress saved in Room ({@code isAssembled} / {@code isCompleted}), resume at the first
 * unfinished step, a list of all steps and "Reset progress". The current step is shown by
 * {@link AssemblyStepFragment} (ADR-006).
 */
public class StepAssemblyActivity extends ProjectScreenActivity
        implements AssemblyStepFragment.Host {

    private static final String STATE_INDEX = "step_index";
    private static final String STATE_CHECKED = "checked_pairs";
    private static final String STATE_SIDE = "side_override";

    private TextView progressText;
    private LinearProgressIndicator progress;
    private View header;
    private View fragmentContainer;
    private View emptyState;
    private View nav;
    private MaterialButton prevButton;
    private MaterialButton mainButton;
    private MaterialButton nextButton;

    @Nullable
    private BoardModel model;
    @NonNull
    private List<AssemblyStep> steps = Collections.emptyList();
    /** Current step; {@code -1} until the first load decides it. */
    private int index = -1;
    /** Step to move to after the next reload (after "Done — next"), or {@code -1}. */
    private int pendingIndex = -1;
    /** Manual side choice for the current step: -1 = automatic, 0 = top, 1 = bottom. */
    private int sideOverride = -1;
    private final Set<Integer> checkedPairs = new HashSet<>();
    private boolean saving;
    @Nullable
    private AssemblyStepFragment fragment;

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
        header = findViewById(R.id.assembly_header);
        progressText = findViewById(R.id.assembly_progress_text);
        progress = findViewById(R.id.assembly_progress);
        fragmentContainer = findViewById(R.id.assembly_fragment_container);
        emptyState = findViewById(R.id.assembly_empty);
        nav = findViewById(R.id.assembly_nav);
        prevButton = findViewById(R.id.assembly_prev);
        mainButton = findViewById(R.id.assembly_main);
        nextButton = findViewById(R.id.assembly_next);

        prevButton.setOnClickListener(v -> goTo(index - 1));
        nextButton.setOnClickListener(v -> goTo(index + 1));
        mainButton.setOnClickListener(v -> onMainAction());
        findViewById(R.id.assembly_open_editor).setOnClickListener(
                v -> openScreen(BoardEditorActivity.class));

        if (savedInstanceState != null) {
            index = savedInstanceState.getInt(STATE_INDEX, -1);
            sideOverride = savedInstanceState.getInt(STATE_SIDE, -1);
            int[] checked = savedInstanceState.getIntArray(STATE_CHECKED);
            if (checked != null) {
                for (int c : checked) {
                    checkedPairs.add(c);
                }
            }
        } else {
            getSupportFragmentManager().beginTransaction()
                    .replace(R.id.assembly_fragment_container, new AssemblyStepFragment())
                    .commit();
        }
        render();
    }

    // ------------------------------------------------------------------ data

    @Override
    protected void onDetailsLoaded(@NonNull ProjectWithDetails details) {
        model = BoardModel.from(details);
        steps = AssemblyPlanBuilder.build(details);
        saving = false;
        if (steps.isEmpty()) {
            index = -1;
        } else if (pendingIndex >= 0) {
            index = Math.min(pendingIndex, steps.size() - 1);
            pendingIndex = -1;
        } else if (index < 0) {
            index = AssemblyPlanBuilder.findInitialStepIndex(steps);
        } else {
            index = Math.min(index, steps.size() - 1);
        }
        render();
    }

    // ------------------------------------------------------------------ fragment host

    @Override
    public void onStepViewReady(@NonNull AssemblyStepFragment f) {
        fragment = f;
        bindFragment();
    }

    @Override
    public void onSideChosen(boolean bottom) {
        sideOverride = bottom ? 1 : 0;
    }

    @Override
    public void onCheckToggled(int pairIndex, boolean checked) {
        if (checked) {
            checkedPairs.add(pairIndex);
        } else {
            checkedPairs.remove(pairIndex);
        }
    }

    // ------------------------------------------------------------------ actions

    private void goTo(int target) {
        if (steps.isEmpty() || target < 0 || target >= steps.size() || target == index) {
            return;
        }
        index = target;
        sideOverride = -1;
        render();
    }

    private void onMainAction() {
        if (saving || index < 0 || index >= steps.size()) {
            return;
        }
        AssemblyStep step = steps.get(index);
        if (step.kind == AssemblyStep.Kind.FINAL_CHECK) {
            showFinishDialog(step);
            return;
        }
        boolean markDone = !step.completed;
        DataCallback<Void> callback = UiCallback.of(this, ignored -> {
            if (markDone) {
                pendingIndex = index + 1;
                sideOverride = -1;
            }
            reload();
        }, error -> {
            saving = false;
            render();
            snack(R.string.assembly_save_failed);
        });
        saving = true;
        render();
        if (step.kind == AssemblyStep.Kind.COMPONENT) {
            repository.setComponentAssembled(step.componentId, markDone, callback);
        } else {
            repository.setSegmentsCompleted(projectId, step.segmentIds, markDone, callback);
        }
    }

    private void showFinishDialog(@NonNull AssemblyStep step) {
        int total = step.checks.size();
        int done = 0;
        for (int i = 0; i < total; i++) {
            if (checkedPairs.contains(i)) {
                done++;
            }
        }
        String message = done >= total
                ? getString(R.string.assembly_finish_all)
                : getString(R.string.assembly_finish_partial, done, total);
        new MaterialAlertDialogBuilder(this)
                .setTitle(done >= total ? R.string.assembly_finish_title
                        : R.string.assembly_finish_partial_title)
                .setMessage(message)
                .setPositiveButton(R.string.action_ok, null)
                .show();
    }

    private void showAllSteps() {
        if (steps.isEmpty()) {
            return;
        }
        String[] items = new String[steps.size()];
        for (int i = 0; i < items.length; i++) {
            AssemblyStep s = steps.get(i);
            String mark = s.completed ? "✓ " : (i == index ? "▶ " : "• ");
            items[i] = mark + (i + 1) + ". " + AssemblyStepFragment.titleOf(this, s);
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.assembly_all_steps)
                .setItems(items, (d, which) -> goTo(which))
                .setNegativeButton(R.string.action_cancel, null)
                .show();
    }

    private void confirmReset() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.assembly_reset_progress)
                .setMessage(R.string.assembly_reset_confirm)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.assembly_reset_action, (d, w) -> resetProgress())
                .show();
    }

    private void resetProgress() {
        if (saving) {
            return;
        }
        saving = true;
        render();
        repository.resetAssemblyProgress(projectId, UiCallback.of(this, ignored -> {
            pendingIndex = 0;
            sideOverride = -1;
            checkedPairs.clear();
            reload();
        }, error -> {
            saving = false;
            render();
            snack(R.string.assembly_save_failed);
        }));
    }

    // ------------------------------------------------------------------ rendering

    private void render() {
        boolean empty = model != null && steps.isEmpty();
        boolean ready = model != null && !steps.isEmpty() && index >= 0;
        emptyState.setVisibility(empty ? View.VISIBLE : View.GONE);
        fragmentContainer.setVisibility(ready ? View.VISIBLE : empty ? View.GONE : View.INVISIBLE);
        header.setVisibility(ready ? View.VISIBLE : View.INVISIBLE);
        nav.setVisibility(empty ? View.GONE : View.VISIBLE);
        invalidateOptionsMenu();
        if (!ready) {
            prevButton.setEnabled(false);
            nextButton.setEnabled(false);
            mainButton.setEnabled(false);
            return;
        }
        int work = 0;
        int done = 0;
        for (AssemblyStep s : steps) {
            if (s.kind != AssemblyStep.Kind.FINAL_CHECK) {
                work++;
                if (s.completed) {
                    done++;
                }
            }
        }
        int percent = work == 0 ? 100 : Math.round(done * 100f / work);
        progressText.setText(getString(R.string.assembly_progress, index + 1, steps.size(),
                percent));
        progress.setProgressCompat(percent, true);

        AssemblyStep step = steps.get(index);
        prevButton.setEnabled(!saving && index > 0);
        nextButton.setEnabled(!saving && index < steps.size() - 1);
        mainButton.setEnabled(!saving);
        mainButton.setText(step.kind == AssemblyStep.Kind.FINAL_CHECK ? R.string.assembly_finish
                : step.completed ? R.string.assembly_unmark : R.string.assembly_done_next);
        bindFragment();
    }

    private void bindFragment() {
        if (fragment == null || model == null || steps.isEmpty() || index < 0
                || index >= steps.size()) {
            return;
        }
        AssemblyStep step = steps.get(index);
        boolean bottom = sideOverride >= 0 ? sideOverride == 1
                : step.kind == AssemblyStep.Kind.BOTTOM_NET;
        fragment.bind(model, steps, index, bottom, checkedPairs);
    }

    private void snack(@StringRes int message) {
        Snackbar.make(nav, message, Snackbar.LENGTH_LONG).setAnchorView(nav).show();
    }

    // ------------------------------------------------------------------ menu / state

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.menu_step_assembly, menu);
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        boolean has = !steps.isEmpty();
        menu.findItem(R.id.action_all_steps).setVisible(has);
        menu.findItem(R.id.action_reset_progress).setVisible(has);
        return super.onPrepareOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.action_all_steps) {
            showAllSteps();
            return true;
        } else if (id == R.id.action_reset_progress) {
            confirmReset();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_INDEX, index);
        outState.putInt(STATE_SIDE, sideOverride);
        int[] checked = new int[checkedPairs.size()];
        int i = 0;
        for (Integer c : checkedPairs) {
            checked[i++] = c;
        }
        outState.putIntArray(STATE_CHECKED, checked);
    }
}
