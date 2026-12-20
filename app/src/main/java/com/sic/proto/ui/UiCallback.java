package com.sic.proto.ui;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;

import com.sic.proto.data.repository.DataCallback;

import java.lang.ref.WeakReference;

/**
 * Adapts a background {@link DataCallback} to the main thread. Results are dropped silently if the
 * owning activity is already finishing or destroyed.
 */
public final class UiCallback<T> implements DataCallback<T> {

    /** Main-thread result handler. */
    public interface Success<T> {
        void onResult(T result);
    }

    /** Main-thread error handler. */
    public interface Failure {
        void onFailure(@NonNull Throwable error);
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private final WeakReference<Activity> activityRef;
    private final Success<T> success;
    private final Failure failure;

    private UiCallback(Activity activity, Success<T> success, Failure failure) {
        this.activityRef = new WeakReference<>(activity);
        this.success = success;
        this.failure = failure;
    }

    @NonNull
    public static <T> UiCallback<T> of(
            @NonNull Activity activity, @NonNull Success<T> success, @NonNull Failure failure) {
        return new UiCallback<>(activity, success, failure);
    }

    @Override
    public void onSuccess(T result) {
        MAIN.post(() -> {
            if (isAlive()) {
                success.onResult(result);
            }
        });
    }

    @Override
    public void onError(@NonNull Throwable error) {
        MAIN.post(() -> {
            if (isAlive()) {
                failure.onFailure(error);
            }
        });
    }

    private boolean isAlive() {
        Activity activity = activityRef.get();
        return activity != null && !activity.isFinishing() && !activity.isDestroyed();
    }
}
