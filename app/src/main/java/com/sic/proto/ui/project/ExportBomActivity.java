package com.sic.proto.ui.project;

import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.sic.proto.R;
import com.sic.proto.data.entity.ProjectEntity;
import com.sic.proto.data.model.ComponentWithPins;
import com.sic.proto.data.model.ProjectWithDetails;
import com.sic.proto.domain.engineering.CurrentCalculator;
import com.sic.proto.domain.engineering.EngineeringAnalyzer;
import com.sic.proto.domain.engineering.EngineeringReport;
import com.sic.proto.domain.export.BomBuilder;
import com.sic.proto.domain.export.ContinuityCheckBuilder;
import com.sic.proto.domain.export.PdfScale;
import com.sic.proto.domain.routing.GridRouter;
import com.sic.proto.domain.routing.RoutingConfig;
import com.sic.proto.domain.routing.RoutingResult;
import com.sic.proto.domain.routing.WireLengthEstimate;
import com.sic.proto.ui.BoardFormat;
import com.sic.proto.ui.UiCallback;
import com.sic.proto.ui.export.BoardPdfExporter;
import com.sic.proto.ui.export.EngineeringReportDialog;

import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Screen 7 — "Export and BOM": PDF 1:1 etched artwork and perfboard solder map export via
 * Storage Access Framework ({@link ActivityResultContracts.CreateDocument}), Bill of Materials,
 * wire cut lengths + AWG/trace widths, rule-based engineering checks, and pre-power multimeter
 * continuity checklist.
 */
public class ExportBomActivity extends ProjectScreenActivity {

    private static final String STATE_CHECKED_KEYS = "checked_continuity_keys";
    private static final String STATE_VOLTAGE = "supply_voltage";

    private TextView boardSummary;
    private MaterialButton btnExportSolderMap;
    private MaterialButton btnExportEtchedPdf;
    private MaterialButton btnReroute;
    private TextView bomBody;
    private TextView wiresTotals;
    private TextView wiresBody;
    private EditText voltageInput;
    private TextView engineeringBody;
    private TextView continuityEmpty;
    private LinearLayout continuityContainer;

    @Nullable
    private ProjectWithDetails details;
    @Nullable
    private RoutingResult computedRouting;
    @NonNull
    private List<BomBuilder.BomEntry> currentBom = Collections.emptyList();
    @NonNull
    private List<ContinuityCheckBuilder.CheckPair> currentChecks = Collections.emptyList();
    @NonNull
    private final Set<String> checkedContinuityKeys = new HashSet<>();

    @Nullable
    private BoardPdfExporter.Mode pendingExportMode;
    private boolean busy;
    @Nullable
    private ExecutorService worker;

    private final ActivityResultLauncher<String> createPdfLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.CreateDocument("application/pdf"),
                    this::onPdfDocumentUriPicked);

    @Override
    protected int getLayoutRes() {
        return R.layout.activity_export_bom;
    }

    @Override
    protected int getTitleRes() {
        return R.string.screen_export_bom;
    }

    @Override
    protected void onScreenCreated(@Nullable Bundle savedInstanceState) {
        boardSummary = findViewById(R.id.export_board_summary);
        btnExportSolderMap = findViewById(R.id.btn_export_solder_map);
        btnExportEtchedPdf = findViewById(R.id.btn_export_etched_pdf);
        btnReroute = findViewById(R.id.btn_reroute_export);
        bomBody = findViewById(R.id.export_bom_body);
        wiresTotals = findViewById(R.id.export_wires_totals);
        wiresBody = findViewById(R.id.export_wires_body);
        voltageInput = findViewById(R.id.export_voltage_input);
        engineeringBody = findViewById(R.id.export_engineering_body);
        continuityEmpty = findViewById(R.id.export_continuity_empty);
        continuityContainer = findViewById(R.id.export_continuity_container);

        if (savedInstanceState != null) {
            ArrayList<String> savedKeys = savedInstanceState.getStringArrayList(STATE_CHECKED_KEYS);
            if (savedKeys != null) {
                checkedContinuityKeys.addAll(savedKeys);
            }
            String savedVoltage = savedInstanceState.getString(STATE_VOLTAGE);
            if (savedVoltage != null) {
                voltageInput.setText(savedVoltage);
            }
        }

        btnExportSolderMap.setOnClickListener(v -> requestPdfExport(BoardPdfExporter.Mode.SOLDER_MAP));
        btnExportEtchedPdf.setOnClickListener(v -> requestPdfExport(BoardPdfExporter.Mode.ETCHED_1_TO_1));
        btnReroute.setOnClickListener(v -> runRoutingAndPersist(null));
        findViewById(R.id.btn_recalc_engineering).setOnClickListener(v -> renderEngineering());
    }

    @Override
    protected void onDetailsLoaded(@NonNull ProjectWithDetails loaded) {
        this.details = loaded;
        this.currentBom = BomBuilder.build(loaded);
        this.currentChecks = ContinuityCheckBuilder.build(loaded);
        renderAllSections();

        // Compute wire-length breakdown in background if placed components exist.
        if (placedCount(loaded) > 0 && computedRouting == null) {
            computeRoutingPreview(loaded);
        }
    }

    private void computeRoutingPreview(@NonNull ProjectWithDetails input) {
        UiCallback<RoutingResult> cb = UiCallback.of(this, result -> {
            computedRouting = result;
            renderWiresAndSummary();
            renderEngineering();
        }, ignored -> {
            // Preview failure is non-fatal.
        });
        executor().execute(() -> {
            try {
                cb.onSuccess(new GridRouter().route(input, RoutingConfig.forProject(input.project)));
            } catch (RuntimeException e) {
                cb.onError(e);
            }
        });
    }

    // -------------------------------------------------------------------------
    // Routing & PDF Export
    // -------------------------------------------------------------------------

    private void requestPdfExport(@NonNull BoardPdfExporter.Mode mode) {
        if (details == null || details.project == null || busy) {
            return;
        }
        if (placedCount(details) == 0) {
            snack(R.string.export_no_placed_parts);
            return;
        }
        Runnable proceed = () -> {
            if (details.getRouteSegments().isEmpty()) {
                runRoutingAndPersist(() -> launchDocumentPicker(mode));
            } else {
                launchDocumentPicker(mode);
            }
        };

        if (mode == BoardPdfExporter.Mode.ETCHED_1_TO_1) {
            ProjectEntity p = details.project;
            float availW = PdfScale.A4_WIDTH_PT - 2f * PdfScale.DEFAULT_MARGIN_PT;
            float availH = PdfScale.A4_HEIGHT_PT - 92f - 76f;
            PdfScale.FitPlan plan = PdfScale.planA4BoardFit(
                    p.boardWidthUnits, p.boardHeightUnits, availW, availH);
            if (!plan.fitsOneToOne) {
                new MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.export_btn_etched_1to1)
                        .setMessage(R.string.pdf_exceeds_a4_warning)
                        .setNegativeButton(R.string.action_cancel, null)
                        .setPositiveButton(R.string.action_ok, (d, w) -> proceed.run())
                        .show();
                return;
            }
        }
        proceed.run();
    }

    private void runRoutingAndPersist(@Nullable Runnable afterSuccess) {
        if (details == null || details.project == null || busy) {
            return;
        }
        if (placedCount(details) == 0) {
            snack(R.string.board_route_no_placed);
            return;
        }
        setBusy(true);
        ProjectWithDetails input = details;
        long projectId = input.project.id;
        UiCallback<RoutingResult> cb = UiCallback.of(this, result -> {
            computedRouting = result;
            repository.replaceRouteSegments(projectId, result.toRouteSegmentEntities(projectId),
                    UiCallback.of(this, ignored -> {
                        setBusy(false);
                        reload();
                        if (afterSuccess != null) {
                            afterSuccess.run();
                        } else {
                            snack(getString(R.string.board_route_summary,
                                    result.segments.size(),
                                    result.totalJumpers,
                                    String.format(Locale.getDefault(), "%.0f",
                                            result.totalCutLengthMm)));
                        }
                    }, err -> {
                        setBusy(false);
                        snack(R.string.board_save_failed);
                    }));
        }, err -> {
            setBusy(false);
            snack(R.string.board_route_error);
        });
        executor().execute(() -> {
            try {
                cb.onSuccess(new GridRouter().route(input, RoutingConfig.forProject(input.project)));
            } catch (RuntimeException e) {
                cb.onError(e);
            }
        });
    }

    private void launchDocumentPicker(@NonNull BoardPdfExporter.Mode mode) {
        if (details == null || details.project == null) {
            return;
        }
        pendingExportMode = mode;
        String safeName = sanitizeFileName(details.project.name);
        String suffix = mode == BoardPdfExporter.Mode.ETCHED_1_TO_1
                ? "_etched_1to1.pdf" : "_solder_map.pdf";
        createPdfLauncher.launch(safeName + suffix);
    }

    private void onPdfDocumentUriPicked(@Nullable Uri uri) {
        BoardPdfExporter.Mode mode = pendingExportMode;
        pendingExportMode = null;
        if (uri == null || mode == null || details == null) {
            return;
        }

        setBusy(true);
        ProjectWithDetails input = details;
        RoutingResult routing = computedRouting;
        List<BomBuilder.BomEntry> bom = currentBom;
        List<ContinuityCheckBuilder.CheckPair> checks = currentChecks;

        UiCallback<BoardPdfExporter.ExportStats> cb = UiCallback.of(this, stats -> {
            setBusy(false);
            snack(getString(R.string.export_pdf_saved, stats.pageCount));
        }, err -> {
            setBusy(false);
            snack(R.string.export_pdf_failed);
        });

        executor().execute(() -> {
            try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                if (out == null) {
                    throw new IllegalStateException("Unable to open PDF output stream");
                }
                BoardPdfExporter.ExportStats stats = BoardPdfExporter.export(
                        this, input, routing, bom, checks, mode, out);
                cb.onSuccess(stats);
            } catch (Exception e) {
                cb.onError(e);
            }
        });
    }

    // -------------------------------------------------------------------------
    // UI rendering
    // -------------------------------------------------------------------------

    private void renderAllSections() {
        renderBom();
        renderWiresAndSummary();
        renderEngineering();
        renderContinuityChecklist();
    }

    private void renderBom() {
        if (currentBom.isEmpty()) {
            bomBody.setText(R.string.export_empty_bom);
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < currentBom.size(); i++) {
            BomBuilder.BomEntry entry = currentBom.get(i);
            if (i > 0) {
                sb.append('\n');
            }
            String val = entry.valueLabel.isEmpty() ? "" : " (" + entry.valueLabel + ")";
            sb.append(String.format(Locale.getDefault(), "%dx  %s — %s%s",
                    entry.quantity, entry.designatorsText(), entry.templateName, val));
        }
        bomBody.setText(sb.toString());
    }

    private void renderWiresAndSummary() {
        if (details == null || details.project == null) {
            return;
        }
        ProjectEntity p = details.project;
        int segCount = details.getRouteSegments().size();
        String routeStatus = segCount > 0
                ? getString(R.string.export_routes_saved_status, segCount)
                : getString(R.string.export_routes_missing_status);
        boardSummary.setText(getString(BoardFormat.boardTypeLabel(p.boardType))
                + " · " + BoardFormat.sizeMm(this, p.boardWidthUnits, p.boardHeightUnits)
                + "\n" + routeStatus);

        Map<Long, CurrentCalculator.NetCurrentSpec> currentByNet = new HashMap<>();
        for (CurrentCalculator.NetCurrentSpec ncs : CurrentCalculator.calculateForProject(details)) {
            currentByNet.put(ncs.netId, ncs);
        }

        if (computedRouting == null || computedRouting.wireEstimates.isEmpty()) {
            wiresTotals.setText(R.string.export_no_routes_yet);
            EngineeringReport rep = EngineeringAnalyzer.analyze(
                    details, null, EngineeringReportDialog.DEFAULT_SUPPLY_VOLTAGE_V);
            wiresBody.setText(EngineeringReportDialog.formatCurrentTable(this, rep));
            return;
        }

        wiresTotals.setText(getString(
                R.string.export_wires_totals,
                String.format(Locale.getDefault(), "%.1f", computedRouting.totalRouteLengthMm),
                String.format(Locale.getDefault(), "%.1f", computedRouting.totalCutLengthMm),
                computedRouting.totalJumpers));

        StringBuilder sb = new StringBuilder();
        List<WireLengthEstimate> ests = computedRouting.wireEstimates;
        for (int i = 0; i < ests.size(); i++) {
            WireLengthEstimate est = ests.get(i);
            if (i > 0) {
                sb.append('\n');
            }
            CurrentCalculator.NetCurrentSpec ncs = currentByNet.get(est.netId);
            String gauge = ncs != null
                    ? String.format(Locale.getDefault(), "AWG %d / %.2f mm",
                            ncs.spec.recommendedAwg, ncs.spec.recommendedTraceWidthMm)
                    : "AWG 28 / 0.40 mm";
            sb.append(getString(
                    R.string.export_wire_row,
                    est.netName,
                    String.format(Locale.getDefault(), "%.1f", est.routeLengthMm),
                    String.format(Locale.getDefault(), "%.1f", est.totalCutLengthMm),
                    est.jumperCount,
                    gauge));
        }
        wiresBody.setText(sb.toString());
    }

    private void renderEngineering() {
        if (details == null) {
            return;
        }
        double supplyV = EngineeringReportDialog.parseVoltageOrDefault(
                voltageInput.getText() != null ? voltageInput.getText().toString() : "");
        EngineeringReport report = EngineeringAnalyzer.analyze(details, computedRouting, supplyV);
        engineeringBody.setText(EngineeringReportDialog.formatFindings(this, report));
    }

    private void renderContinuityChecklist() {
        continuityContainer.removeAllViews();
        if (currentChecks.isEmpty()) {
            continuityEmpty.setVisibility(View.VISIBLE);
            return;
        }
        continuityEmpty.setVisibility(View.GONE);
        for (ContinuityCheckBuilder.CheckPair pair : currentChecks) {
            String key = pair.toString();
            String tag = pair.type == ContinuityCheckBuilder.CheckType.SHORT_CIRCUIT
                    ? getString(R.string.continuity_short_tag)
                    : getString(R.string.continuity_open_tag);

            CheckBox cb = new CheckBox(this);
            cb.setText(tag + " · " + pair.netLabel + ": " + pair.pointA + " — " + pair.pointB);
            cb.setChecked(checkedContinuityKeys.contains(key));
            cb.setOnCheckedChangeListener((buttonView, isChecked) -> {
                if (isChecked) {
                    checkedContinuityKeys.add(key);
                } else {
                    checkedContinuityKeys.remove(key);
                }
            });
            continuityContainer.addView(cb);
        }
    }

    private void setBusy(boolean value) {
        busy = value;
        btnExportSolderMap.setEnabled(!value);
        btnExportEtchedPdf.setEnabled(!value);
        btnReroute.setEnabled(!value);
    }

    private void snack(int resId) {
        snack(getString(resId));
    }

    private void snack(@NonNull String message) {
        Snackbar.make(findViewById(R.id.export_scroll), message, Snackbar.LENGTH_LONG).show();
    }

    private int placedCount(@NonNull ProjectWithDetails d) {
        int count = 0;
        for (ComponentWithPins cwp : d.getComponents()) {
            if (cwp != null && cwp.component != null && cwp.component.isPlaced) {
                count++;
            }
        }
        return count;
    }

    @NonNull
    private static String sanitizeFileName(@NonNull String raw) {
        String cleaned = raw.trim().replaceAll("[^a-zA-Z0-9._-]+", "_");
        return cleaned.isEmpty() ? "perfpilot_board" : cleaned;
    }

    @NonNull
    private ExecutorService executor() {
        if (worker == null) {
            worker = Executors.newSingleThreadExecutor();
        }
        return worker;
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putStringArrayList(STATE_CHECKED_KEYS, new ArrayList<>(checkedContinuityKeys));
        if (voltageInput != null && voltageInput.getText() != null) {
            outState.putString(STATE_VOLTAGE, voltageInput.getText().toString());
        }
    }

    @Override
    protected void onDestroy() {
        if (worker != null) {
            worker.shutdown();
        }
        super.onDestroy();
    }
}
