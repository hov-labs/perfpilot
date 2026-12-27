package com.sic.proto.domain.sync;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Compares the projects on the phone with those in the cloud (ADR-013). Pure Java.
 *
 * <p>The version with the later {@code updatedAt} wins as a whole. A deletion is a version too: it
 * is a tombstone with its own time, so it beats older changes and loses to later ones.
 */
public final class SyncPlanner {

    /** What to do with one project. */
    public enum Action {
        /** Send the project, or its tombstone, to the cloud. */
        UPLOAD,
        /** Create the project on the phone or replace it with the cloud version. */
        DOWNLOAD_UPSERT,
        /** Delete the project from the phone: it was deleted on another one. */
        DELETE_LOCAL
    }

    private SyncPlanner() {
    }

    /**
     * Actions by {@code cloudId}; projects that need nothing are absent.
     *
     * @param uid   the current account; headers of other accounts are ignored
     * @param local projects on the phone and deletions that have not reached the cloud yet
     * @param cloud documents of the account
     */
    @NonNull
    public static Map<String, Action> plan(
            @NonNull String uid, @NonNull List<SyncHeader> local, @NonNull List<SyncHeader> cloud) {
        Map<String, SyncHeader> onPhone = latest(uid, local);
        Map<String, SyncHeader> inCloud = latest(uid, cloud);
        Map<String, Action> actions = new LinkedHashMap<>();
        for (SyncHeader mine : onPhone.values()) {
            SyncHeader theirs = inCloud.get(mine.cloudId);
            if (theirs != null && mine.deleted && theirs.deleted) {
                continue;
            }
            if (theirs == null || isNewer(mine, theirs)) {
                actions.put(mine.cloudId, Action.UPLOAD);
            } else if (isNewer(theirs, mine)) {
                actions.put(mine.cloudId,
                        theirs.deleted ? Action.DELETE_LOCAL : Action.DOWNLOAD_UPSERT);
            }
        }
        for (SyncHeader theirs : inCloud.values()) {
            if (!theirs.deleted && !onPhone.containsKey(theirs.cloudId)) {
                actions.put(theirs.cloudId, Action.DOWNLOAD_UPSERT);
            }
        }
        return actions;
    }

    /**
     * {@code true} if {@code a} must replace {@code b}. At the same time a deletion beats a change,
     * so that two phones always come to the same result.
     */
    public static boolean isNewer(@NonNull SyncHeader a, @Nullable SyncHeader b) {
        return b == null || a.updatedAt > b.updatedAt
                || a.updatedAt == b.updatedAt && a.deleted && !b.deleted;
    }

    @NonNull
    private static Map<String, SyncHeader> latest(
            @NonNull String uid, @NonNull List<SyncHeader> headers) {
        Map<String, SyncHeader> out = new LinkedHashMap<>();
        for (SyncHeader h : headers) {
            if (uid.equals(h.ownerUid) && isNewer(h, out.get(h.cloudId))) {
                out.put(h.cloudId, h);
            }
        }
        return out;
    }
}
