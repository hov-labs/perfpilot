package com.sic.proto.ui.project;

import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.tabs.TabLayout;
import com.google.android.material.textfield.TextInputEditText;
import com.sic.proto.R;
import com.sic.proto.data.entity.ComponentInstanceEntity;
import com.sic.proto.data.entity.ComponentTemplateEntity;
import com.sic.proto.data.model.ComponentCategory;
import com.sic.proto.data.model.ComponentWithPins;
import com.sic.proto.data.model.ProjectWithDetails;
import com.sic.proto.data.model.TemplateWithPins;
import com.sic.proto.data.repository.DuplicateNameException;
import com.sic.proto.domain.DesignatorGenerator;
import com.sic.proto.ui.Labels;
import com.sic.proto.ui.NumberInput;
import com.sic.proto.ui.UiCallback;
import com.sic.proto.ui.schematic.SchematicImportLauncher;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Screen 3 — "Parts library": search and filter the template library, add parts to the project
 * with designator, value and electrical parameters, edit or delete the project's parts.
 */
public class PartsLibraryActivity extends ProjectScreenActivity {

    private static final String STATE_TAB = "selected_tab";
    private static final int TAB_LIBRARY = 0;
    private static final int TAB_PROJECT = 1;

    private final List<TemplateWithPins> allTemplates = new ArrayList<>();
    private final List<TemplateWithPins> shownTemplates = new ArrayList<>();
    private final List<ComponentWithPins> components = new ArrayList<>();

    private TabLayout tabs;
    private View libraryPane;
    private View projectPane;
    private TextView templatesEmpty;
    private View componentsEmpty;
    private RecyclerView.Adapter<TemplateHolder> templatesAdapter;
    private RecyclerView.Adapter<ComponentHolder> componentsAdapter;
    private SchematicImportLauncher importLauncher;
    private String query = "";
    @Nullable
    private Set<ComponentCategory> categoryFilter;

    @Override
    protected int getLayoutRes() {
        return R.layout.activity_parts_library;
    }

    @Override
    protected int getTitleRes() {
        return R.string.screen_parts_library;
    }

    @Override
    protected void onScreenCreated(@Nullable Bundle savedInstanceState) {
        importLauncher = new SchematicImportLauncher(this, projectId, savedInstanceState);
        libraryPane = findViewById(R.id.library_pane);
        projectPane = findViewById(R.id.project_pane);
        templatesEmpty = findViewById(R.id.templates_empty);
        componentsEmpty = findViewById(R.id.components_empty);

        tabs = findViewById(R.id.parts_tabs);
        tabs.addTab(tabs.newTab().setText(R.string.parts_tab_library));
        tabs.addTab(tabs.newTab().setText(getString(R.string.parts_tab_project, 0)));
        tabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override
            public void onTabSelected(TabLayout.Tab tab) {
                showTab(tab.getPosition());
            }

            @Override
            public void onTabUnselected(TabLayout.Tab tab) {
            }

            @Override
            public void onTabReselected(TabLayout.Tab tab) {
            }
        });
        int selected = savedInstanceState != null
                ? savedInstanceState.getInt(STATE_TAB, TAB_LIBRARY) : TAB_LIBRARY;
        TabLayout.Tab tab = tabs.getTabAt(selected);
        if (tab != null) {
            tab.select();
        }
        showTab(selected);

        setupLibrary();
        setupProjectList();
        findViewById(R.id.to_connections_button)
                .setOnClickListener(v -> openScreen(ConnectionsEditorActivity.class));
        findViewById(R.id.components_empty_to_library)
                .setOnClickListener(v -> selectTab(TAB_LIBRARY));
        findViewById(R.id.components_empty_import)
                .setOnClickListener(v -> importLauncher.start());

        repository.getAllTemplatesWithPins(UiCallback.of(this, result -> {
            allTemplates.clear();
            if (result != null) {
                allTemplates.addAll(result);
            }
            applyFilter();
        }, error -> Toast.makeText(this, R.string.error_load_templates,
                Toast.LENGTH_LONG).show()));
    }

    @Override
    public boolean onCreateOptionsMenu(@NonNull Menu menu) {
        getMenuInflater().inflate(R.menu.menu_import, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (item.getItemId() == R.id.action_import_schematic) {
            importLauncher.start();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void selectTab(int position) {
        TabLayout.Tab tab = tabs.getTabAt(position);
        if (tab != null) {
            tab.select();
        }
    }

    private void showTab(int position) {
        libraryPane.setVisibility(position == TAB_LIBRARY ? View.VISIBLE : View.GONE);
        projectPane.setVisibility(position == TAB_PROJECT ? View.VISIBLE : View.GONE);
    }

    // ---------------------------------------------------------------- library

    private void setupLibrary() {
        RecyclerView list = findViewById(R.id.templates_list);
        list.setLayoutManager(new LinearLayoutManager(this));
        templatesAdapter = new RecyclerView.Adapter<TemplateHolder>() {
            @NonNull
            @Override
            public TemplateHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
                return new TemplateHolder(LayoutInflater.from(parent.getContext())
                        .inflate(R.layout.item_template, parent, false));
            }

            @Override
            public void onBindViewHolder(@NonNull TemplateHolder holder, int position) {
                holder.bind(shownTemplates.get(position));
            }

            @Override
            public int getItemCount() {
                return shownTemplates.size();
            }
        };
        list.setAdapter(templatesAdapter);

        TextInputEditText search = findViewById(R.id.search_input);
        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                query = s.toString().trim().toLowerCase(Locale.ROOT);
                applyFilter();
            }
        });

        ChipGroup chips = findViewById(R.id.category_chips);
        chips.setOnCheckedStateChangeListener((group, ids) -> {
            int id = group.getCheckedChipId();
            if (id == R.id.filter_resistors) {
                categoryFilter = EnumSet.of(ComponentCategory.RESISTOR);
            } else if (id == R.id.filter_capacitors) {
                categoryFilter = EnumSet.of(ComponentCategory.CAPACITOR);
            } else if (id == R.id.filter_diodes) {
                categoryFilter = EnumSet.of(ComponentCategory.DIODE, ComponentCategory.LED);
            } else if (id == R.id.filter_transistors) {
                categoryFilter = EnumSet.of(ComponentCategory.TRANSISTOR);
            } else if (id == R.id.filter_ics) {
                categoryFilter = EnumSet.of(ComponentCategory.IC);
            } else if (id == R.id.filter_connectors) {
                categoryFilter = EnumSet.of(ComponentCategory.CONNECTOR);
            } else if (id == R.id.filter_other) {
                categoryFilter = EnumSet.of(ComponentCategory.OTHER);
            } else {
                categoryFilter = null;
            }
            applyFilter();
        });
    }

    @SuppressWarnings("NotifyDataSetChanged")
    private void applyFilter() {
        shownTemplates.clear();
        for (TemplateWithPins t : allTemplates) {
            if (t.template == null) {
                continue;
            }
            if (categoryFilter != null && !categoryFilter.contains(t.template.category)) {
                continue;
            }
            if (!query.isEmpty()
                    && !t.template.name.toLowerCase(Locale.ROOT).contains(query)
                    && !t.template.code.toLowerCase(Locale.ROOT).contains(query)) {
                continue;
            }
            shownTemplates.add(t);
        }
        templatesAdapter.notifyDataSetChanged();
        templatesEmpty.setVisibility(shownTemplates.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void showAddDialog(@NonNull TemplateWithPins item) {
        ComponentTemplateEntity t = item.template;
        List<String> designators = designators(0L);
        ComponentDialog.Values initial = new ComponentDialog.Values();
        initial.designator = DesignatorGenerator.nextForPart(t, designators);
        initial.valueLabel = "";
        initial.voltageV = t.defaultVoltageMaxV;
        initial.powerW = t.defaultPowerMaxW;
        initial.currentMa = 0;
        ComponentDialog.show(this, R.string.dialog_add_part_title, t.name, initial, designators,
                (values, handle) -> repository.addComponentToProject(projectId, t.id,
                        values.designator, values.valueLabel, values.voltageV, values.powerW,
                        values.currentMa, UiCallback.of(this, id -> {
                            handle.dismiss();
                            Toast.makeText(this, getString(R.string.part_added, values.designator),
                                    Toast.LENGTH_SHORT).show();
                            reload();
                        }, error -> onSaveError(error, handle))));
    }

    // ---------------------------------------------------------------- project parts

    private void setupProjectList() {
        RecyclerView list = findViewById(R.id.components_list);
        list.setLayoutManager(new LinearLayoutManager(this));
        componentsAdapter = new RecyclerView.Adapter<ComponentHolder>() {
            @NonNull
            @Override
            public ComponentHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
                return new ComponentHolder(LayoutInflater.from(parent.getContext())
                        .inflate(R.layout.item_component, parent, false));
            }

            @Override
            public void onBindViewHolder(@NonNull ComponentHolder holder, int position) {
                holder.bind(components.get(position));
            }

            @Override
            public int getItemCount() {
                return components.size();
            }
        };
        list.setAdapter(componentsAdapter);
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
        componentsAdapter.notifyDataSetChanged();
        componentsEmpty.setVisibility(components.isEmpty() ? View.VISIBLE : View.GONE);
        TabLayout.Tab tab = tabs.getTabAt(TAB_PROJECT);
        if (tab != null) {
            tab.setText(getString(R.string.parts_tab_project, components.size()));
        }
    }

    private void showEditDialog(@NonNull ComponentWithPins item) {
        ComponentInstanceEntity c = item.component;
        ComponentDialog.Values initial = new ComponentDialog.Values();
        initial.designator = c.designator;
        initial.valueLabel = c.valueLabel;
        initial.voltageV = c.ratedVoltageV;
        initial.powerW = c.ratedPowerW;
        initial.currentMa = c.expectedCurrentMa;
        ComponentDialog.show(this, R.string.dialog_edit_part_title,
                item.template != null ? item.template.name : null, initial, designators(c.id),
                (values, handle) -> repository.updateComponentDetails(c.id, values.designator,
                        values.valueLabel, values.voltageV, values.powerW, values.currentMa,
                        UiCallback.of(this, ignored -> {
                            handle.dismiss();
                            reload();
                        }, error -> onSaveError(error, handle))));
    }

    private void confirmDelete(@NonNull ComponentInstanceEntity c) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.delete_part_title)
                .setMessage(getString(R.string.delete_part_message, c.designator))
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.action_delete, (d, w) ->
                        repository.deleteComponent(c.id, UiCallback.of(this,
                                count -> reload(),
                                error -> Toast.makeText(this, R.string.error_save,
                                        Toast.LENGTH_LONG).show())))
                .show();
    }

    private void onSaveError(@NonNull Throwable error, @NonNull ComponentDialog.Handle handle) {
        if (error instanceof DuplicateNameException) {
            handle.designatorTaken();
        } else {
            handle.failed();
            Toast.makeText(this, R.string.error_save, Toast.LENGTH_LONG).show();
        }
    }

    /** Designators of all project parts except {@code exceptId}. */
    @NonNull
    private List<String> designators(long exceptId) {
        List<String> result = new ArrayList<>(components.size());
        for (ComponentWithPins c : components) {
            if (c.component.id != exceptId) {
                result.add(c.component.designator);
            }
        }
        return result;
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if (tabs != null) {
            outState.putInt(STATE_TAB, tabs.getSelectedTabPosition());
        }
        if (importLauncher != null) {
            importLauncher.saveState(outState);
        }
    }

    // ---------------------------------------------------------------- holders

    final class TemplateHolder extends RecyclerView.ViewHolder {
        private final TextView name;
        private final TextView details;
        private final View add;

        TemplateHolder(@NonNull View itemView) {
            super(itemView);
            name = itemView.findViewById(R.id.template_name);
            details = itemView.findViewById(R.id.template_details);
            add = itemView.findViewById(R.id.template_add);
        }

        void bind(@NonNull TemplateWithPins item) {
            ComponentTemplateEntity t = item.template;
            name.setText(t.name);
            details.setText(getString(R.string.template_details,
                    getString(Labels.category(t.category)), t.code, item.getPins().size()));
            add.setOnClickListener(v -> showAddDialog(item));
            itemView.setOnClickListener(v -> showAddDialog(item));
        }
    }

    final class ComponentHolder extends RecyclerView.ViewHolder {
        private final TextView title;
        private final TextView details;
        private final TextView params;
        private final View delete;

        ComponentHolder(@NonNull View itemView) {
            super(itemView);
            title = itemView.findViewById(R.id.component_title);
            details = itemView.findViewById(R.id.component_details);
            params = itemView.findViewById(R.id.component_params);
            delete = itemView.findViewById(R.id.component_delete);
        }

        void bind(@NonNull ComponentWithPins item) {
            ComponentInstanceEntity c = item.component;
            title.setText(c.valueLabel.isEmpty()
                    ? c.designator : getString(R.string.component_title, c.designator, c.valueLabel));
            String packageName = item.template != null
                    ? item.template.name : getString(R.string.category_other);
            details.setText(getString(R.string.component_details, packageName,
                    item.getPins().size()));
            String paramsText = formatParams(c);
            params.setVisibility(paramsText.isEmpty() ? View.GONE : View.VISIBLE);
            params.setText(paramsText);
            itemView.setOnClickListener(v -> showEditDialog(item));
            delete.setOnClickListener(v -> confirmDelete(c));
        }
    }

    @NonNull
    private String formatParams(@NonNull ComponentInstanceEntity c) {
        List<String> parts = new ArrayList<>(3);
        if (c.ratedVoltageV > 0) {
            parts.add(getString(R.string.unit_volts, NumberInput.format(c.ratedVoltageV)));
        }
        if (c.ratedPowerW > 0) {
            parts.add(getString(R.string.unit_watts, NumberInput.format(c.ratedPowerW)));
        }
        if (c.expectedCurrentMa > 0) {
            parts.add(getString(R.string.unit_milliamps, NumberInput.format(c.expectedCurrentMa)));
        }
        return android.text.TextUtils.join(" · ", parts);
    }
}
