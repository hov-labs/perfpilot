package com.sic.proto.ui.auth;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import com.google.android.gms.tasks.Task;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

/**
 * One request to Firebase at a time for the sign-in and verification screens. Lives through
 * screen rotation, so an answer is never lost. All methods are called on the main thread.
 */
public final class AuthViewModel extends ViewModel {

    /** What the request asked for. */
    enum Request {
        SIGN_IN,
        REGISTER,
        RESET_PASSWORD,
        CHECK_VERIFIED,
        RESEND
    }

    /** Answer to one request; the screen handles it once and calls {@link #consumeResult()}. */
    static final class Result {
        @NonNull
        final Request request;
        /** Error message, {@code 0} on success. */
        @StringRes
        final int error;

        Result(@NonNull Request request, @StringRes int error) {
            this.request = request;
            this.error = error;
        }
    }

    private final MutableLiveData<Boolean> busy = new MutableLiveData<>(false);
    private final MutableLiveData<Result> result = new MutableLiveData<>();

    @NonNull
    LiveData<Boolean> busy() {
        return busy;
    }

    @NonNull
    LiveData<Result> result() {
        return result;
    }

    void consumeResult() {
        result.setValue(null);
    }

    void signIn(@NonNull String email, @NonNull String password) {
        if (start()) {
            finishWith(Request.SIGN_IN,
                    FirebaseAuth.getInstance().signInWithEmailAndPassword(email, password));
        }
    }

    /** Creates the account and sends the verification email. */
    void register(@NonNull String email, @NonNull String password) {
        if (!start()) {
            return;
        }
        FirebaseAuth.getInstance().createUserWithEmailAndPassword(email, password)
                .addOnCompleteListener(created -> {
                    FirebaseUser user = AuthSession.user();
                    if (created.isSuccessful() && user != null) {
                        finishWith(Request.REGISTER, AuthSession.sendVerification(user));
                    } else {
                        finish(Request.REGISTER, error(created));
                    }
                });
    }

    void resetPassword(@NonNull String email) {
        if (start()) {
            finishWith(Request.RESET_PASSWORD,
                    FirebaseAuth.getInstance().sendPasswordResetEmail(email));
        }
    }

    /** Asks the server whether the address has been confirmed meanwhile. */
    void checkVerified(@NonNull FirebaseUser user) {
        if (start()) {
            finishWith(Request.CHECK_VERIFIED, user.reload());
        }
    }

    void resend(@NonNull FirebaseUser user) {
        if (start()) {
            finishWith(Request.RESEND, AuthSession.sendVerification(user));
        }
    }

    /** {@code false} while another request is running (a double tap). */
    private boolean start() {
        if (Boolean.TRUE.equals(busy.getValue())) {
            return false;
        }
        busy.setValue(true);
        return true;
    }

    private void finishWith(@NonNull Request request, @NonNull Task<?> task) {
        task.addOnCompleteListener(done ->
                finish(request, done.isSuccessful() ? null : error(done)));
    }

    private void finish(@NonNull Request request, @Nullable Exception error) {
        busy.setValue(false);
        result.setValue(new Result(request, error == null ? 0 : AuthErrors.messageOf(error)));
    }

    /** A cancelled task has no exception of its own. */
    @NonNull
    private static Exception error(@NonNull Task<?> task) {
        Exception error = task.getException();
        return error != null ? error : new IllegalStateException("cancelled");
    }
}
