package com.sic.proto.domain.auth;

import androidx.annotation.NonNull;

/** Decides which part of the app is open for the current account (ADR-012). Pure Java. */
public final class AuthGate {

    /** Where the user has to be. */
    public enum Screen {
        /** Nobody is signed in: sign in or register. */
        LOGIN,
        /** Signed in, but the email address is not confirmed yet. */
        VERIFY_EMAIL,
        /** The workspace: "My projects" and everything behind it. */
        MAIN
    }

    private AuthGate() {
    }

    @NonNull
    public static Screen screenFor(boolean isSignedIn, boolean isEmailVerified) {
        if (!isSignedIn) {
            return Screen.LOGIN;
        }
        return isEmailVerified ? Screen.MAIN : Screen.VERIFY_EMAIL;
    }
}
