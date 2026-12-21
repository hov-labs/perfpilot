package com.sic.proto.ui.board;

import android.content.Context;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.IdRes;
import androidx.annotation.NonNull;
import androidx.annotation.StringRes;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.slider.Slider;
import com.sic.proto.R;
import com.sic.proto.domain.placement.PlacementPreset;
import com.sic.proto.ui.ai.AiSettingsDialog;
import com.sic.proto.ui.ai.AiSettingsStore;

import java.text.NumberFormat;
import java.util.List;

/**
 * Screen 5 "Arrange options" bottom sheet (ADR-004, ADR-010): four presets, five weight sliders
 * with live values, the "Smart AI layout (Gemini)" switch with the current key status and an
 * "API key" shortcut. A preset sets the sliders; moving a slider switches to custom weights.
 * The chosen options are saved when the run starts.
 */
public final class ArrangeOptionsSheet {

    /** Called with the chosen options when the user presses "Arrange". */
    public interface Listener {
        void onArrange(@NonNull ArrangeOptions options);
    }

    private static final PlacementPreset[] PRESETS = {
            PlacementPreset.BALANCED, PlacementPreset.MIN_JUMPERS,
            PlacementPreset.COMPACT, PlacementPreset.NEAT_AESTHETIC};
    private static final int[] PRESET_CHIPS = {
            R.id.preset_balanced, R.id.preset_min_jumpers,
            R.id.preset_compact, R.id.preset_neat};

    /** One weight row: label, slider, value. */
    private static final class WeightRow {
        final ArrangeOptions.Range range;
        final Slider slider;
        final TextView value;

        WeightRow(@NonNull View root, @StringRes int label, @NonNull ArrangeOptions.Range range) {
            this.range = range;
            this.slider = root.findViewById(R.id.weight_slider);
            this.value = root.findViewById(R.id.weight_value);
            ((TextView) root.findViewById(R.id.weight_label)).setText(label);
            slider.setValueFrom((float) range.min);
            slider.setValueTo((float) range.max);
            slider.setStepSize((float) range.step);
            slider.setContentDescription(root.getContext().getString(label));
        }

        double get() {
            return slider.getValue();
        }

        void set(double v) {
            slider.setValue((float) range.snap(v));
            show();
        }

        void show() {
            NumberFormat f = NumberFormat.getNumberInstance();
            f.setMinimumFractionDigits(0);
            f.setMaximumFractionDigits(range.isIntegral() ? 0 : 1);
            value.setText(f.format(slider.getValue()));
        }
    }

    private final AiSettingsStore store;
    private final BottomSheetDialog dialog;
    private final ChipGroup presets;
    private final TextView weightsTitle;
    private final WeightRow crossings;
    private final WeightRow wireLength;
    private final WeightRow clearance;
    private final WeightRow connectorEdge;
    private final WeightRow aesthetics;
    private final MaterialSwitch aiSwitch;
    private final MaterialCheckBox pinAnchors;
    private final TextView aiStatus;
    private ArrangeOptions options;
    /** Set while the views are updated from code, so their listeners ignore the change. */
    private boolean updating;

    private ArrangeOptionsSheet(@NonNull Context context, @NonNull Listener listener) {
        this.store = new AiSettingsStore(context);
        this.options = store.loadArrangeOptions();
        dialog = new BottomSheetDialog(context);
        View root = View.inflate(context, R.layout.sheet_arrange_options, null);
        dialog.setContentView(root);

        presets = root.findViewById(R.id.arrange_presets);
        weightsTitle = root.findViewById(R.id.arrange_weights_title);
        crossings = row(root, R.id.weight_crossings, R.string.weight_crossings,
                ArrangeOptions.CROSSINGS);
        wireLength = row(root, R.id.weight_wire_length, R.string.weight_wire_length,
                ArrangeOptions.WIRE_LENGTH);
        clearance = row(root, R.id.weight_clearance, R.string.weight_clearance,
                ArrangeOptions.CLEARANCE);
        connectorEdge = row(root, R.id.weight_connector_edge, R.string.weight_connector_edge,
                ArrangeOptions.CONNECTOR_EDGE);
        aesthetics = row(root, R.id.weight_aesthetics, R.string.weight_aesthetics,
                ArrangeOptions.AESTHETICS);
        aiSwitch = root.findViewById(R.id.arrange_ai_switch);
        aiStatus = root.findViewById(R.id.arrange_ai_status);
        pinAnchors = root.findViewById(R.id.arrange_pin_anchors);

        showOptions();
        refreshAiStatus();

        presets.setOnCheckedStateChangeListener((group, checkedIds) -> onPresetChanged(checkedIds));
        for (WeightRow r : new WeightRow[]{crossings, wireLength, clearance, connectorEdge,
                aesthetics}) {
            r.slider.addOnChangeListener((slider, value, fromUser) -> {
                r.show();
                if (fromUser && !updating) {
                    onWeightsChanged();
                }
            });
        }
        aiSwitch.setOnCheckedChangeListener((button, checked) -> {
            if (!updating) {
                options = options.withUseAiAdvisor(checked);
            }
            pinAnchors.setEnabled(checked);
        });
        pinAnchors.setOnCheckedChangeListener((button, checked) -> {
            if (!updating) {
                options = options.withPinAiAnchors(checked);
            }
        });
        root.findViewById(R.id.arrange_api_key).setOnClickListener(
                v -> AiSettingsDialog.show(context, this::refreshAiStatus));
        root.findViewById(R.id.arrange_cancel).setOnClickListener(v -> dialog.dismiss());
        root.findViewById(R.id.arrange_run).setOnClickListener(v -> {
            ArrangeOptions chosen = options;
            store.saveArrangeOptions(chosen);
            dialog.dismiss();
            listener.onArrange(chosen);
        });

        BottomSheetBehavior<?> behavior = dialog.getBehavior();
        behavior.setSkipCollapsed(true);
        behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
    }

    /** Opens the sheet with the last saved options. */
    @NonNull
    public static BottomSheetDialog show(@NonNull Context context, @NonNull Listener listener) {
        ArrangeOptionsSheet sheet = new ArrangeOptionsSheet(context, listener);
        sheet.dialog.show();
        return sheet.dialog;
    }

    @NonNull
    private static WeightRow row(@NonNull View root, @IdRes int id, @StringRes int label,
            @NonNull ArrangeOptions.Range range) {
        return new WeightRow(root.findViewById(id), label, range);
    }

    private void onPresetChanged(@NonNull List<Integer> checkedIds) {
        if (updating) {
            return;
        }
        PlacementPreset chosen = null;
        if (!checkedIds.isEmpty()) {
            for (int i = 0; i < PRESET_CHIPS.length; i++) {
                if (PRESET_CHIPS[i] == checkedIds.get(0)) {
                    chosen = PRESETS[i];
                }
            }
        }
        // Unchecking the active chip keeps its weights as custom ones.
        options = chosen != null ? options.withPreset(chosen)
                : options.withWeights(options.weightCrossings, options.weightWireLength,
                        options.weightClearance, options.weightConnectorEdge,
                        options.weightAesthetics);
        showOptions();
    }

    private void onWeightsChanged() {
        options = options.withWeights(crossings.get(), wireLength.get(), clearance.get(),
                connectorEdge.get(), aesthetics.get());
        updating = true;
        presets.clearCheck();
        updating = false;
        showWeightsTitle();
    }

    private void showOptions() {
        updating = true;
        if (options.preset == null) {
            presets.clearCheck();
        } else {
            for (int i = 0; i < PRESETS.length; i++) {
                if (PRESETS[i] == options.preset) {
                    presets.check(PRESET_CHIPS[i]);
                }
            }
        }
        crossings.set(options.weightCrossings);
        wireLength.set(options.weightWireLength);
        clearance.set(options.weightClearance);
        connectorEdge.set(options.weightConnectorEdge);
        aesthetics.set(options.weightAesthetics);
        aiSwitch.setChecked(options.useAiAdvisor);
        pinAnchors.setChecked(options.pinAiAnchors);
        pinAnchors.setEnabled(options.useAiAdvisor);
        updating = false;
        showWeightsTitle();
    }

    private void showWeightsTitle() {
        weightsTitle.setText(options.isCustom()
                ? R.string.arrange_weights_custom : R.string.arrange_weights_preset);
    }

    private void refreshAiStatus() {
        aiStatus.setText(store.hasApiKey()
                ? R.string.arrange_ai_status_online : R.string.arrange_ai_status_offline);
    }
}
