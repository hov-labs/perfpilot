package com.sic.proto.ui;

import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.sic.proto.R;
import com.sic.proto.data.model.BoardGeometry;
import com.sic.proto.data.model.BoardType;
import com.sic.proto.data.repository.ProtoRepository;
import com.sic.proto.ui.project.ProjectScreenActivity;
import com.sic.proto.ui.project.ProjectWorkspaceActivity;

/**
 * Screen 2 — "New project and board selection": name, board type, template or custom size.
 */
public class NewProjectActivity extends BaseActivity {

    private ProtoRepository repository;
    private TextInputLayout nameLayout;
    private TextInputEditText nameInput;
    private ChipGroup typeGroup;
    private ChipGroup sizeGroup;
    private View customSizeBlock;
    private TextInputLayout widthLayout;
    private TextInputLayout heightLayout;
    private TextInputEditText widthInput;
    private TextInputEditText heightInput;
    private MaterialButton createButton;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (isFinishing()) {
            return;
        }
        setContentView(R.layout.activity_new_project);
        setupToolbar(getString(R.string.screen_new_project), true);
        repository = new ProtoRepository(getApplicationContext());

        nameLayout = findViewById(R.id.name_layout);
        nameInput = findViewById(R.id.name_input);
        typeGroup = findViewById(R.id.board_type_group);
        sizeGroup = findViewById(R.id.board_size_group);
        customSizeBlock = findViewById(R.id.custom_size_block);
        widthLayout = findViewById(R.id.width_layout);
        heightLayout = findViewById(R.id.height_layout);
        widthInput = findViewById(R.id.width_input);
        heightInput = findViewById(R.id.height_input);
        createButton = findViewById(R.id.create_button);

        sizeGroup.setOnCheckedStateChangeListener((group, ids) -> updateCustomVisibility());
        updateCustomVisibility();
        clearErrorOnEdit(nameInput, nameLayout);
        clearErrorOnEdit(widthInput, widthLayout);
        clearErrorOnEdit(heightInput, heightLayout);
        createButton.setOnClickListener(v -> onCreateClicked());
    }

    private void updateCustomVisibility() {
        boolean custom = sizeGroup.getCheckedChipId() == R.id.size_custom;
        customSizeBlock.setVisibility(custom ? View.VISIBLE : View.GONE);
    }

    private void onCreateClicked() {
        String name = nameInput.getText() != null ? nameInput.getText().toString().trim() : "";
        boolean valid = true;
        if (name.isEmpty()) {
            nameLayout.setError(getString(R.string.error_name_empty));
            valid = false;
        }

        int widthUnits;
        int heightUnits;
        int checkedSize = sizeGroup.getCheckedChipId();
        if (checkedSize == R.id.size_50x70) {
            widthUnits = 5000;
            heightUnits = 7000;
        } else if (checkedSize == R.id.size_100x150) {
            widthUnits = 10000;
            heightUnits = 15000;
        } else if (checkedSize == R.id.size_custom) {
            widthUnits = validateDimension(widthInput, widthLayout);
            heightUnits = validateDimension(heightInput, heightLayout);
            if (widthUnits <= 0 || heightUnits <= 0) {
                valid = false;
            }
        } else {
            widthUnits = 7000;
            heightUnits = 9000;
        }
        if (!valid) {
            return;
        }

        BoardType type = selectedBoardType();
        // Perfboards use the 2.54 mm hole pitch; etched boards allow the 1.27 mm half-step (ADR-001).
        int gridStep = type == BoardType.ETCHED_SINGLE
                ? BoardGeometry.HALF_GRID_STEP_UNITS
                : BoardGeometry.DEFAULT_GRID_STEP_UNITS;

        createButton.setEnabled(false);
        repository.createProject(name, type, widthUnits, heightUnits, gridStep,
                UiCallback.of(this, projectId -> {
                    Intent intent = new Intent(this, ProjectWorkspaceActivity.class);
                    intent.putExtra(ProjectScreenActivity.EXTRA_PROJECT_ID, projectId.longValue());
                    startActivity(intent);
                    finish();
                }, error -> {
                    createButton.setEnabled(true);
                    Toast.makeText(this, R.string.error_create_project, Toast.LENGTH_LONG).show();
                }));
    }

    /** Returns the dimension in units, or {@code -1} after showing a field error. */
    private int validateDimension(TextInputEditText input, TextInputLayout layout) {
        BoardSizeInput.Result result = BoardSizeInput.parseMm(
                input.getText() != null ? input.getText().toString() : null);
        if (result.isOk()) {
            return result.units;
        }
        @StringRes int message;
        switch (result.status) {
            case EMPTY:
                message = R.string.error_size_empty;
                break;
            case TOO_SMALL:
                message = R.string.error_size_too_small;
                break;
            case TOO_LARGE:
                message = R.string.error_size_too_large;
                break;
            case NOT_A_NUMBER:
            default:
                message = R.string.error_size_invalid;
                break;
        }
        layout.setError(getString(message));
        return -1;
    }

    private BoardType selectedBoardType() {
        int id = typeGroup.getCheckedChipId();
        if (id == R.id.type_green) {
            return BoardType.GREEN_PERFBOARD;
        } else if (id == R.id.type_etched) {
            return BoardType.ETCHED_SINGLE;
        }
        return BoardType.BROWN_PERFBOARD;
    }

    private static void clearErrorOnEdit(TextInputEditText input, TextInputLayout layout) {
        input.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                layout.setError(null);
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });
    }
}
