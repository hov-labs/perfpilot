package com.sic.proto.ui.project;

import android.app.Activity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AlertDialog;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.sic.proto.R;
import com.sic.proto.domain.DesignatorGenerator;
import com.sic.proto.ui.NumberInput;

import java.util.Collection;

/**
 * Add / edit dialog for a project component: designator, value label and optional rated voltage,
 * power and expected current. Stays open until the input is valid and the save succeeded.
 */
final class ComponentDialog {

    /** Values entered by the user. */
    static final class Values {
        String designator;
        String valueLabel;
        double voltageV;
        double powerW;
        double currentMa;
    }

    /** Persists the values; must call {@link Handle#dismiss()} or {@link Handle#designatorTaken()}. */
    interface Saver {
        void save(@NonNull Values values, @NonNull Handle handle);
    }

    /** Lets the saver close the dialog or report a duplicate designator from the repository. */
    interface Handle {
        void dismiss();

        void designatorTaken();

        void failed();
    }

    private ComponentDialog() {
    }

    static void show(
            @NonNull Activity activity,
            @StringRes int titleRes,
            @Nullable String subtitle,
            @NonNull Values initial,
            @NonNull Collection<String> otherDesignators,
            @NonNull Saver saver) {
        View view = LayoutInflater.from(activity).inflate(R.layout.dialog_component, null, false);
        TextView subtitleView = view.findViewById(R.id.component_dialog_subtitle);
        TextInputLayout designatorLayout = view.findViewById(R.id.designator_layout);
        TextInputLayout voltageLayout = view.findViewById(R.id.voltage_layout);
        TextInputLayout powerLayout = view.findViewById(R.id.power_layout);
        TextInputLayout currentLayout = view.findViewById(R.id.current_layout);
        TextInputEditText designatorInput = view.findViewById(R.id.designator_input);
        TextInputEditText valueInput = view.findViewById(R.id.value_input);
        TextInputEditText voltageInput = view.findViewById(R.id.voltage_input);
        TextInputEditText powerInput = view.findViewById(R.id.power_input);
        TextInputEditText currentInput = view.findViewById(R.id.current_input);

        subtitleView.setVisibility(subtitle == null ? View.GONE : View.VISIBLE);
        subtitleView.setText(subtitle);
        designatorInput.setText(initial.designator);
        valueInput.setText(initial.valueLabel);
        voltageInput.setText(NumberInput.formatForField(initial.voltageV));
        powerInput.setText(NumberInput.formatForField(initial.powerW));
        currentInput.setText(NumberInput.formatForField(initial.currentMa));

        AlertDialog dialog = new MaterialAlertDialogBuilder(activity)
                .setTitle(titleRes)
                .setView(view)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.action_save, null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    designatorLayout.setError(null);
                    voltageLayout.setError(null);
                    powerLayout.setError(null);
                    currentLayout.setError(null);

                    Values values = new Values();
                    values.designator = text(designatorInput);
                    values.valueLabel = text(valueInput);
                    boolean ok = true;
                    if (values.designator.isEmpty()) {
                        designatorLayout.setError(activity.getString(R.string.error_designator_empty));
                        ok = false;
                    } else if (DesignatorGenerator.isTaken(values.designator, otherDesignators)) {
                        designatorLayout.setError(activity.getString(R.string.error_designator_taken));
                        ok = false;
                    }
                    Double voltage = parse(activity, voltageInput, voltageLayout);
                    Double power = parse(activity, powerInput, powerLayout);
                    Double current = parse(activity, currentInput, currentLayout);
                    if (!ok || voltage == null || power == null || current == null) {
                        return;
                    }
                    values.voltageV = voltage;
                    values.powerW = power;
                    values.currentMa = current;

                    View positive = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
                    positive.setEnabled(false);
                    saver.save(values, new Handle() {
                        @Override
                        public void dismiss() {
                            dialog.dismiss();
                        }

                        @Override
                        public void designatorTaken() {
                            positive.setEnabled(true);
                            designatorLayout.setError(
                                    activity.getString(R.string.error_designator_taken));
                        }

                        @Override
                        public void failed() {
                            positive.setEnabled(true);
                        }
                    });
                }));
        dialog.show();
    }

    @Nullable
    private static Double parse(
            @NonNull Activity activity, @NonNull TextInputEditText input,
            @NonNull TextInputLayout layout) {
        Double value = NumberInput.parseNonNegative(text(input));
        if (value == null) {
            layout.setError(activity.getString(R.string.error_number_non_negative));
        }
        return value;
    }

    @NonNull
    private static String text(@NonNull TextInputEditText input) {
        return input.getText() != null ? input.getText().toString().trim() : "";
    }
}
