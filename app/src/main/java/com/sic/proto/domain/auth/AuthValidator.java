package com.sic.proto.domain.auth;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.regex.Pattern;

/** Checks the sign-in and registration fields before anything is sent. Pure Java. */
public final class AuthValidator {

    /** Shortest password Firebase accepts. */
    public static final int MIN_PASSWORD_LENGTH = 6;

    private static final int MAX_EMAIL_LENGTH = 254;

    /** {@code name@host.zone}, Latin letters only; no dot at the ends of the name or twice. */
    private static final Pattern EMAIL = Pattern.compile(
            "[A-Za-z0-9_%+'-]+(\\.[A-Za-z0-9_%+'-]+)*"
                    + "@([A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?\\.)+[A-Za-z]([A-Za-z0-9-]*[A-Za-z0-9])");

    /** Problem of one field. */
    public enum Problem {
        NONE,
        EMAIL_EMPTY,
        EMAIL_INVALID,
        PASSWORD_EMPTY,
        PASSWORD_TOO_SHORT,
        CONFIRMATION_EMPTY,
        CONFIRMATION_MISMATCH
    }

    private AuthValidator() {
    }

    /** The address without the spaces a keyboard or a paste leaves around it. */
    @NonNull
    public static String normalizeEmail(@Nullable String email) {
        return email == null ? "" : email.trim();
    }

    @NonNull
    public static Problem checkEmail(@Nullable String email) {
        String clean = normalizeEmail(email);
        if (clean.isEmpty()) {
            return Problem.EMAIL_EMPTY;
        }
        return clean.length() <= MAX_EMAIL_LENGTH && EMAIL.matcher(clean).matches()
                ? Problem.NONE : Problem.EMAIL_INVALID;
    }

    /** Password typed to sign in: only has to be there, Firebase checks the rest. */
    @NonNull
    public static Problem checkPassword(@Nullable String password) {
        return password == null || password.isEmpty() ? Problem.PASSWORD_EMPTY : Problem.NONE;
    }

    /** Password of a new account. Never trimmed: spaces are part of it. */
    @NonNull
    public static Problem checkNewPassword(@Nullable String password) {
        Problem problem = checkPassword(password);
        if (problem != Problem.NONE) {
            return problem;
        }
        return password.length() < MIN_PASSWORD_LENGTH ? Problem.PASSWORD_TOO_SHORT : Problem.NONE;
    }

    @NonNull
    public static Problem checkConfirmation(@Nullable String password,
            @Nullable String confirmation) {
        if (confirmation == null || confirmation.isEmpty()) {
            return Problem.CONFIRMATION_EMPTY;
        }
        return confirmation.equals(password) ? Problem.NONE : Problem.CONFIRMATION_MISMATCH;
    }
}
