package com.sic.proto.ui.auth;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.gms.tasks.Task;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.sic.proto.domain.auth.AuthGate;
import com.sic.proto.domain.auth.ResendCooldown;
import com.sic.proto.ui.MainActivity;

/**
 * The current Firebase account (ADR-012). Firebase keeps it on the device, so a confirmed user
 * also gets in without internet.
 */
public final class AuthSession {

    /** Last verification email of this run of the app: account and time since boot. */
    @Nullable
    private static String sentUid;
    private static long sentAtMs = -1L;

    private AuthSession() {
    }

    @Nullable
    public static FirebaseUser user() {
        return FirebaseAuth.getInstance().getCurrentUser();
    }

    /** The screen the current account may see. */
    @NonNull
    public static AuthGate.Screen screen() {
        FirebaseUser user = user();
        return AuthGate.screenFor(user != null, user != null && user.isEmailVerified());
    }

    /** Opens the screen of the current account as the only one, so "Back" cannot bypass it. */
    public static void openScreen(@NonNull Activity from) {
        Class<? extends Activity> target;
        switch (screen()) {
            case MAIN:
                target = MainActivity.class;
                break;
            case VERIFY_EMAIL:
                target = VerifyEmailActivity.class;
                break;
            case LOGIN:
            default:
                target = AuthActivity.class;
                break;
        }
        from.startActivity(new Intent(from, target)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        from.finish();
    }

    /** Signs out and opens the sign-in screen. Projects stay in the local database. */
    public static void signOut(@NonNull Activity from) {
        FirebaseAuth.getInstance().signOut();
        openScreen(from);
    }

    /**
     * Firebase writes its emails in the language of the app. {@code useAppLanguage()} would take
     * the phone's language on Android 12 and older, where the app language is set by AppCompat.
     */
    static void useLanguageOf(@NonNull Context activity) {
        FirebaseAuth.getInstance().setLanguageCode(
                activity.getResources().getConfiguration().getLocales().get(0).getLanguage());
    }

    // ------------------------------------------------------------------ verification email

    @NonNull
    static Task<Void> sendVerification(@NonNull FirebaseUser user) {
        String uid = user.getUid();
        return user.sendEmailVerification().addOnSuccessListener(ignored -> {
            sentUid = uid;
            sentAtMs = SystemClock.elapsedRealtime();
        });
    }

    /** Seconds until this account may ask for the email again. */
    static int resendSecondsLeft(@NonNull FirebaseUser user) {
        return ResendCooldown.secondsLeft(SystemClock.elapsedRealtime(),
                user.getUid().equals(sentUid) ? sentAtMs : -1L);
    }
}
