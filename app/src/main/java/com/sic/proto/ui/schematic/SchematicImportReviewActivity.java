package com.sic.proto.ui.schematic;

import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.LayoutRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.MaterialAutoCompleteTextView;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.sic.proto.R;
import com.sic.proto.data.model.ComponentWithPins;
import com.sic.proto.data.model.NetWithPins;
import com.sic.proto.data.model.ProjectWithDetails;
import com.sic.proto.data.model.SchematicImport;
import com.sic.proto.data.repository.ImportNameResolver;
import com.sic.proto.domain.ai.ImportNote;
import com.sic.proto.domain.ai.ImportTemplates;
import com.sic.proto.domain.ai.SchematicImportDraft;
import com.sic.proto.ui.Labels;
import com.sic.proto.ui.ai.AiSettingsDialog;
import com.sic.proto.ui.project.ConnectionsEditorActivity;
import com.sic.proto.ui.project.ProjectScreenActivity;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Mandatory manual check of a recognized schematic (TASK-013): shows the progress of the
 * recognition, then the picture, the model's doubts, every part and every net with a checkbox.
 * Nothing is written to the project until the user presses "Import into project".
 */
public class SchematicImportReviewActivity extends ProjectScreenActivity {

    private static final int TYPE_HEADER = 0;
    private static final int TYPE_SECTION = 1;
    private static final int TYPE_PART = 2;
    private static final int TYPE_NET = 3;
    private static final float ALPHA_OFF = 0.5f;

    private final List<String> projectDesignators = new ArrayList<>();
    private final List<String> projectNets = new ArrayList<>();
    /** Names the switched-on parts / nets get because their own are taken in the project. */
    private final Map<SchematicImportDraft.Part, String> partRenames = new HashMap<>();
    private final Map<SchematicImportDraft.Net, String> netRenames = new HashMap<>();

    private SchematicImportViewModel model;
    private Uri source;
    private View progressPane;
    private TextView progressText;
    private ImageView progressImage;
    private View errorPane;
    private View reviewPane;
    private TextView summary;
    private MaterialButton importButton;
    private ReviewAdapter adapter;
    private OnBackPressedCallback discardGuard;

    @NonNull
    static Intent intentFor(@NonNull Context context, long projectId, @NonNull Uri source) {
        return intentFor(context, SchematicImportReviewActivity.class, projectId)
                .setData(source)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    }

    @Override
    protected int getLayoutRes() {
        return R.layout.activity_schematic_import;
    }

    @Override
    protected int getTitleRes() {
        return R.string.screen_schematic_import;
    }

    @Override
    protected void onScreenCreated(@Nullable Bundle savedInstanceState) {
        source = getIntent().getData();
        if (source == null) {
            finish();
            return;
        }
        progressPane = findViewById(R.id.import_progress);
        progressText = findViewById(R.id.import_progress_text);
        progressImage = findViewById(R.id.import_progress_image);
        errorPane = findViewById(R.id.import_error);
        reviewPane = findViewById(R.id.import_review);
        summary = findViewById(R.id.import_summary);
        importButton = findViewById(R.id.import_confirm);

        adapter = new ReviewAdapter();
        RecyclerView list = findViewById(R.id.import_list);
        list.setLayoutManager(new LinearLayoutManager(this));
        list.setItemAnimator(null);
        list.setAdapter(adapter);

        discardGuard = new OnBackPressedCallback(false) {
            @Override
            public void handleOnBackPressed() {
                confirmDiscard();
            }
        };
        getOnBackPressedDispatcher().addCallback(this, discardGuard);

        model = new ViewModelProvider(this).get(SchematicImportViewModel.class);
        findViewById(R.id.import_cancel).setOnClickListener(v -> model.cancel());
        findViewById(R.id.import_retry).setOnClickListener(v -> model.retry(source, language()));
        findViewById(R.id.import_close).setOnClickListener(v -> finish());
        findViewById(R.id.import_ai_settings).setOnClickListener(v ->
                AiSettingsDialog.show(this, () -> model.retry(source, language())));
        importButton.setOnClickListener(v -> model.save(projectId));
        model.phase().observe(this, this::showPhase);
        model.start(source, language());
    }

    @NonNull
    private String language() {
        return getResources().getConfiguration().getLocales().get(0).getLanguage();
    }

    @Override
    protected void onDetailsLoaded(@NonNull ProjectWithDetails details) {
        projectDesignators.clear();
        for (ComponentWithPins c : details.getComponents()) {
            if (c.component != null) {
                projectDesignators.add(c.component.designator);
            }
        }
        projectNets.clear();
        for (NetWithPins n : details.getNets()) {
            if (n.net != null) {
                projectNets.add(n.net.name);
            }
        }
        onDraftChanged();
    }

    // ---------------------------------------------------------------- phases

    private void showPhase(@NonNull SchematicImportViewModel.Phase phase) {
        boolean working = phase == SchematicImportViewModel.Phase.PREPARING
                || phase == SchematicImportViewModel.Phase.RECOGNIZING;
        boolean failed = phase == SchematicImportViewModel.Phase.FAILED;
        progressPane.setVisibility(working ? View.VISIBLE : View.GONE);
        errorPane.setVisibility(failed ? View.VISIBLE : View.GONE);
        reviewPane.setVisibility(working || failed ? View.GONE : View.VISIBLE);
        discardGuard.setEnabled(phase == SchematicImportViewModel.Phase.REVIEW);
        if (working) {
            progressText.setText(phase == SchematicImportViewModel.Phase.PREPARING
                    ? R.string.import_preparing : R.string.import_recognizing);
            progressImage.setImageBitmap(model.preview());
            progressImage.setVisibility(model.preview() != null ? View.VISIBLE : View.GONE);
        } else if (failed) {
            String reason = model.failure();
            ((TextView) findViewById(R.id.import_error_text))
                    .setText(ImportTexts.failure(this, reason));
            findViewById(R.id.import_retry).setVisibility(
                    ImportTexts.canRetry(reason) ? View.VISIBLE : View.GONE);
            findViewById(R.id.import_ai_settings).setVisibility(
                    ImportTexts.needsAiSettings(reason) ? View.VISIBLE : View.GONE);
        } else if (phase == SchematicImportViewModel.Phase.SAVED) {
            onSaved();
        } else {
            if (model.takeSaveFailed()) {
                Toast.makeText(this, R.string.import_error_save, Toast.LENGTH_LONG).show();
            }
            onDraftChanged();
        }
    }

    private void onSaved() {
        SchematicImport.Result r = model.result();
        if (r != null) {
            String text = getString(R.string.import_done, r.partCount, r.netCount);
            if (r.renamedCount > 0) {
                text += "\n" + getString(R.string.import_done_renamed, r.renamedCount);
            }
            Toast.makeText(this, text, Toast.LENGTH_LONG).show();
        }
        openScreen(ConnectionsEditorActivity.class);
        finish();
    }

    private void confirmDiscard() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.import_discard_title)
                .setMessage(R.string.import_discard_message)
                .setNegativeButton(R.string.import_discard_stay, null)
                .setPositiveButton(R.string.import_discard_leave, (d, w) -> finish())
                .show();
    }

    // ---------------------------------------------------------------- draft

    /** Recomputes new names, counts and rows after a switch, an edit or a project reload. */
    @SuppressWarnings("NotifyDataSetChanged")
    private void onDraftChanged() {
        SchematicImportDraft draft = model != null ? model.draft() : null;
        if (draft == null) {
            return;
        }
        partRenames.clear();
        netRenames.clear();
        List<SchematicImportDraft.Part> parts = new ArrayList<>();
        List<String> partNames = new ArrayList<>();
        for (SchematicImportDraft.Part p : draft.parts) {
            if (p.included) {
                parts.add(p);
                partNames.add(p.designator());
            }
        }
        List<String> freeParts = ImportNameResolver.designators(partNames, projectDesignators);
        for (int i = 0; i < parts.size(); i++) {
            if (!freeParts.get(i).equals(partNames.get(i))) {
                partRenames.put(parts.get(i), freeParts.get(i));
            }
        }
        List<SchematicImportDraft.Net> nets = new ArrayList<>();
        List<String> netNames = new ArrayList<>();
        for (SchematicImportDraft.Net n : draft.nets) {
            if (draft.willImport(n)) {
                nets.add(n);
                netNames.add(n.name);
            }
        }
        List<String> freeNets = ImportNameResolver.netNames(netNames, projectNets);
        for (int i = 0; i < nets.size(); i++) {
            if (!freeNets.get(i).equals(netNames.get(i))) {
                netRenames.put(nets.get(i), freeNets.get(i));
            }
        }
        summary.setText(getString(R.string.import_summary,
                draft.includedPartCount(), draft.includedNetCount()));
        importButton.setEnabled(draft.includedPartCount() > 0
                && model.phase().getValue() == SchematicImportViewModel.Phase.REVIEW);
        adapter.notifyDataSetChanged();
    }

    private void showEditDialog(@NonNull SchematicImportDraft draft,
            @NonNull SchematicImportDraft.Part part) {
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_import_part, null, false);
        TextInputLayout designatorLayout = view.findViewById(R.id.import_designator_layout);
        TextInputEditText designator = view.findViewById(R.id.import_designator_input);
        TextInputEditText value = view.findViewById(R.id.import_value_input);
        MaterialAutoCompleteTextView template = view.findViewById(R.id.import_template_input);
        designator.setText(part.designator());
        value.setText(part.value());

        List<ImportTemplates.Info> templates = ImportTemplates.all();
        List<String> names = new ArrayList<>();
        for (ImportTemplates.Info t : templates) {
            names.add(t.name);
        }
        ImportTemplates.Info[] chosen = {part.template()};
        template.setAdapter(new ArrayAdapter<>(
                this, android.R.layout.simple_dropdown_item_1line, names));
        template.setText(part.template().name, false);
        template.setOnItemClickListener((p, v, position, id) ->
                chosen[0] = templates.get(position));

        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.dialog_edit_part_title)
                .setView(view)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.action_save, null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String name = text(designator);
                    if (name.isEmpty()) {
                        designatorLayout.setError(getString(R.string.error_designator_empty));
                    } else if (draft.isDesignatorTaken(name, part)) {
                        designatorLayout.setError(getString(R.string.import_designator_taken));
                    } else {
                        draft.editPart(part, name, text(value), chosen[0].code);
                        onDraftChanged();
                        dialog.dismiss();
                    }
                }));
        dialog.show();
    }

    @NonNull
    private static String text(@NonNull TextInputEditText input) {
        return input.getText() != null ? input.getText().toString().trim() : "";
    }

    private void showFullPicture(@NonNull Bitmap bitmap) {
        Dialog dialog = new Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        ImageView image = new ImageView(this);
        image.setImageBitmap(bitmap);
        image.setContentDescription(getString(R.string.import_picture));
        image.setOnClickListener(v -> dialog.dismiss());
        dialog.setContentView(image);
        dialog.show();
    }

    // ---------------------------------------------------------------- list

    /** Header, "Parts" title, parts, "Nets" title, nets. */
    private final class ReviewAdapter extends RecyclerView.Adapter<RowHolder> {

        @Override
        public int getItemCount() {
            SchematicImportDraft draft = model != null ? model.draft() : null;
            return draft == null ? 0 : 3 + draft.parts.size() + draft.nets.size();
        }

        @Override
        public int getItemViewType(int position) {
            int parts = draft().parts.size();
            if (position == 0) {
                return TYPE_HEADER;
            }
            if (position == 1 || position == 2 + parts) {
                return TYPE_SECTION;
            }
            return position < 2 + parts ? TYPE_PART : TYPE_NET;
        }

        @NonNull
        @Override
        public RowHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            switch (viewType) {
                case TYPE_HEADER:
                    return new HeaderHolder(inflate(R.layout.item_import_header, parent));
                case TYPE_SECTION:
                    return new SectionHolder(inflate(R.layout.item_import_section, parent));
                case TYPE_PART:
                    return new PartHolder(inflate(R.layout.item_import_row, parent));
                default:
                    return new NetHolder(inflate(R.layout.item_import_row, parent));
            }
        }

        @Override
        public void onBindViewHolder(@NonNull RowHolder holder, int position) {
            holder.bind(draft(), position);
        }

        @NonNull
        private View inflate(@LayoutRes int layout, @NonNull ViewGroup parent) {
            return LayoutInflater.from(parent.getContext()).inflate(layout, parent, false);
        }

        @NonNull
        private SchematicImportDraft draft() {
            SchematicImportDraft draft = model.draft();
            if (draft == null) {
                throw new IllegalStateException("No draft");
            }
            return draft;
        }
    }

    private abstract static class RowHolder extends RecyclerView.ViewHolder {
        RowHolder(@NonNull View itemView) {
            super(itemView);
        }

        abstract void bind(@NonNull SchematicImportDraft draft, int position);
    }

    private final class HeaderHolder extends RowHolder {
        private final ImageView image;
        private final TextView name;
        private final TextView notes;

        HeaderHolder(@NonNull View itemView) {
            super(itemView);
            image = itemView.findViewById(R.id.import_image);
            name = itemView.findViewById(R.id.import_circuit_name);
            notes = itemView.findViewById(R.id.import_notes);
        }

        @Override
        void bind(@NonNull SchematicImportDraft draft, int position) {
            Bitmap bitmap = model.preview();
            image.setImageBitmap(bitmap);
            image.setOnClickListener(v -> {
                if (bitmap != null) {
                    showFullPicture(bitmap);
                }
            });
            name.setText(draft.circuitName.isEmpty()
                    ? getString(R.string.import_unnamed_circuit) : draft.circuitName);
            StringBuilder sb = new StringBuilder();
            for (ImportNote note : draft.notes) {
                sb.append(sb.length() > 0 ? "\n" : "").append("• ")
                        .append(ImportTexts.note(SchematicImportReviewActivity.this, note));
            }
            notes.setText(sb);
            notes.setVisibility(sb.length() > 0 ? View.VISIBLE : View.GONE);
        }
    }

    private final class SectionHolder extends RowHolder {
        private final TextView title;
        private final TextView hint;

        SectionHolder(@NonNull View itemView) {
            super(itemView);
            title = itemView.findViewById(R.id.import_section_title);
            hint = itemView.findViewById(R.id.import_section_hint);
        }

        @Override
        void bind(@NonNull SchematicImportDraft draft, int position) {
            if (position == 1) {
                title.setText(getString(R.string.import_section_parts,
                        draft.includedPartCount(), draft.parts.size()));
                hint.setText(R.string.import_section_parts_hint);
            } else {
                title.setText(getString(R.string.import_section_nets,
                        draft.includedNetCount(), draft.nets.size()));
                hint.setText(draft.nets.isEmpty() ? R.string.import_section_nets_empty
                        : R.string.import_section_nets_hint);
            }
        }
    }

    /** Common card of a part and a net: checkbox, title, details, optional remark, edit icon. */
    private abstract class CardHolder extends RowHolder {
        final MaterialCheckBox check;
        final View texts;
        final TextView title;
        final TextView details;
        final TextView remark;
        final View edit;

        CardHolder(@NonNull View itemView) {
            super(itemView);
            check = itemView.findViewById(R.id.import_row_check);
            texts = itemView.findViewById(R.id.import_row_texts);
            title = itemView.findViewById(R.id.import_row_title);
            details = itemView.findViewById(R.id.import_row_details);
            remark = itemView.findViewById(R.id.import_row_remark);
            edit = itemView.findViewById(R.id.import_row_edit);
        }

        void showRemark(@NonNull List<String> lines) {
            remark.setText(String.join("\n", lines));
            remark.setVisibility(lines.isEmpty() ? View.GONE : View.VISIBLE);
        }
    }

    private final class PartHolder extends CardHolder {
        PartHolder(@NonNull View itemView) {
            super(itemView);
        }

        @Override
        void bind(@NonNull SchematicImportDraft draft, int position) {
            SchematicImportDraft.Part part = draft.parts.get(position - 2);
            title.setText(part.value().isEmpty() ? part.designator()
                    : getString(R.string.component_title, part.designator(), part.value()));
            details.setText(part.template().name);
            List<String> remarks = new ArrayList<>();
            String newName = partRenames.get(part);
            if (newName != null) {
                remarks.add(getString(R.string.import_will_rename, newName));
            }
            if (part.templateGuessed()) {
                remarks.add(getString(R.string.import_template_guessed));
            }
            showRemark(remarks);
            texts.setAlpha(part.included ? 1f : ALPHA_OFF);
            check.setChecked(part.included);
            check.setContentDescription(part.designator());
            check.setOnClickListener(v -> {
                part.included = check.isChecked();
                onDraftChanged();
            });
            itemView.setOnClickListener(v -> showEditDialog(draft, part));
            edit.setOnClickListener(v -> showEditDialog(draft, part));
        }
    }

    private final class NetHolder extends CardHolder {
        NetHolder(@NonNull View itemView) {
            super(itemView);
            edit.setVisibility(View.GONE);
        }

        @Override
        void bind(@NonNull SchematicImportDraft draft, int position) {
            SchematicImportDraft.Net net = draft.nets.get(position - 3 - draft.parts.size());
            title.setText(getString(R.string.component_title, net.name,
                    getString(Labels.netType(net.type))));
            List<String> pins = draft.pinLabels(net);
            boolean active = draft.willImport(net);
            details.setText(pins.isEmpty() ? getString(R.string.import_net_no_pins)
                    : String.join(", ", pins));
            List<String> remarks = new ArrayList<>();
            String newName = netRenames.get(net);
            if (newName != null) {
                remarks.add(getString(R.string.import_will_rename, newName));
            }
            if (active && pins.size() == 1) {
                remarks.add(getString(R.string.import_net_single_pin));
            }
            showRemark(remarks);
            texts.setAlpha(active ? 1f : ALPHA_OFF);
            check.setEnabled(!pins.isEmpty());
            check.setChecked(active);
            check.setContentDescription(net.name);
            check.setOnClickListener(v -> toggle(net));
            itemView.setOnClickListener(v -> {
                if (!pins.isEmpty()) {
                    toggle(net);
                }
            });
        }

        private void toggle(@NonNull SchematicImportDraft.Net net) {
            net.included = !net.included;
            onDraftChanged();
        }
    }
}
