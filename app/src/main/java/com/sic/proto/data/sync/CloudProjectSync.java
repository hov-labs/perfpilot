package com.sic.proto.data.sync;

import android.content.Context;
import android.net.ConnectivityManager;
import android.os.SystemClock;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.firestore.CollectionReference;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.FirebaseFirestoreException;
import com.google.firebase.firestore.FirebaseFirestoreSettings;
import com.google.firebase.firestore.MemoryCacheSettings;
import com.google.firebase.firestore.Source;
import com.sic.proto.data.db.AppDatabase;
import com.sic.proto.data.model.ProjectWithDetails;
import com.sic.proto.data.repository.DataCallback;
import com.sic.proto.data.repository.ProjectChangeListener;
import com.sic.proto.data.seed.DatabaseSeeder;
import com.sic.proto.domain.sync.ProjectSnapshotCodec;
import com.sic.proto.domain.sync.SyncHeader;
import com.sic.proto.domain.sync.SyncPlanner;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Keeps the projects of the current account in Cloud Firestore, one document per project:
 * {@code users/{uid}/projects/{cloudId}} (ADR-013).
 *
 * <p>Room stays the only storage the screens work with. Everything here runs on one background
 * thread of its own, so without internet, or with a slow one, the app works as before; what could
 * not be sent is found by the next {@link #syncNow} because its time is later than in the cloud.
 */
public final class CloudProjectSync implements ProjectChangeListener {

    private static final String TAG = "CloudProjectSync";

    private static final String NAME = "name";
    private static final String UPDATED_AT = "updatedAt";
    private static final String DELETED = "deleted";
    private static final String SCHEMA_VERSION = "schemaVersion";
    private static final String PAYLOAD = "payloadJson";

    /** Changes made one after another are sent together. */
    private static final long PUSH_DELAY_MS = 2000;
    /** Coming back to the list of projects does not read the cloud more often than this. */
    private static final long AUTO_SYNC_INTERVAL_MS = 60_000;
    private static final long REQUEST_TIMEOUT_S = 15;

    @Nullable
    private static CloudProjectSync instance;

    @Nullable
    private final ConnectivityManager network;
    private final AppDatabase database;
    private final ProjectSyncStore store;
    private final PendingDeletions deletions;
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor();

    /** Changed projects that wait for {@link #PUSH_DELAY_MS}. */
    private final Set<Long> changed = ConcurrentHashMap.newKeySet();
    /** Who waits for the running sync; empty when none is running. Guarded by itself. */
    private final List<DataCallback<SyncReport>> waiting = new ArrayList<>();
    /** Last successful sync, guarded by {@link #waiting}. */
    @Nullable
    private String syncedUid;
    private long syncedAtMs;

    /** Used only on the worker thread. */
    @Nullable
    private FirebaseFirestore firestore;

    @NonNull
    public static synchronized CloudProjectSync getInstance(@NonNull Context context) {
        if (instance == null) {
            instance = new CloudProjectSync(context.getApplicationContext());
        }
        return instance;
    }

    private CloudProjectSync(@NonNull Context app) {
        network = app.getSystemService(ConnectivityManager.class);
        database = AppDatabase.getInstance(app);
        deletions = new PendingDeletions(app);
        store = new ProjectSyncStore(database, OpenProjects::isOpen, deletions::contains);
    }

    // ------------------------------------------------------------------ changes on the phone

    @Override
    public void onProjectChanged(long projectId) {
        if (changed.add(projectId)) {
            later(() -> {
                changed.remove(projectId);
                pushProject(projectId);
            });
        }
    }

    @Override
    public void onProjectDeleting(
            @NonNull String ownerUid, @NonNull String cloudId, long deletedAt) {
        deletions.add(ownerUid, cloudId, deletedAt);
        later(() -> {
            if (ownerUid.equals(CurrentAccount.uid()) && isOnline()) {
                pushDeletion(new SyncHeader(cloudId, ownerUid, deletedAt, true));
            }
        });
    }

    private interface Push {
        void run() throws Exception;
    }

    private void later(@NonNull Push push) {
        worker.schedule(() -> {
            try {
                push.run();
            } catch (Exception e) {
                Log.w(TAG, "Not sent, the next sync will do it: " + e);
            }
        }, PUSH_DELAY_MS, TimeUnit.MILLISECONDS);
    }

    private void pushProject(long projectId) throws Exception {
        String uid = CurrentAccount.uid();
        if (uid == null || !isOnline()) {
            return;
        }
        ProjectSyncStore.claimUnowned(database.projectDao(), uid);
        ProjectWithDetails details = database.projectDao().getProjectWithDetails(projectId);
        if (details != null && details.project != null && uid.equals(details.project.ownerUid)) {
            pushProject(details);
        }
    }

    // ------------------------------------------------------------------ full sync

    /** {@link #syncNow} when the list of projects opens; skipped right after another one. */
    public void syncIfDue(@NonNull DataCallback<SyncReport> callback) {
        synchronized (waiting) {
            if (waiting.isEmpty() && syncedUid != null && syncedUid.equals(CurrentAccount.uid())
                    && SystemClock.elapsedRealtime() - syncedAtMs < AUTO_SYNC_INTERVAL_MS) {
                return;
            }
            syncNow(callback);
        }
    }

    /**
     * Brings the phone and the cloud to the same state. The callback gets a report, never an
     * error, on a background thread. A call during a running sync waits for its report.
     */
    public void syncNow(@NonNull DataCallback<SyncReport> callback) {
        synchronized (waiting) {
            waiting.add(callback);
            if (waiting.size() > 1) {
                return;
            }
        }
        worker.execute(() -> {
            String uid;
            SyncReport report;
            do {
                uid = CurrentAccount.uid();
                report = sync(uid);
            } while (!Objects.equals(uid, CurrentAccount.uid()));
            List<DataCallback<SyncReport>> callbacks;
            synchronized (waiting) {
                syncedUid = report.status == SyncReport.Status.OK ? uid : null;
                syncedAtMs = SystemClock.elapsedRealtime();
                callbacks = new ArrayList<>(waiting);
                waiting.clear();
            }
            for (DataCallback<SyncReport> c : callbacks) {
                c.onSuccess(report);
            }
        });
    }

    @NonNull
    private SyncReport sync(@Nullable String uid) {
        int downloaded = 0;
        int uploaded = 0;
        int deleted = 0;
        int failed = 0;
        SyncReport.Status status = SyncReport.Status.OK;
        try {
            if (uid == null) {
                return new SyncReport(SyncReport.Status.ERROR, 0, 0, 0, 0);
            }
            if (!isOnline()) {
                return new SyncReport(SyncReport.Status.OFFLINE, 0, 0, 0, 0);
            }
            Map<String, DocumentSnapshot> documents = new HashMap<>();
            List<SyncHeader> cloud = new ArrayList<>();
            for (DocumentSnapshot d : await(projects(uid).get(Source.SERVER)).getDocuments()) {
                documents.put(d.getId(), d);
                cloud.add(header(uid, d));
            }
            List<SyncHeader> pending = deletions.of(uid);
            List<SyncHeader> local = store.headers(uid);
            local.addAll(pending);
            Map<String, SyncPlanner.Action> plan = SyncPlanner.plan(uid, local, cloud);
            if (plan.containsValue(SyncPlanner.Action.DOWNLOAD_UPSERT)) {
                // On a new phone the parts library may still be empty.
                DatabaseSeeder.seedBuiltInTemplates(database);
            }

            for (SyncHeader tombstone : pending) {
                if (plan.remove(tombstone.cloudId, SyncPlanner.Action.UPLOAD)) {
                    uploaded += pushDeletion(tombstone) ? 1 : 0;
                } else {
                    deletions.remove(tombstone);
                }
            }
            for (Map.Entry<String, SyncPlanner.Action> e : plan.entrySet()) {
                DocumentSnapshot document = documents.get(e.getKey());
                try {
                    switch (e.getValue()) {
                        case UPLOAD:
                            ProjectWithDetails details = store.load(uid, e.getKey());
                            uploaded += details != null && pushProject(details) ? 1 : 0;
                            break;
                        case DOWNLOAD_UPSERT:
                            downloaded += download(uid, document) ? 1 : 0;
                            break;
                        case DELETE_LOCAL:
                            deleted += store.delete(header(uid, document)) ? 1 : 0;
                            break;
                    }
                } catch (ProjectSnapshotCodec.FormatException | RuntimeException
                         | ExecutionException ex) {
                    if (isNoConnection(ex)) {
                        throw ex;
                    }
                    Log.w(TAG, "Project skipped: " + ex);
                    failed++;
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            status = SyncReport.Status.ERROR;
        } catch (Exception e) {
            Log.w(TAG, "Sync stopped: " + e);
            status = isNoConnection(e) ? SyncReport.Status.OFFLINE : SyncReport.Status.ERROR;
        }
        return new SyncReport(status, downloaded, uploaded, deleted, failed);
    }

    private boolean download(@NonNull String uid, @NonNull DocumentSnapshot document)
            throws ProjectSnapshotCodec.FormatException {
        if (isFromNewerApp(document)) {
            throw new IllegalStateException("saved by a newer version of the app");
        }
        String json = document.getString(PAYLOAD);
        return store.save(header(uid, document),
                ProjectSnapshotCodec.decode(json != null ? json : ""));
    }

    // ------------------------------------------------------------------ documents

    private boolean pushProject(@NonNull ProjectWithDetails details) throws ExecutionException,
            InterruptedException, TimeoutException {
        return write(new SyncHeader(Objects.requireNonNull(details.project.cloudId),
                        Objects.requireNonNull(details.project.ownerUid),
                        details.project.updatedAt, false),
                details.project.name, ProjectSnapshotCodec.encode(details));
    }

    private boolean pushDeletion(@NonNull SyncHeader tombstone) throws ExecutionException,
            InterruptedException, TimeoutException {
        boolean sent = write(tombstone, "", "");
        deletions.remove(tombstone);
        return sent;
    }

    /**
     * Writes the version unless the cloud already has it or a later one. It is a transaction, not
     * a plain write: a write made offline would be queued and later replace newer changes.
     */
    private boolean write(@NonNull SyncHeader version, @NonNull String name, @NonNull String json)
            throws ExecutionException, InterruptedException, TimeoutException {
        DocumentReference ref = projects(version.ownerUid).document(version.cloudId);
        Map<String, Object> fields = new HashMap<>();
        fields.put("cloudId", version.cloudId);
        fields.put(NAME, name);
        fields.put(UPDATED_AT, version.updatedAt);
        fields.put(DELETED, version.deleted);
        fields.put(SCHEMA_VERSION, ProjectSnapshotCodec.SCHEMA_VERSION);
        fields.put(PAYLOAD, json);
        return await(firestore().runTransaction(transaction -> {
            DocumentSnapshot current = transaction.get(ref);
            if (current.exists() && (!version.deleted && isFromNewerApp(current)
                    || !SyncPlanner.isNewer(version, header(version.ownerUid, current)))) {
                return false;
            }
            transaction.set(ref, fields);
            return true;
        }));
    }

    @NonNull
    private static SyncHeader header(@NonNull String uid, @NonNull DocumentSnapshot document) {
        Object updatedAt = document.get(UPDATED_AT);
        return new SyncHeader(document.getId(), uid,
                updatedAt instanceof Long ? (Long) updatedAt : 0,
                Boolean.TRUE.equals(document.get(DELETED)));
    }

    private static boolean isFromNewerApp(@NonNull DocumentSnapshot document) {
        Object version = document.get(SCHEMA_VERSION);
        return version instanceof Long && (Long) version > ProjectSnapshotCodec.SCHEMA_VERSION;
    }

    @NonNull
    private CollectionReference projects(@NonNull String uid) {
        return firestore().collection("users").document(uid).collection("projects");
    }

    @NonNull
    private FirebaseFirestore firestore() {
        if (firestore == null) {
            firestore = FirebaseFirestore.getInstance();
            // The projects are in Room already; a second copy on disk is not needed.
            firestore.setFirestoreSettings(new FirebaseFirestoreSettings.Builder()
                    .setLocalCacheSettings(MemoryCacheSettings.newBuilder().build())
                    .build());
        }
        return firestore;
    }

    // ------------------------------------------------------------------ network

    private static <T> T await(@NonNull Task<T> task)
            throws ExecutionException, InterruptedException, TimeoutException {
        return Tasks.await(task, REQUEST_TIMEOUT_S, TimeUnit.SECONDS);
    }

    private boolean isOnline() {
        return network != null && network.getActiveNetwork() != null;
    }

    private static boolean isNoConnection(@NonNull Exception e) {
        if (e instanceof TimeoutException) {
            return true;
        }
        if (!(e.getCause() instanceof FirebaseFirestoreException)) {
            return false;
        }
        FirebaseFirestoreException.Code code =
                ((FirebaseFirestoreException) e.getCause()).getCode();
        return code == FirebaseFirestoreException.Code.UNAVAILABLE
                || code == FirebaseFirestoreException.Code.DEADLINE_EXCEEDED;
    }
}
