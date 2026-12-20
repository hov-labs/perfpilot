package com.sic.proto.data.repository;

import androidx.annotation.NonNull;

/**
 * Generic asynchronous callback for repository database operations executed on a background thread.
 *
 * @param <T> result payload type
 */
public interface DataCallback<T> {
    /**
     * Invoked when the database operation finishes successfully.
     *
     * @param result operation result (may be {@code null} for void or optional queries)
     */
    void onSuccess(T result);

    /**
     * Invoked when the database operation fails with an exception.
     *
     * @param error failure cause
     */
    void onError(@NonNull Throwable error);
}
