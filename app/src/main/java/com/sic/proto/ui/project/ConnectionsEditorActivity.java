package com.sic.proto.ui.project;

import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.card.MaterialCardView;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.sic.proto.R;
import com.sic.proto.data.entity.NetEntity;
import com.sic.proto.data.entity.PinInstanceEntity;
import com.sic.proto.data.model.ComponentWithPins;
import com.sic.proto.data.model.NetType;
import com.sic.proto.data.model.NetWithPins;
import com.sic.proto.data.model.ProjectWithDetails;
import com.sic.proto.data.repository.DuplicateNameException;
import com.sic.proto.domain.SchematicValidator;
import com.sic.proto.domain.ValidationIssue;
import com.sic.proto.ui.Labels;
import com.sic.proto.ui.NumberInput;
import com.sic.proto.ui.UiCallback;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Screen 4 — "Connections editor": nets of the project, pin assignment and the schematic check
 * banner.
 */
public class ConnectionsEditorActivity extends ProjectScreenActivity {

    private final List<NetEntity> nets = new ArrayList<>();
    /** Pins per net id, in component order (for chips). */
    private final Map<Long, List<String>> pinLabelsByNet = new HashMap<>();
    private final List<ComponentWithPins> components = new ArrayList<>();
    private final Map<Long, NetEntity> netsById = new HashMap<>();
    private List<ValidationIssue> issues = new ArrayList<>();

    private RecyclerView.Adapter<NetHolder> adapter;
    private MaterialCardView banner;
    private TextView bannerText;
    private View emptyState;
    private TextView emptyText;
    private TextView emptyButton;
    private View fab;

    @Override
    protected int getLayoutRes() {
        return R.layout.activity_connections_editor;
    }

    @Override
    protected int getTitleRes() {
        return R.string.screen_connections;
    }

    @Override
    protected void onScreenCreated(@Nullable Bundle savedInstanceState) {
        banner = findViewById(R.id.validation_banner);
        bannerText = findViewById(R.id.validation_banner_text);
        emptyState = findViewById(R.id.nets_empty);
        emptyText = findViewById(R.id.nets_empty_text);
        emptyButton = findViewById(R.id.nets_empty_button);
        fab = findViewById(R.id.fab_new_net);

        RecyclerView list = findViewById(R.id.nets_list);
        list.setLayoutManager(new LinearLayoutManager(this));
        adapter = new RecyclerView.Adapter<NetHolder>() {
            @NonNull
            @Override
            public NetHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
                return new NetHolder(LayoutInflater.from(parent.getContext())
                        .inflate(R.layout.item_net, parent, false));
            }

            @Override
            public void onBindViewHolder(@NonNull NetHolder holder, int position) {
                holder.bind(nets.get(position));
            }

            @Override
            public int getItemCount() {
                return nets.size();
            }
        };
        list.setAdapter(adapter);

        fab.setOnClickListener(v -> showNetDialog(null));
        banner.setOnClickListener(v -> showIssuesDialog());
        findViewById(R.id.to_board_button).setOnClickListener(v -> openScreen(BoardEditorActivity.class));
    }

    @Override
    @SuppressWarnings("NotifyDataSetChanged")
    protected void onDetailsLoaded(@NonNull ProjectWithDetails details) {
        components.clear();
        for (ComponentWithPins c : details.getComponents()) {
            if (c.component != null) {
                components.add(c);
            }
        }
        nets.clear();
        netsById.clear();
        pinLabelsByNet.clear();
        for (NetWithPins n : details.getNets()) {
            if (n.net != null) {
                nets.add(n.net);
                netsById.put(n.net.id, n.net);
                pinLabelsByNet.put(n.net.id, new ArrayList<>());
            }
        }
        for (ComponentWithPins c : components) {
            for (PinInstanceEntity pin : c.getPins()) {
                List<String> labels = pin.netId != null ? pinLabelsByNet.get(pin.netId) : null;
                if (labels != null) {
                    labels.add(c.component.designator + ":" + SchematicValidator.pinLabel(pin));
                }
            }
        }
        adapter.notifyDataSetChanged();
        updateEmptyState();
        updateBanner(SchematicValidator.validate(details));
    }

    private void updateEmptyState() {
        boolean noParts = components.isEmpty();
        boolean noNets = nets.isEmpty();
        fab.setVisibility(noParts ? View.GONE : View.VISIBLE);
        // Nets that outlived their parts stay visible so they can still be edited or deleted.
        emptyState.setVisibility(noNets ? View.VISIBLE : View.GONE);
        if (noParts) {
            emptyText.setText(R.string.nets_empty_no_parts);
            emptyButton.setText(R.string.action_open_parts_library);
            emptyButton.setOnClickListener(v -> openScreen(PartsLibraryActivity.class));
        } else {
            emptyText.setText(R.string.nets_empty_no_nets);
            emptyButton.setText(R.string.action_new_net);
            emptyButton.setOnClickListener(v -> showNetDialog(null));
        }
    }

    // ---------------------------------------------------------------- validation banner

    private void updateBanner(@NonNull List<ValidationIssue> newIssues) {
        issues = newIssues;
        if (components.isEmpty()) {
            banner.setVisibility(View.GONE);
            return;
        }
        banner.setVisibility(View.VISIBLE);
        int errors = SchematicValidator.count(issues, ValidationIssue.Severity.ERROR);
        int warnings = SchematicValidator.count(issues, ValidationIssue.Severity.WARNING);
        int bg;
        int fg;
        if (errors > 0) {
            bg = com.google.android.material.R.attr.colorErrorContainer;
            fg = com.google.android.material.R.attr.colorOnErrorContainer;
            bannerText.setText(getString(R.string.validation_summary, errors, warnings));
        } else if (warnings > 0) {
            bg = com.google.android.material.R.attr.colorTertiaryContainer;
            fg = com.google.android.material.R.attr.colorOnTertiaryContainer;
            bannerText.setText(getString(R.string.validation_summary, errors, warnings));
        } else {
            bg = com.google.android.material.R.attr.colorPrimaryContainer;
            fg = com.google.android.material.R.attr.colorOnPrimaryContainer;
            bannerText.setText(R.string.validation_passed);
        }
        banner.setCardBackgroundColor(themeColor(bg));
        bannerText.setTextColor(themeColor(fg));
    }

    private int themeColor(int attr) {
        return MaterialColors.getColor(banner, attr);
    }

    private void showIssuesDialog() {
        if (issues.isEmpty()) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.validation_title)
                    .setMessage(R.string.validation_passed)
                    .setPositiveButton(R.string.action_ok, null)
                    .show();
            return;
        }
        String[] lines = new String[issues.size()];
        for (int i = 0; i < issues.size(); i++) {
            ValidationIssue issue = issues.get(i);
            lines[i] = getString(issue.severity == ValidationIssue.Severity.ERROR
                    ? R.string.validation_error_prefix : R.string.validation_warning_prefix,
                    Labels.issue(this, issue));
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.validation_title)
                .setItems(lines, null)
                .setPositiveButton(R.string.action_ok, null)
                .show();
    }

    // ---------------------------------------------------------------- net create / edit / delete

    private void showNetDialog(@Nullable NetEntity existing) {
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_net, null, false);
        TextInputLayout nameLayout = view.findViewById(R.id.net_name_layout);
        TextInputEditText nameInput = view.findViewById(R.id.net_name_input);
        TextInputLayout currentLayout = view.findViewById(R.id.net_current_layout);
        TextInputEditText currentInput = view.findViewById(R.id.net_current_input);
        ChipGroup typeGroup = view.findViewById(R.id.net_type_group);

        Map<Integer, NetType> chipTypes = new LinkedHashMap<>();
        chipTypes.put(R.id.net_type_power, NetType.POWER);
        chipTypes.put(R.id.net_type_gnd, NetType.GND);
        chipTypes.put(R.id.net_type_signal, NetType.SIGNAL);
        chipTypes.put(R.id.net_type_high_current, NetType.HIGH_CURRENT);
        chipTypes.put(R.id.net_type_sensitive, NetType.SENSITIVE);

        if (existing != null) {
            nameInput.setText(existing.name);
            currentInput.setText(NumberInput.formatForField(existing.expectedCurrentMa));
            for (Map.Entry<Integer, NetType> e : chipTypes.entrySet()) {
                if (e.getValue() == existing.netType) {
                    typeGroup.check(e.getKey());
                }
            }
        }

        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(existing == null ? R.string.dialog_new_net_title
                        : R.string.dialog_edit_net_title)
                .setView(view)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.action_save, null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    nameLayout.setError(null);
                    currentLayout.setError(null);
                    String name = nameInput.getText() != null
                            ? nameInput.getText().toString().trim() : "";
                    boolean ok = true;
                    if (name.isEmpty()) {
                        nameLayout.setError(getString(R.string.error_net_name_empty));
                        ok = false;
                    } else if (isNetNameTaken(name, existing != null ? existing.id : 0L)) {
                        nameLayout.setError(getString(R.string.error_net_name_taken));
                        ok = false;
                    }
                    Double current = NumberInput.parseNonNegative(currentInput.getText() != null
                            ? currentInput.getText().toString() : null);
                    if (current == null) {
                        currentLayout.setError(getString(R.string.error_number_non_negative));
                        ok = false;
                    }
                    if (!ok) {
                        return;
                    }
                    NetType type = chipTypes.get(typeGroup.getCheckedChipId());
                    if (type == null) {
                        type = NetType.SIGNAL;
                    }
                    View positive = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
                    positive.setEnabled(false);
                    UiCallback.Failure onError = error -> {
                        positive.setEnabled(true);
                        if (error instanceof DuplicateNameException) {
                            nameLayout.setError(getString(R.string.error_net_name_taken));
                        } else {
                            Toast.makeText(this, R.string.error_save, Toast.LENGTH_LONG).show();
                        }
                    };
                    if (existing == null) {
                        repository.createNet(projectId, name, type, current,
                                UiCallback.of(this, id -> {
                                    dialog.dismiss();
                                    reload();
                                }, onError));
                    } else {
                        repository.updateNet(existing.id, name, type, current,
                                UiCallback.of(this, ignored -> {
                                    dialog.dismiss();
                                    reload();
                                }, onError));
                    }
                }));
        dialog.show();
    }

    private boolean isNetNameTaken(@NonNull String name, long selfId) {
        for (NetEntity n : nets) {
            if (n.id != selfId && n.name.trim().equalsIgnoreCase(name)) {
                return true;
            }
        }
        return false;
    }

    private void confirmDeleteNet(@NonNull NetEntity net) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.delete_net_title)
                .setMessage(getString(R.string.delete_net_message, net.name))
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.action_delete, (d, w) ->
                        repository.deleteNet(net.id, UiCallback.of(this,
                                count -> reload(),
                                error -> Toast.makeText(this, R.string.error_save,
                                        Toast.LENGTH_LONG).show())))
                .show();
    }

    // ---------------------------------------------------------------- pin assignment

    private void showPinsDialog(@NonNull NetEntity net) {
        if (components.isEmpty()) {
            Toast.makeText(this, R.string.nets_empty_no_parts, Toast.LENGTH_SHORT).show();
            return;
        }
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_pins, null, false);
        LinearLayout container = view.findViewById(R.id.pins_container);
        List<MaterialCheckBox> boxes = new ArrayList<>();
        List<Long> pinIds = new ArrayList<>();
        int padding = getResources().getDimensionPixelSize(R.dimen.pins_group_spacing);

        for (ComponentWithPins c : components) {
            TextView header = new TextView(this);
            header.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleSmall);
            header.setPadding(0, padding, 0, 0);
            String packageName = c.template != null ? c.template.name : "";
            header.setText(c.component.valueLabel.isEmpty()
                    ? getString(R.string.pins_group_header, c.component.designator, packageName)
                    : getString(R.string.pins_group_header_value, c.component.designator,
                            c.component.valueLabel, packageName));
            container.addView(header);

            for (PinInstanceEntity pin : c.getPins()) {
                MaterialCheckBox box = new MaterialCheckBox(this);
                String label = SchematicValidator.pinLabel(pin);
                boolean inThisNet = pin.netId != null && pin.netId == net.id;
                NetEntity other = !inThisNet && pin.netId != null ? netsById.get(pin.netId) : null;
                box.setText(other != null
                        ? getString(R.string.pin_in_other_net, label, other.name) : label);
                box.setChecked(inThisNet);
                container.addView(box);
                boxes.add(box);
                pinIds.add(pin.id);
            }
        }

        new MaterialAlertDialogBuilder(this)
                .setTitle(getString(R.string.dialog_pins_title, net.name))
                .setView(view)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.action_save, (d, w) -> {
                    List<Long> selected = new ArrayList<>();
                    for (int i = 0; i < boxes.size(); i++) {
                        if (boxes.get(i).isChecked()) {
                            selected.add(pinIds.get(i));
                        }
                    }
                    repository.setNetPins(net.id, selected, UiCallback.of(this,
                            ignored -> reload(),
                            error -> Toast.makeText(this, R.string.error_save,
                                    Toast.LENGTH_LONG).show()));
                })
                .show();
    }

    // ---------------------------------------------------------------- holder

    final class NetHolder extends RecyclerView.ViewHolder {
        private final TextView name;
        private final TextView details;
        private final ChipGroup pins;
        private final TextView noPins;
        private final View edit;
        private final View delete;

        NetHolder(@NonNull View itemView) {
            super(itemView);
            name = itemView.findViewById(R.id.net_name);
            details = itemView.findViewById(R.id.net_details);
            pins = itemView.findViewById(R.id.net_pins);
            noPins = itemView.findViewById(R.id.net_no_pins);
            edit = itemView.findViewById(R.id.net_edit);
            delete = itemView.findViewById(R.id.net_delete);
        }

        void bind(@NonNull NetEntity net) {
            name.setText(net.name);
            String type = getString(Labels.netType(net.netType));
            details.setText(net.expectedCurrentMa > 0
                    ? getString(R.string.net_details_current, type,
                            NumberInput.format(net.expectedCurrentMa))
                    : type);
            pins.removeAllViews();
            List<String> labels = pinLabelsByNet.get(net.id);
            if (labels == null || labels.isEmpty()) {
                noPins.setVisibility(View.VISIBLE);
                pins.setVisibility(View.GONE);
            } else {
                noPins.setVisibility(View.GONE);
                pins.setVisibility(View.VISIBLE);
                for (String label : labels) {
                    Chip chip = new Chip(itemView.getContext());
                    chip.setText(label);
                    chip.setClickable(false);
                    chip.setFocusable(false);
                    pins.addView(chip);
                }
            }
            itemView.setOnClickListener(v -> showPinsDialog(net));
            edit.setOnClickListener(v -> showNetDialog(net));
            delete.setOnClickListener(v -> confirmDeleteNet(net));
            itemView.setContentDescription(TextUtils.concat(net.name, ", ", details.getText()));
        }
    }
}
