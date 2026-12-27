package com.sic.proto.ui.auth;

import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import com.google.firebase.FirebaseNetworkException;
import com.google.firebase.FirebaseTooManyRequestsException;
import com.google.firebase.auth.FirebaseAuthException;
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException;
import com.google.firebase.auth.FirebaseAuthInvalidUserException;
import com.google.firebase.auth.FirebaseAuthUserCollisionException;
import com.google.firebase.auth.FirebaseAuthWeakPasswordException;
import com.sic.proto.R;
import com.sic.proto.domain.auth.AuthValidator;

/** Turns Firebase exceptions and field problems into messages the user understands. */
final class AuthErrors {

    private static final String TAG = "Auth";

    private AuthErrors() {
    }

    @StringRes
    static int messageOf(@Nullable Exception error) {
        if (error instanceof FirebaseNetworkException) {
            return R.string.auth_error_network;
        }
        if (error instanceof FirebaseTooManyRequestsException) {
            return R.string.auth_error_too_many;
        }
        if (error instanceof FirebaseAuthUserCollisionException) {
            return R.string.auth_error_email_taken;
        }
        // A subclass of "invalid credentials", so it goes first.
        if (error instanceof FirebaseAuthWeakPasswordException) {
            return R.string.auth_error_weak_password;
        }
        String code = error instanceof FirebaseAuthException
                ? ((FirebaseAuthException) error).getErrorCode() : "";
        if ("ERROR_INVALID_EMAIL".equals(code)) {
            return R.string.auth_error_email_invalid;
        }
        if ("ERROR_USER_DISABLED".equals(code)) {
            return R.string.auth_error_disabled;
        }
        if (error instanceof FirebaseAuthInvalidCredentialsException
                || error instanceof FirebaseAuthInvalidUserException) {
            return R.string.auth_error_wrong_credentials;
        }
        // The code only: a message may contain the address.
        Log.w(TAG, "Unexpected error: "
                + (error != null ? error.getClass().getSimpleName() : null) + " " + code);
        return R.string.auth_error_unknown;
    }

    /** Message of a field, {@code 0} when it is fine. */
    @StringRes
    static int messageOf(@NonNull AuthValidator.Problem problem) {
        switch (problem) {
            case EMAIL_EMPTY:
                return R.string.auth_error_email_empty;
            case EMAIL_INVALID:
                return R.string.auth_error_email_invalid;
            case PASSWORD_EMPTY:
                return R.string.auth_error_password_empty;
            case PASSWORD_TOO_SHORT:
                return R.string.auth_error_password_short;
            case CONFIRMATION_EMPTY:
                return R.string.auth_error_confirm_empty;
            case CONFIRMATION_MISMATCH:
                return R.string.auth_error_confirm_mismatch;
            case NONE:
            default:
                return 0;
        }
    }
}
