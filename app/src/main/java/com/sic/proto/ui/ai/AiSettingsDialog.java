package com.sic.proto.ui.ai;

import android.content.Context;
import android.text.Editable;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AlertDialog;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.sic.proto.R;

/**
 * "AI settings": status of the Gemini API key, a masked field to type or paste one (with a
 * show / hide toggle), Save / Clear / Cancel. Opened from Screen 1's menu and from the
 * "Arrange options" panel (ADR-010).
 */
public final class AiSettingsDialog {

    private AiSettingsDialog() {
    }

    /** Shows the dialog; {@code onChanged} runs after the key was saved or cleared. */
    @NonNull
    public static AlertDialog show(@NonNull Context context, @Nullable Runnable onChanged) {
        AiSettingsStore store = new AiSettingsStore(context);
        View view = View.inflate(context, R.layout.dialog_ai_settings, null);
        TextView status = view.findViewById(R.id.ai_key_status);
        TextInputEditText keyInput = view.findViewById(R.id.ai_key_input);
        TextInputEditText modelInput = view.findViewById(R.id.ai_model_input);
        status.setText(statusText(store.getKeySource()));
        keyInput.setText(store.getUserApiKey());
        modelInput.setText(store.getUserModel());

        return new MaterialAlertDialogBuilder(context)
                .setTitle(R.string.ai_settings_title)
                .setView(view)
                .setNegativeButton(R.string.action_cancel, null)
                .setNeutralButton(R.string.action_clear, (d, w) -> {
                    store.clearUserApiKey();
                    store.clearUserModel();
                    Toast.makeText(context, R.string.ai_settings_cleared, Toast.LENGTH_SHORT).show();
                    if (onChanged != null) {
                        onChanged.run();
                    }
                })
                .setPositiveButton(R.string.action_save, (d, w) -> {
                    Editable keyText = keyInput.getText();
                    String key = keyText != null ? keyText.toString() : "";
                    Editable modelText = modelInput.getText();
                    String model = modelText != null ? modelText.toString() : "";
                    store.saveUserApiKey(key);
                    store.saveUserModel(model);
                    boolean empty = ApiKeySource.clean(key).isEmpty() && model.trim().isEmpty();
                    Toast.makeText(context, empty
                                    ? R.string.ai_settings_cleared : R.string.ai_settings_saved,
                            Toast.LENGTH_SHORT).show();
                    if (onChanged != null) {
                        onChanged.run();
                    }
                })
                .show();
    }

    @StringRes
    private static int statusText(@NonNull ApiKeySource source) {
        switch (source) {
            case USER_PREFS:
                return R.string.ai_key_status_user;
            case BUILD_CONFIG:
                return R.string.ai_key_status_build;
            case NONE:
            default:
                return R.string.ai_key_status_none;
        }
    }
}
