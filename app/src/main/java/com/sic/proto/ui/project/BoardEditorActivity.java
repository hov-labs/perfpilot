package com.sic.proto.ui.project;

import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.tabs.TabLayout;
import com.sic.proto.R;
import com.sic.proto.data.model.ProjectWithDetails;
import com.sic.proto.data.repository.ProtoRepository;
import com.sic.proto.domain.placement.PlacementConfig;
import com.sic.proto.domain.placement.PlacementResult;
import com.sic.proto.domain.placement.SimulatedAnnealingPlacer;
import com.sic.proto.domain.routing.GridRouter;
import com.sic.proto.domain.routing.RoutingConfig;
import com.sic.proto.domain.routing.RoutingResult;
import com.sic.proto.ui.UiCallback;
import com.sic.proto.ui.board.AutoArrange;
import com.sic.proto.ui.board.BoardCanvasView;
import com.sic.proto.ui.board.BoardModel;
import com.sic.proto.ui.board.BoardPart;
import com.sic.proto.ui.board.InitialPlacer;
import com.sic.proto.ui.export.EngineeringReportDialog;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Screen 5 — "Board editor": top / mirrored bottom view fragments (ADR-005, ADR-006) with a shared
 * {@link BoardModel}, placement of unplaced parts, drag, rotate, lock and unplace actions, and the
 * main feature — "Arrange": Simulated Annealing auto-placement (ADR-004) in the background with
 * cancel, a "before → after" summary and Undo. Positions are saved to Room through
 * {@link ProtoRepository}.
 */
public class BoardEditorActivity extends ProjectScreenActivity
        implements BoardSideFragment.Host, BoardCanvasView.Listener {

    private static final String TAG_TOP = "board_top";
    private static final String TAG_BOTTOM = "board_bottom";
    private static final String STATE_TAB = "selected_tab";
    private static final String STATE_SELECTED = "selected_part";
    private static final int SUMMARY_DURATION_MS = 10_000;

    private TabLayout tabs;
    private TextView metrics;
    private View unplacedRow;
    private MaterialButton unplacedButton;
    private TextView selectionLabel;
    private MaterialButton rotateButton;
    private MaterialButton lockButton;
    private MaterialButton unplaceButton;
    private ExtendedFloatingActionButton arrangeFab;

    @Nullable
    private BoardModel model;
    @Nullable
    private BoardCanvasView canvas;
    @Nullable
    private ProjectWithDetails details;
    private long selectedId = -1L;
    private boolean saving;

    /** Engine runs off the main thread; one run at a time. */
    @Nullable
    private ExecutorService arrangeExecutor;
    /** Cancel flag of the running auto-placement, {@code null} when idle. */
    @Nullable
    private AtomicBoolean arrangeCancel;
    @Nullable
    private AlertDialog progressDialog;
    /** Summary shown after the reload that follows a successful auto-placement. */
    @Nullable
    private PendingSummary pendingSummary;
    @Nullable
    private Snackbar undoSnackbar;
    @Nullable
    private RoutingResult lastRoutingResult;
    private boolean routingBusy;

    @Override
    protected int getLayoutRes() {
        return R.layout.activity_board_editor;
    }

    @Override
    protected int getTitleRes() {
        return R.string.screen_board_editor;
    }

    @Override
    protected void onScreenCreated(@Nullable Bundle savedInstanceState) {
        metrics = findViewById(R.id.board_metrics);
        unplacedRow = findViewById(R.id.unplaced_row);
        unplacedButton = findViewById(R.id.unplaced_button);
        selectionLabel = findViewById(R.id.selection_label);
        rotateButton = findViewById(R.id.rotate_button);
        lockButton = findViewById(R.id.lock_button);
        unplaceButton = findViewById(R.id.unplace_button);
        arrangeFab = findViewById(R.id.arrange_fab);
        arrangeFab.setOnClickListener(v -> startArrange());

        unplacedButton.setOnClickListener(v -> showUnplacedDialog());
        findViewById(R.id.place_all_button).setOnClickListener(v -> placeParts(null));
        rotateButton.setOnClickListener(v -> rotateSelected());
        lockButton.setOnClickListener(v -> toggleLockSelected());
        unplaceButton.setOnClickListener(v -> unplaceSelected());

        if (savedInstanceState != null) {
            selectedId = savedInstanceState.getLong(STATE_SELECTED, -1L);
        }
        tabs = findViewById(R.id.board_tabs);
        tabs.addTab(tabs.newTab().setText(R.string.board_view_top));
        tabs.addTab(tabs.newTab().setText(R.string.board_view_bottom));
        int selected = savedInstanceState != null ? savedInstanceState.getInt(STATE_TAB, 0) : 0;
        TabLayout.Tab tab = tabs.getTabAt(selected);
        if (tab != null) {
            tab.select();
        }
        tabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override
            public void onTabSelected(TabLayout.Tab tab) {
                showSide(tab.getPosition() == 1);
            }

            @Override
            public void onTabUnselected(TabLayout.Tab tab) {
            }

            @Override
            public void onTabReselected(TabLayout.Tab tab) {
            }
        });
        if (savedInstanceState == null) {
            showSide(false);
        }
        updatePanels();
    }

    private void showSide(boolean bottom) {
        String tag = bottom ? TAG_BOTTOM : TAG_TOP;
        Fragment fragment = getSupportFragmentManager().findFragmentByTag(tag);
        if (fragment == null) {
            fragment = BoardSideFragment.newInstance(bottom);
        }
        getSupportFragmentManager().beginTransaction()
                .replace(R.id.board_fragment_container, fragment, tag)
                .commit();
    }

    // ------------------------------------------------------------------ data

    @Override
    protected void onDetailsLoaded(@NonNull ProjectWithDetails details) {
        this.details = details;
        model = BoardModel.from(details);
        BoardPart sel = model.find(selectedId);
        if (sel == null || !sel.placed) {
            selectedId = -1L;
        }
        if (canvas != null) {
            canvas.setSelectedId(selectedId);
            canvas.setModel(model);
        }
        saving = false;
        updatePanels();
        if (pendingSummary != null) {
            PendingSummary summary = pendingSummary;
            pendingSummary = null;
            showArrangeSummary(summary);
        }
    }

    @Override
    public void onCanvasAttached(@NonNull BoardCanvasView view, boolean bottom) {
        canvas = view;
        view.setListener(this);
        view.setSelectedId(selectedId);
        view.setModel(model);
    }

    @Override
    public void onCanvasDetached(@NonNull BoardCanvasView view) {
        view.setListener(null);
        if (canvas == view) {
            canvas = null;
        }
    }

    // ------------------------------------------------------------------ canvas callbacks

    @Override
    public void onSelectionChanged(@Nullable BoardPart part) {
        selectedId = part != null ? part.id : -1L;
        updatePanels();
    }

    @Override
    public void onPartMoved(@NonNull BoardPart part) {
        save(Collections.singletonList(update(part, part.xUnits, part.yUnits, part.rotationDeg,
                part.locked, true)), 0);
    }

    @Override
    public void onMetricsChanged() {
        updateMetrics();
    }

    // ------------------------------------------------------------------ actions

    @Nullable
    private BoardPart selectedPart() {
        BoardPart p = model != null ? model.find(selectedId) : null;
        return p != null && p.placed ? p : null;
    }

    private void rotateSelected() {
        BoardPart p = selectedPart();
        if (p == null || model == null) {
            return;
        }
        if (p.locked) {
            snack(R.string.board_locked_cannot_rotate);
            return;
        }
        int rotation = (p.rotationDeg + 90) % 360;
        if (!p.shape.fitsBoard(p.xUnits, p.yUnits, rotation,
                model.boardWidthUnits, model.boardHeightUnits)) {
            snack(R.string.board_rotate_out_of_bounds);
            return;
        }
        save(Collections.singletonList(update(p, p.xUnits, p.yUnits, rotation, false, true)), 0);
    }

    private void toggleLockSelected() {
        BoardPart p = selectedPart();
        if (p == null) {
            return;
        }
        save(Collections.singletonList(update(p, p.xUnits, p.yUnits, p.rotationDeg,
                !p.locked, true)), 0);
    }

    private void unplaceSelected() {
        BoardPart p = selectedPart();
        if (p == null) {
            return;
        }
        if (p.locked) {
            snack(R.string.board_locked_cannot_unplace);
            return;
        }
        selectedId = -1L;
        save(Collections.singletonList(update(p, p.xUnits, p.yUnits, p.rotationDeg,
                false, false)), 0);
    }

    private void showUnplacedDialog() {
        if (model == null) {
            return;
        }
        List<BoardPart> unplaced = model.unplaced();
        if (unplaced.isEmpty()) {
            return;
        }
        String[] items = new String[unplaced.size()];
        for (int i = 0; i < items.length; i++) {
            BoardPart p = unplaced.get(i);
            items[i] = p.valueLabel.isEmpty()
                    ? p.designator : getString(R.string.component_title, p.designator, p.valueLabel);
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(getString(R.string.board_unplaced_count, unplaced.size()))
                .setItems(items, (d, which) -> placeParts(unplaced.get(which)))
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.board_place_all, (d, w) -> placeParts(null))
                .show();
    }

    /** Places one part, or all unplaced parts when {@code only == null}, with the greedy placer. */
    private void placeParts(@Nullable BoardPart only) {
        if (model == null) {
            return;
        }
        List<InitialPlacer.Request> requests = new ArrayList<>();
        for (BoardPart p : model.unplaced()) {
            if (only == null || p.id == only.id) {
                requests.add(new InitialPlacer.Request(p.id, p.shape));
            }
        }
        if (requests.isEmpty()) {
            return;
        }
        InitialPlacer placer = new InitialPlacer(model.boardWidthUnits, model.boardHeightUnits,
                model.gridStepUnits, model.gridStepUnits);
        InitialPlacer.Result result = placer.place(model.placedBounds(-1L), requests);
        List<ProtoRepository.PlacementUpdate> updates = new ArrayList<>();
        for (InitialPlacer.Placement pl : result.placements) {
            BoardPart p = model.find(pl.id);
            if (p != null) {
                updates.add(update(p, pl.xUnits, pl.yUnits, pl.rotationDeg, false, true));
            }
        }
        if (only != null && updates.size() == 1) {
            selectedId = only.id;
        }
        if (updates.isEmpty()) {
            snack(R.string.board_no_free_space);
            return;
        }
        save(updates, result.notPlaced.size());
    }

    private static ProtoRepository.PlacementUpdate update(@NonNull BoardPart p, int x, int y,
            int rotation, boolean locked, boolean placed) {
        return new ProtoRepository.PlacementUpdate(p.id, x, y, rotation, locked, placed);
    }

    private void save(@NonNull List<ProtoRepository.PlacementUpdate> updates, int notFitted) {
        dismissUndo();
        saving = true;
        updatePanels();
        repository.updatePlacements(updates, UiCallback.of(this, ignored -> {
            if (notFitted > 0) {
                snack(getString(R.string.board_some_not_fitted, notFitted));
            }
            reload();
        }, error -> {
            snack(R.string.board_save_failed);
            reload();
        }));
    }

    // ------------------------------------------------------------------ auto-placement

    /** Values captured before a run, for the "before → after" summary and Undo. */
    private static final class PendingSummary {
        final AutoArrange.Snapshot snapshot;
        final boolean comparable;
        final int jumpersBefore;
        final double lengthBeforeMm;

        PendingSummary(AutoArrange.Snapshot snapshot, boolean comparable, int jumpersBefore,
                double lengthBeforeMm) {
            this.snapshot = snapshot;
            this.comparable = comparable;
            this.jumpersBefore = jumpersBefore;
            this.lengthBeforeMm = lengthBeforeMm;
        }
    }

    private void startArrange() {
        if (model == null || details == null || saving || arrangeCancel != null) {
            return;
        }
        if (model.parts.isEmpty()) {
            snack(R.string.board_arrange_no_parts);
            return;
        }
        AutoArrange.Snapshot snapshot = AutoArrange.Snapshot.of(model.parts);
        if (!snapshot.hasMovableParts()) {
            snack(R.string.board_arrange_all_locked);
            return;
        }
        dismissUndo();
        PendingSummary before = new PendingSummary(snapshot,
                snapshot.allPlaced() && model.getJumpers() >= 0,
                model.getJumpers(), model.getWireLengthMm());

        AtomicBoolean cancel = new AtomicBoolean(false);
        arrangeCancel = cancel;
        updatePanels();
        showProgress(cancel);

        ProjectWithDetails input = details;
        // No fixed seed: every press may offer a different good layout.
        PlacementConfig config = PlacementConfig.defaults();
        UiCallback<PlacementResult> callback = UiCallback.of(this,
                result -> onArrangeFinished(cancel, result, before),
                error -> onArrangeFailed(cancel));
        if (arrangeExecutor == null) {
            arrangeExecutor = Executors.newSingleThreadExecutor();
        }
        arrangeExecutor.execute(() -> {
            try {
                callback.onSuccess(new SimulatedAnnealingPlacer().place(input, config, cancel));
            } catch (RuntimeException e) {
                callback.onError(e);
            }
        });
    }

    private void onArrangeFinished(@NonNull AtomicBoolean token, @NonNull PlacementResult result,
            @NonNull PendingSummary before) {
        if (token != arrangeCancel) {
            return;
        }
        finishRun();
        if (result.cancelled) {
            snack(R.string.board_arrange_cancelled);
            return;
        }
        if (!result.feasible) {
            showArrangeProblem(R.string.board_arrange_infeasible);
            return;
        }
        List<ProtoRepository.PlacementUpdate> updates = AutoArrange.toUpdates(result,
                before.snapshot);
        if (updates.isEmpty()) {
            return;
        }
        saving = true;
        updatePanels();
        repository.updatePlacements(updates, UiCallback.of(this, ignored -> {
            pendingSummary = before;
            reload();
        }, error -> {
            snack(R.string.board_save_failed);
            reload();
        }));
    }

    private void onArrangeFailed(@NonNull AtomicBoolean token) {
        if (token != arrangeCancel) {
            return;
        }
        finishRun();
        showArrangeProblem(R.string.board_arrange_error);
    }

    private void finishRun() {
        arrangeCancel = null;
        if (progressDialog != null) {
            progressDialog.dismiss();
            progressDialog = null;
        }
        updatePanels();
    }

    private void showProgress(@NonNull AtomicBoolean cancel) {
        progressDialog = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.board_arrange)
                .setView(R.layout.dialog_arrange_progress)
                .setCancelable(false)
                .setNegativeButton(R.string.action_cancel, (d, w) -> cancel.set(true))
                .show();
    }

    private void showArrangeProblem(@StringRes int message) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.board_arrange_failed_title)
                .setMessage(message)
                .setPositiveButton(R.string.action_ok, null)
                .show();
    }

    /** "Done · Jumpers: X → Y · Length: A → B mm" with Undo; "after" = the reloaded model. */
    private void showArrangeSummary(@NonNull PendingSummary before) {
        if (model == null) {
            return;
        }
        NumberFormat num = NumberFormat.getIntegerInstance();
        String jumpersAfter = formatJumpers(model.getJumpers());
        String lengthAfter = num.format(Math.round(model.getWireLengthMm()));
        String text = before.comparable
                ? getString(R.string.board_arrange_summary, formatJumpers(before.jumpersBefore),
                        jumpersAfter, num.format(Math.round(before.lengthBeforeMm)), lengthAfter)
                : getString(R.string.board_arrange_summary_new, jumpersAfter, lengthAfter);
        Snackbar bar = makeSnack(text, SUMMARY_DURATION_MS);
        bar.setAction(R.string.board_arrange_undo, v -> undoArrange(before.snapshot));
        undoSnackbar = bar;
        bar.show();
    }

    private void undoArrange(@NonNull AutoArrange.Snapshot snapshot) {
        undoSnackbar = null;
        if (saving || arrangeCancel != null) {
            return;
        }
        saving = true;
        updatePanels();
        repository.updatePlacements(snapshot.toRestoreUpdates(), UiCallback.of(this, ignored -> {
            snack(R.string.board_arrange_undone);
            reload();
        }, error -> {
            snack(R.string.board_save_failed);
            reload();
        }));
    }

    /** Manual edits after auto-placement make its Undo stale: hide it. */
    private void dismissUndo() {
        if (undoSnackbar != null) {
            undoSnackbar.dismiss();
            undoSnackbar = null;
        }
    }

    @NonNull
    private static String formatJumpers(int jumpers) {
        return jumpers >= 0 ? NumberFormat.getIntegerInstance().format(jumpers) : "—";
    }

    // ------------------------------------------------------------------ panels

    private void updatePanels() {
        updateMetrics();
        int unplaced = model != null ? model.unplaced().size() : 0;
        unplacedRow.setVisibility(unplaced > 0 ? View.VISIBLE : View.GONE);
        unplacedButton.setText(getString(R.string.board_unplaced_count, unplaced));

        boolean busy = saving || routingBusy || arrangeCancel != null;
        arrangeFab.setEnabled(!busy);
        findViewById(R.id.place_all_button).setEnabled(!busy);
        unplacedButton.setEnabled(!busy);

        BoardPart p = selectedPart();
        boolean has = p != null && !busy;
        selectionLabel.setText(p == null ? getString(R.string.board_select_hint)
                : p.valueLabel.isEmpty() ? p.designator
                : getString(R.string.component_title, p.designator, p.valueLabel));
        rotateButton.setEnabled(has && !p.locked);
        unplaceButton.setEnabled(has && !p.locked);
        lockButton.setEnabled(has);
        lockButton.setText(p != null && p.locked ? R.string.board_unlock : R.string.board_lock);
    }

    private void updateMetrics() {
        if (model == null) {
            metrics.setText("");
            return;
        }
        NumberFormat mm = NumberFormat.getIntegerInstance();
        String text = getString(R.string.board_metrics, model.placedCount(), model.parts.size(),
                formatJumpers(model.getJumpers()), mm.format(Math.round(model.getWireLengthMm())))
                + " · " + getString(R.string.board_metrics_overlaps, model.getOverlapCount());
        metrics.setText(text);
    }

    private void snack(@StringRes int message) {
        snack(getString(message));
    }

    private void snack(@NonNull String message) {
        makeSnack(message, Snackbar.LENGTH_LONG).show();
    }

    @NonNull
    private Snackbar makeSnack(@NonNull String message, int duration) {
        Snackbar bar = Snackbar.make(findViewById(R.id.board_fragment_container), message,
                duration);
        bar.setAnchorView(arrangeFab);
        return bar;
    }

    // ------------------------------------------------------------------ routing & engineering

    private void startRouting() {
        if (model == null || details == null || saving || routingBusy || arrangeCancel != null) {
            return;
        }
        if (model.placedCount() == 0) {
            snack(R.string.board_route_no_placed);
            return;
        }
        dismissUndo();
        routingBusy = true;
        updatePanels();

        ProjectWithDetails input = details;
        RoutingConfig config = RoutingConfig.forProject(input.project);
        UiCallback<RoutingResult> callback = UiCallback.of(this,
                this::onRoutingFinished,
                error -> {
                    routingBusy = false;
                    updatePanels();
                    snack(R.string.board_route_error);
                });
        if (arrangeExecutor == null) {
            arrangeExecutor = Executors.newSingleThreadExecutor();
        }
        arrangeExecutor.execute(() -> {
            try {
                callback.onSuccess(new GridRouter().route(input, config));
            } catch (RuntimeException e) {
                callback.onError(e);
            }
        });
    }

    private void onRoutingFinished(@NonNull RoutingResult result) {
        lastRoutingResult = result;
        long projectId = details != null && details.project != null ? details.project.id : -1L;
        if (projectId <= 0L) {
            routingBusy = false;
            updatePanels();
            return;
        }
        repository.replaceRouteSegments(projectId, result.toRouteSegmentEntities(projectId),
                UiCallback.of(this, ignored -> {
                    routingBusy = false;
                    reload();
                    String cutMm = NumberFormat.getIntegerInstance()
                            .format(Math.round(result.totalCutLengthMm));
                    if (result.unroutedPairs > 0) {
                        snack(getString(R.string.board_route_summary_partial,
                                result.segments.size(), result.totalJumpers, cutMm,
                                result.unroutedPairs));
                    } else {
                        snack(getString(R.string.board_route_summary,
                                result.segments.size(), result.totalJumpers, cutMm));
                    }
                }, error -> {
                    routingBusy = false;
                    snack(R.string.board_save_failed);
                    reload();
                }));
    }

    private void openEngineeringReport() {
        if (details == null) {
            return;
        }
        RoutingResult cached = details.getRouteSegments().isEmpty() ? null : lastRoutingResult;
        EngineeringReportDialog.show(this, details, cached);
    }

    // ------------------------------------------------------------------ menu

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.menu_board_editor, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.action_route) {
            startRouting();
            return true;
        }
        if (id == R.id.action_engineering_report) {
            openEngineeringReport();
            return true;
        }
        if (id == R.id.action_reset_view) {
            if (canvas != null) {
                canvas.resetView();
            }
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    protected void onDestroy() {
        if (arrangeCancel != null) {
            arrangeCancel.set(true);
        }
        if (arrangeExecutor != null) {
            arrangeExecutor.shutdown();
        }
        if (progressDialog != null) {
            progressDialog.dismiss();
            progressDialog = null;
        }
        super.onDestroy();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if (tabs != null) {
            outState.putInt(STATE_TAB, tabs.getSelectedTabPosition());
        }
        outState.putLong(STATE_SELECTED, selectedId);
    }
}
