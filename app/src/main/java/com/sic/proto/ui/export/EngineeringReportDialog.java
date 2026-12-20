package com.sic.proto.ui.export;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.sic.proto.R;
import com.sic.proto.data.model.ProjectWithDetails;
import com.sic.proto.domain.engineering.CurrentCalculator;
import com.sic.proto.domain.engineering.EngineeringAnalyzer;
import com.sic.proto.domain.engineering.EngineeringFinding;
import com.sic.proto.domain.engineering.EngineeringReport;
import com.sic.proto.domain.routing.RoutingResult;
import com.sic.proto.ui.Labels;
import com.sic.proto.ui.NumberInput;

import java.util.Locale;

/**
 * Shared formatting and dialog presenter for {@link EngineeringReport}, used by both Screen 5
 * (Board Editor) and Screen 7 (Export & BOM).
 */
public final class EngineeringReportDialog {
    public static final double DEFAULT_SUPPLY_VOLTAGE_V = 5.0;

    private EngineeringReportDialog() {
    }

    /** Shows an interactive dialog allowing the user to adjust supply voltage and review findings. */
    public static void show(
            @NonNull Context context,
            @NonNull ProjectWithDetails details,
            @Nullable RoutingResult routing) {
        View view = LayoutInflater.from(context).inflate(R.layout.dialog_engineering_report, null);
        EditText voltageInput = view.findViewById(R.id.supply_voltage_input);
        TextView findingsBody = view.findViewById(R.id.eng_findings_body);
        TextView currentsBody = view.findViewById(R.id.eng_currents_body);

        Runnable render = () -> {
            double v = parseVoltageOrDefault(voltageInput.getText() != null
                    ? voltageInput.getText().toString() : "");
            EngineeringReport report = EngineeringAnalyzer.analyze(details, routing, v);
            findingsBody.setText(formatFindings(context, report));
            currentsBody.setText(formatCurrentTable(context, report));
        };

        view.findViewById(R.id.recalculate_button).setOnClickListener(v -> render.run());
        render.run();

        new MaterialAlertDialogBuilder(context)
                .setTitle(R.string.board_action_engineering_report)
                .setView(view)
                .setPositiveButton(R.string.action_ok, null)
                .show();
    }

    /** Parses a non-negative voltage string, defaulting to {@link #DEFAULT_SUPPLY_VOLTAGE_V}. */
    public static double parseVoltageOrDefault(@Nullable String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return DEFAULT_SUPPLY_VOLTAGE_V;
        }
        double parsed = NumberInput.parseNonNegative(raw);
        return Double.isNaN(parsed) || parsed <= 0.0 ? DEFAULT_SUPPLY_VOLTAGE_V : parsed;
    }

    /** Formats all findings into a readable localized multi-line block. */
    @NonNull
    public static String formatFindings(
            @NonNull Context context, @NonNull EngineeringReport report) {
        if (report.findings.isEmpty()) {
            return context.getString(R.string.eng_no_issues);
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < report.findings.size(); i++) {
            EngineeringFinding f = report.findings.get(i);
            if (i > 0) {
                sb.append('\n');
            }
            String sev = f.severity == EngineeringFinding.Severity.ERROR
                    ? context.getString(R.string.eng_severity_error)
                    : context.getString(R.string.eng_severity_warning);
            String cat = context.getString(Labels.findingCategory(f.category));
            sb.append("[").append(sev).append(" · ").append(cat).append("] ")
                    .append(Labels.finding(context, f));
        }
        return sb.toString();
    }

    /** Formats the per-net trace width / AWG sizing table. */
    @NonNull
    public static String formatCurrentTable(
            @NonNull Context context, @NonNull EngineeringReport report) {
        if (report.netCurrentSpecs.isEmpty()) {
            return context.getString(R.string.eng_no_nets);
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < report.netCurrentSpecs.size(); i++) {
            CurrentCalculator.NetCurrentSpec n = report.netCurrentSpecs.get(i);
            if (i > 0) {
                sb.append('\n');
            }
            sb.append(context.getString(
                    R.string.eng_net_current_row,
                    n.netName,
                    String.format(Locale.getDefault(), "%.0f", n.spec.currentMa),
                    String.format(Locale.getDefault(), "%.2f", n.spec.recommendedTraceWidthMm),
                    n.spec.recommendedAwg,
                    String.format(Locale.getDefault(), "%.2f", n.spec.recommendedAwgAreaMm2)));
        }
        return sb.toString();
    }
}
