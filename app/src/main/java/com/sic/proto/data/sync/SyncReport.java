package com.sic.proto.data.sync;

import androidx.annotation.NonNull;

/** Result of one synchronization. Whatever it is, the projects on the phone are usable. */
public final class SyncReport {

    public enum Status {
        OK,
        /** No internet or the server did not answer in time. */
        OFFLINE,
        /** The server refused, or nobody is signed in. */
        ERROR
    }

    @NonNull
    public final Status status;
    /** Projects created or replaced on the phone. */
    public final int downloaded;
    /** Projects and deletions sent to the cloud. */
    public final int uploaded;
    /** Projects deleted from the phone because they were deleted on another one. */
    public final int deleted;
    /** Projects that could not be read or sent; the others are synchronized. */
    public final int failed;

    SyncReport(@NonNull Status status, int downloaded, int uploaded, int deleted, int failed) {
        this.status = status;
        this.downloaded = downloaded;
        this.uploaded = uploaded;
        this.deleted = deleted;
        this.failed = failed;
    }

    /** {@code true} if the list of projects has to be read again. */
    public boolean changedPhone() {
        return downloaded > 0 || deleted > 0;
    }
}
