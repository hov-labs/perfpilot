package com.sic.proto.data.repository;

import androidx.annotation.NonNull;

/** Hears about every change of a project. Called on a background thread, must return quickly. */
public interface ProjectChangeListener {

    /** The project was created or changed; the transaction may not be committed yet. */
    void onProjectChanged(long projectId);

    /** The project is about to be deleted by the user. */
    void onProjectDeleting(@NonNull String ownerUid, @NonNull String cloudId, long deletedAt);
}
