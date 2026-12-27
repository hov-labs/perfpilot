package com.sic.proto.data.sync;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;

import com.sic.proto.domain.sync.SyncHeader;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Deletions that have not reached the cloud yet, for example made without internet. Without them
 * the next sync would bring the deleted project back.
 */
final class PendingDeletions {

    private static final String PREFS = "perfpilot_sync_prefs";

    private final SharedPreferences prefs;

    PendingDeletions(@NonNull Context context) {
        prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Is on disk when this returns: it is called right before the project is deleted. */
    @SuppressLint("ApplySharedPref")
    void add(@NonNull String uid, @NonNull String cloudId, long deletedAt) {
        prefs.edit().putLong(prefix(uid) + cloudId, deletedAt).commit();
    }

    void remove(@NonNull SyncHeader tombstone) {
        prefs.edit().remove(prefix(tombstone.ownerUid) + tombstone.cloudId).apply();
    }

    boolean contains(@NonNull String uid, @NonNull String cloudId) {
        return prefs.contains(prefix(uid) + cloudId);
    }

    @NonNull
    List<SyncHeader> of(@NonNull String uid) {
        List<SyncHeader> out = new ArrayList<>();
        String prefix = prefix(uid);
        for (Map.Entry<String, ?> e : prefs.getAll().entrySet()) {
            if (e.getKey().startsWith(prefix) && e.getValue() instanceof Long) {
                out.add(new SyncHeader(e.getKey().substring(prefix.length()), uid,
                        (Long) e.getValue(), true));
            }
        }
        return out;
    }

    @NonNull
    private static String prefix(@NonNull String uid) {
        return uid + "/";
    }
}
