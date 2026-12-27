package com.sic.proto.ui.auth;

import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AlertDialog;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.sic.proto.R;
import com.sic.proto.domain.auth.AuthGate;
import com.sic.proto.domain.auth.AuthValidator;
import com.sic.proto.ui.BaseActivity;

/** Sign in, registration and "Forgot password?" by email (ADR-012). */
public class AuthActivity extends BaseActivity {

    private static final String STATE_REGISTER = "register";
    private static final String STATE_RESET_EMAIL = "reset_email";

    private AuthViewModel viewModel;
    private MaterialButtonToggleGroup modeGroup;
    private TextInputLayout emailLayout;
    private TextInputLayout passwordLayout;
    private TextInputLayout confirmLayout;
    private TextInputEditText emailInput;
    private TextInputEditText passwordInput;
    private TextInputEditText confirmInput;
    private TextView errorText;
    private View progress;
    private Button submitButton;
    private Button forgotButton;
    /** Address the reset email was asked for. */
    @NonNull
    private String resetEmail = "";

    @NonNull
    @Override
    protected AuthGate.Screen requiredScreen() {
        return AuthGate.Screen.LOGIN;
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (isFinishing()) {
            return;
        }
        setContentView(R.layout.activity_auth);
        AuthSession.useLanguageOf(this);
        modeGroup = findViewById(R.id.auth_mode_group);
        emailLayout = findViewById(R.id.auth_email_layout);
        passwordLayout = findViewById(R.id.auth_password_layout);
        confirmLayout = findViewById(R.id.auth_confirm_layout);
        emailInput = findViewById(R.id.auth_email_input);
        passwordInput = findViewById(R.id.auth_password_input);
        confirmInput = findViewById(R.id.auth_confirm_input);
        errorText = findViewById(R.id.auth_error);
        progress = findViewById(R.id.auth_progress);
        submitButton = findViewById(R.id.auth_submit);
        forgotButton = findViewById(R.id.auth_forgot);

        clearErrorOnEdit(emailInput, emailLayout);
        clearErrorOnEdit(passwordInput, passwordLayout);
        clearErrorOnEdit(confirmInput, confirmLayout);
        boolean register = savedInstanceState != null
                && savedInstanceState.getBoolean(STATE_REGISTER);
        if (savedInstanceState != null) {
            resetEmail = savedInstanceState.getString(STATE_RESET_EMAIL, "");
        }
        modeGroup.check(register ? R.id.auth_mode_register : R.id.auth_mode_sign_in);
        showMode();
        modeGroup.addOnButtonCheckedListener((group, id, checked) -> {
            if (checked) {
                showMode();
            }
        });
        submitButton.setOnClickListener(v -> submit());
        forgotButton.setOnClickListener(v -> showResetDialog());
        passwordInput.setOnEditorActionListener((v, action, event) -> submitOnDone(action));
        confirmInput.setOnEditorActionListener((v, action, event) -> submitOnDone(action));

        viewModel = new ViewModelProvider(this).get(AuthViewModel.class);
        viewModel.busy().observe(this, this::showBusy);
        viewModel.result().observe(this, this::onResult);
    }

    private boolean isRegister() {
        return modeGroup.getCheckedButtonId() == R.id.auth_mode_register;
    }

    private void showMode() {
        boolean register = isRegister();
        confirmLayout.setVisibility(register ? View.VISIBLE : View.GONE);
        forgotButton.setVisibility(register ? View.GONE : View.VISIBLE);
        submitButton.setText(register ? R.string.auth_action_register : R.string.auth_action_sign_in);
        passwordLayout.setHelperText(register ? getString(R.string.auth_password_helper) : null);
        passwordInput.setImeOptions(
                register ? EditorInfo.IME_ACTION_NEXT : EditorInfo.IME_ACTION_DONE);
        passwordInput.setAutofillHints(register ? "newPassword" : View.AUTOFILL_HINT_PASSWORD);
        emailLayout.setError(null);
        passwordLayout.setError(null);
        confirmLayout.setError(null);
        errorText.setVisibility(View.GONE);
    }

    // ------------------------------------------------------------------ sign in / register

    private boolean submitOnDone(int action) {
        if (action != EditorInfo.IME_ACTION_DONE) {
            return false;
        }
        submit();
        return true;
    }

    private void submit() {
        boolean register = isRegister();
        String email = AuthValidator.normalizeEmail(text(emailInput));
        String password = text(passwordInput);
        boolean valid = check(emailLayout, AuthValidator.checkEmail(email));
        valid &= check(passwordLayout, register ? AuthValidator.checkNewPassword(password)
                : AuthValidator.checkPassword(password));
        if (register) {
            valid &= check(confirmLayout,
                    AuthValidator.checkConfirmation(password, text(confirmInput)));
        }
        errorText.setVisibility(View.GONE);
        if (!valid) {
            return;
        }
        WindowCompat.getInsetsController(getWindow(), submitButton)
                .hide(WindowInsetsCompat.Type.ime());
        if (register) {
            viewModel.register(email, password);
        } else {
            viewModel.signIn(email, password);
        }
    }

    private void onResult(@Nullable AuthViewModel.Result result) {
        if (result == null) {
            return;
        }
        viewModel.consumeResult();
        if (AuthSession.user() != null) {
            // Also when only the verification email failed: the next screen can send it again.
            if (result.request == AuthViewModel.Request.REGISTER && result.error != 0) {
                toast(R.string.verify_send_failed);
            }
            AuthSession.openScreen(this);
        } else if (result.error != 0) {
            errorText.setText(result.error);
            errorText.setVisibility(View.VISIBLE);
        } else if (result.request == AuthViewModel.Request.RESET_PASSWORD) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.auth_reset_sent_title)
                    .setMessage(getString(R.string.auth_reset_sent_message, resetEmail))
                    .setPositiveButton(R.string.action_ok, null)
                    .show();
        }
    }

    private void showBusy(boolean busy) {
        progress.setVisibility(busy ? View.VISIBLE : View.INVISIBLE);
        for (View view : new View[]{submitButton, forgotButton, emailLayout, passwordLayout,
                confirmLayout, findViewById(R.id.auth_mode_sign_in),
                findViewById(R.id.auth_mode_register)}) {
            view.setEnabled(!busy);
        }
    }

    // ------------------------------------------------------------------ forgot password

    private void showResetDialog() {
        View view = View.inflate(this, R.layout.dialog_reset_password, null);
        TextInputLayout layout = view.findViewById(R.id.reset_email_layout);
        TextInputEditText input = view.findViewById(R.id.reset_email_input);
        input.setText(AuthValidator.normalizeEmail(text(emailInput)));
        clearErrorOnEdit(input, layout);
        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.auth_reset_title)
                .setView(view)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.auth_reset_send, null)
                .show();
        // Set after show(): the dialog stays open while the address is wrong.
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String email = AuthValidator.normalizeEmail(text(input));
            if (check(layout, AuthValidator.checkEmail(email))) {
                resetEmail = email;
                errorText.setVisibility(View.GONE);
                dialog.dismiss();
                viewModel.resetPassword(email);
            }
        });
    }

    // ------------------------------------------------------------------ helpers

    /** Shows the problem in the field; {@code true} when there is none. */
    private boolean check(@NonNull TextInputLayout layout, @NonNull AuthValidator.Problem problem) {
        @StringRes int message = AuthErrors.messageOf(problem);
        layout.setError(message == 0 ? null : getString(message));
        return message == 0;
    }

    @NonNull
    private static String text(@NonNull TextInputEditText input) {
        return input.getText() != null ? input.getText().toString() : "";
    }

    private static void clearErrorOnEdit(@NonNull TextInputEditText input,
            @NonNull TextInputLayout layout) {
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

    private void toast(@StringRes int message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if (modeGroup != null) {
            outState.putBoolean(STATE_REGISTER, isRegister());
            outState.putString(STATE_RESET_EMAIL, resetEmail);
        }
    }
}
