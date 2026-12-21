package com.sic.proto.ui.project;

import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.sic.proto.R;
import com.sic.proto.domain.assembly.AssemblyStep;
import com.sic.proto.domain.export.ContinuityCheckBuilder;
import com.sic.proto.ui.board.AssemblyBoardView;
import com.sic.proto.ui.board.BoardModel;

import java.util.List;
import java.util.Set;

/**
 * Screen 8 — the current assembly step: instruction card (title, holes, polarity badge), a
 * Top / Bottom switch and the highlighted board, or the multimeter checklist on the final step.
 * Data comes from the {@link Host} activity, which owns the plan and the step index.
 */
public class AssemblyStepFragment extends Fragment {

    /** Implemented by {@link StepAssemblyActivity}. */
    public interface Host {
        /** The fragment's views exist: bind the current step. */
        void onStepViewReady(@NonNull AssemblyStepFragment fragment);

        /** The user picked a side manually. */
        void onSideChosen(boolean bottom);

        /** A multimeter pair was ticked or unticked on the final step. */
        void onCheckToggled(int index, boolean checked);
    }

    private TextView title;
    private TextView detail;
    private TextView polarity;
    private MaterialButtonToggleGroup sideToggle;
    private AssemblyBoardView board;
    private View checklistScroll;
    private LinearLayout checklist;
    @Nullable
    private Host host;
    private boolean binding;
    /** Identity of the checklist currently shown, to avoid rebuilding it on every bind. */
    @Nullable
    private List<ContinuityCheckBuilder.CheckPair> shownChecks;

    @Override
    public void onAttach(@NonNull Context context) {
        super.onAttach(context);
        host = context instanceof Host ? (Host) context : null;
    }

    @Override
    public void onDetach() {
        host = null;
        super.onDetach();
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_assembly_step, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        title = view.findViewById(R.id.step_title);
        detail = view.findViewById(R.id.step_detail);
        polarity = view.findViewById(R.id.step_polarity);
        sideToggle = view.findViewById(R.id.step_side_toggle);
        board = view.findViewById(R.id.step_board);
        checklistScroll = view.findViewById(R.id.step_checklist_scroll);
        checklist = view.findViewById(R.id.step_checklist);
        sideToggle.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (!isChecked || binding) {
                return;
            }
            boolean bottom = checkedId == R.id.step_side_bottom;
            board.setBottomView(bottom);
            if (host != null) {
                host.onSideChosen(bottom);
            }
        });
        if (host != null) {
            host.onStepViewReady(this);
        }
    }

    @Override
    public void onDestroyView() {
        shownChecks = null;
        super.onDestroyView();
    }

    /** Shows step {@code index} of {@code steps}. */
    void bind(@NonNull BoardModel model, @NonNull List<AssemblyStep> steps, int index,
            boolean bottom, @NonNull Set<Integer> checked) {
        if (title == null) {
            return;
        }
        binding = true;
        AssemblyStep step = steps.get(index);
        title.setText(titleOf(step));
        String detailText = detailOf(step);
        detail.setText(detailText);
        detail.setVisibility(detailText.isEmpty() ? View.GONE : View.VISIBLE);
        String polarityText = polarityOf(step);
        polarity.setText(polarityText);
        polarity.setVisibility(polarityText.isEmpty() ? View.GONE : View.VISIBLE);

        boolean finalStep = step.kind == AssemblyStep.Kind.FINAL_CHECK;
        sideToggle.setVisibility(finalStep ? View.GONE : View.VISIBLE);
        board.setVisibility(finalStep ? View.GONE : View.VISIBLE);
        checklistScroll.setVisibility(finalStep ? View.VISIBLE : View.GONE);
        if (finalStep) {
            bindChecklist(step.checks, checked);
        } else {
            sideToggle.check(bottom ? R.id.step_side_bottom : R.id.step_side_top);
            board.setBottomView(bottom);
            board.setPlan(model, steps, index);
        }
        binding = false;
    }

    private void bindChecklist(@NonNull List<ContinuityCheckBuilder.CheckPair> checks,
            @NonNull Set<Integer> checked) {
        if (shownChecks != checks) {
            shownChecks = checks;
            checklist.removeAllViews();
            int pad = getResources().getDimensionPixelSize(R.dimen.assembly_check_padding);
            for (int i = 0; i < checks.size(); i++) {
                ContinuityCheckBuilder.CheckPair pair = checks.get(i);
                MaterialCheckBox box = new MaterialCheckBox(requireContext());
                box.setText(getString(pair.type == ContinuityCheckBuilder.CheckType.SHORT_CIRCUIT
                                ? R.string.assembly_check_short
                                : R.string.assembly_check_continuity,
                        pair.netLabel, pair.pointA, pair.pointB));
                box.setPadding(pad, pad, pad, pad);
                int position = i;
                box.setOnCheckedChangeListener((b, isChecked) -> {
                    if (!binding && host != null) {
                        host.onCheckToggled(position, isChecked);
                    }
                });
                checklist.addView(box);
            }
        }
        for (int i = 0; i < checklist.getChildCount(); i++) {
            ((MaterialCheckBox) checklist.getChildAt(i)).setChecked(checked.contains(i));
        }
    }

    /** Localized title of a step, e.g. "Install R1 (1 kΩ)". */
    @NonNull
    static String titleOf(@NonNull Context context, @NonNull AssemblyStep step) {
        switch (step.kind) {
            case JUMPER:
                return step.netName.isEmpty()
                        ? context.getString(R.string.assembly_step_jumper_unnamed)
                        : context.getString(R.string.assembly_step_jumper, step.netName);
            case BOTTOM_NET:
                return context.getString(R.string.assembly_step_bottom, step.netName);
            case FINAL_CHECK:
                return context.getString(R.string.assembly_step_final);
            case COMPONENT:
            default:
                return step.valueLabel.isEmpty()
                        ? context.getString(R.string.assembly_step_component, step.designator)
                        : context.getString(R.string.assembly_step_component_value,
                                step.designator, step.valueLabel);
        }
    }

    @NonNull
    private String titleOf(@NonNull AssemblyStep step) {
        return titleOf(requireContext(), step);
    }

    @NonNull
    private String detailOf(@NonNull AssemblyStep step) {
        switch (step.kind) {
            case JUMPER:
                return step.holes.size() >= 2
                        ? getString(R.string.assembly_jumper_ends, step.holes.get(0).label,
                                step.holes.get(1).label)
                        : "";
            case BOTTOM_NET:
                return getString(R.string.assembly_bottom_pins, String.join(", ", step.pinLabels));
            case FINAL_CHECK:
                return getString(step.checks.isEmpty()
                        ? R.string.assembly_final_empty : R.string.assembly_final_hint);
            case COMPONENT:
            default:
                return step.holes.isEmpty() ? ""
                        : getString(R.string.assembly_holes, step.holeLabels());
        }
    }

    @NonNull
    private String polarityOf(@NonNull AssemblyStep step) {
        if (step.markerHole == null) {
            return "";
        }
        switch (step.polarityMark) {
            case ANODE:
                return getString(R.string.assembly_polarity_anode, step.markerHole.label);
            case PLUS:
                return getString(R.string.assembly_polarity_plus, step.markerHole.label);
            case PIN1:
                return getString(R.string.assembly_polarity_pin1, step.markerHole.label);
            case NONE:
            default:
                return "";
        }
    }
}
