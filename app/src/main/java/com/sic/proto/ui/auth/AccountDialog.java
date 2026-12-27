package com.sic.proto.ui.auth;

import android.app.Activity;

import androidx.annotation.NonNull;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.firebase.auth.FirebaseUser;
import com.sic.proto.R;

/** "Account": the email address, its status and "Sign out" with a confirmation. */
public final class AccountDialog {

    private AccountDialog() {
    }

    public static void show(@NonNull Activity activity) {
        FirebaseUser user = AuthSession.user();
        if (user == null) {
            AuthSession.openScreen(activity);
            return;
        }
        new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.account_title)
                .setMessage(activity.getString(user.isEmailVerified()
                        ? R.string.account_verified : R.string.account_not_verified,
                        user.getEmail()))
                .setPositiveButton(R.string.action_close, null)
                .setNegativeButton(R.string.account_sign_out, (d, w) -> confirmSignOut(activity))
                .show();
    }

    private static void confirmSignOut(@NonNull Activity activity) {
        new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.account_sign_out_title)
                .setMessage(R.string.account_sign_out_message)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.account_sign_out,
                        (d, w) -> AuthSession.signOut(activity))
                .show();
    }
}
