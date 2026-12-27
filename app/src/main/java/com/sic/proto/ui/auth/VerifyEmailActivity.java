package com.sic.proto.ui.auth;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.snackbar.Snackbar;
import com.google.firebase.auth.FirebaseUser;
import com.sic.proto.R;
import com.sic.proto.domain.auth.AuthGate;
import com.sic.proto.ui.BaseActivity;

/** Holds the user until the email address is confirmed (ADR-012). */
public class VerifyEmailActivity extends BaseActivity {

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tick = this::updateResend;

    private AuthViewModel viewModel;
    private FirebaseUser user;
    private View root;
    private View progress;
    private Button checkButton;
    private Button resendButton;
    private Button signOutButton;
    private boolean busy;

    @NonNull
    @Override
    protected AuthGate.Screen requiredScreen() {
        return AuthGate.Screen.VERIFY_EMAIL;
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        FirebaseUser current = AuthSession.user();
        if (isFinishing() || current == null) {
            return;
        }
        user = current;
        setContentView(R.layout.activity_verify_email);
        AuthSession.useLanguageOf(this);
        root = findViewById(R.id.root);
        progress = findViewById(R.id.verify_progress);
        checkButton = findViewById(R.id.verify_check);
        resendButton = findViewById(R.id.verify_resend);
        signOutButton = findViewById(R.id.verify_sign_out);
        TextView email = findViewById(R.id.verify_email);
        email.setText(user.getEmail());

        viewModel = new ViewModelProvider(this).get(AuthViewModel.class);
        checkButton.setOnClickListener(v -> viewModel.checkVerified(user));
        resendButton.setOnClickListener(v -> viewModel.resend(user));
        signOutButton.setOnClickListener(v -> AuthSession.signOut(this));
        viewModel.busy().observe(this, value -> {
            busy = value;
            progress.setVisibility(busy ? View.VISIBLE : View.INVISIBLE);
            checkButton.setEnabled(!busy);
            signOutButton.setEnabled(!busy);
            updateResend();
        });
        viewModel.result().observe(this, this::onResult);
    }

    @Override
    protected void onStart() {
        super.onStart();
        updateResend();
    }

    @Override
    protected void onStop() {
        handler.removeCallbacks(tick);
        super.onStop();
    }

    private void onResult(@Nullable AuthViewModel.Result result) {
        if (result == null) {
            return;
        }
        viewModel.consumeResult();
        if (AuthSession.screen() != AuthGate.Screen.VERIFY_EMAIL) {
            // Confirmed, or the account was deleted meanwhile and Firebase signed it out.
            AuthSession.openScreen(this);
        } else if (result.error != 0) {
            snack(result.error);
        } else if (result.request == AuthViewModel.Request.RESEND) {
            updateResend();
            snack(R.string.verify_resent);
        } else {
            snack(R.string.verify_not_yet);
        }
    }

    /** "Send again" with a countdown while it is too early for another email. */
    private void updateResend() {
        handler.removeCallbacks(tick);
        int left = AuthSession.resendSecondsLeft(user);
        resendButton.setEnabled(!busy && left == 0);
        resendButton.setText(left == 0 ? getString(R.string.verify_resend)
                : getString(R.string.verify_resend_wait, left));
        if (left > 0) {
            handler.postDelayed(tick, 500);
        }
    }

    private void snack(@StringRes int message) {
        Snackbar.make(root, message, Snackbar.LENGTH_LONG).show();
    }
}
