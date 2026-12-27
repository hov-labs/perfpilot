package com.sic.proto.domain.sync;

import androidx.annotation.NonNull;

/** What sync needs to know about one copy of a project, on the phone or in the cloud. */
public final class SyncHeader {

    @NonNull
    public final String cloudId;
    @NonNull
    public final String ownerUid;
    /** Time of the last change, or of the deletion. */
    public final long updatedAt;
    /** {@code true} for a tombstone: the project was deleted at {@link #updatedAt}. */
    public final boolean deleted;

    public SyncHeader(
            @NonNull String cloudId, @NonNull String ownerUid, long updatedAt, boolean deleted) {
        this.cloudId = cloudId;
        this.ownerUid = ownerUid;
        this.updatedAt = updatedAt;
        this.deleted = deleted;
    }
}
