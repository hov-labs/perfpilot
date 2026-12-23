package com.sic.proto.ui.schematic;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.sic.proto.data.model.SchematicImport;
import com.sic.proto.data.repository.DataCallback;
import com.sic.proto.data.repository.ProtoRepository;
import com.sic.proto.domain.ai.GeminiLayoutAdvisor;
import com.sic.proto.domain.ai.GeminiSchematicImporter;
import com.sic.proto.domain.ai.SchematicImportDraft;
import com.sic.proto.ui.ai.AiSettingsStore;
import com.sic.proto.ui.ai.CancellableHttpTransport;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * One schematic import: prepares the picture, asks Gemini, keeps the draft while the user checks
 * it and saves it on demand. Lives through screen rotation, so neither the request nor the user's
 * corrections are lost. All public methods are called on the main thread.
 */
public final class SchematicImportViewModel extends AndroidViewModel {

    /** What the screen shows. */
    enum Phase {
        PREPARING,
        RECOGNIZING,
        /** See {@link #failure()}. */
        FAILED,
        /** See {@link #draft()}. */
        REVIEW,
        SAVING,
        /** See {@link #result()}. */
        SAVED
    }

    static final String FAILURE_IMAGE = "IMAGE_UNREADABLE";
    static final String FAILURE_PDF = "PDF_UNREADABLE";

    /** One attempt; a cancelled or replaced run may not change the state any more. */
    private static final class Run {
        final AtomicBoolean cancelled = new AtomicBoolean();
        final CancellableHttpTransport transport = new CancellableHttpTransport();

        void cancel() {
            cancelled.set(true);
            transport.cancel();
        }
    }

    private final MutableLiveData<Phase> phase = new MutableLiveData<>();
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    @Nullable
    private Run run;
    @Nullable
    private byte[] jpeg;
    @Nullable
    private Bitmap preview;
    @Nullable
    private SchematicImportDraft draft;
    @Nullable
    private String failure;
    @Nullable
    private SchematicImport.Result result;
    private boolean saveFailed;

    public SchematicImportViewModel(@NonNull Application application) {
        super(application);
    }

    @NonNull
    LiveData<Phase> phase() {
        return phase;
    }

    /** The picture as it was sent; {@code null} until it is prepared. */
    @Nullable
    Bitmap preview() {
        return preview;
    }

    @Nullable
    SchematicImportDraft draft() {
        return draft;
    }

    /** {@code GeminiLayoutAdvisor.REASON_*}, {@code EMPTY_SCHEMATIC} or {@code FAILURE_*}. */
    @Nullable
    String failure() {
        return failure;
    }

    @Nullable
    SchematicImport.Result result() {
        return result;
    }

    /** {@code true} once after a failed save. */
    boolean takeSaveFailed() {
        boolean failed = saveFailed;
        saveFailed = false;
        return failed;
    }

    /** Starts the first attempt; does nothing if one was already started (rotation). */
    void start(@NonNull Uri uri, @NonNull String languageCode) {
        if (phase.getValue() == null) {
            retry(uri, languageCode);
        }
    }

    /** Runs again; a picture that is already prepared is reused. */
    void retry(@NonNull Uri uri, @NonNull String languageCode) {
        if (run != null) {
            run.cancel();
        }
        Run current = new Run();
        run = current;
        failure = null;
        phase.setValue(jpeg == null ? Phase.PREPARING : Phase.RECOGNIZING);
        AiSettingsStore settings = new AiSettingsStore(getApplication());
        String key = settings.getEffectiveApiKey();
        String model = settings.getEffectiveModel();
        byte[] ready = jpeg;
        executor.execute(() -> work(current, uri, ready, key, model, languageCode));
    }

    private void work(@NonNull Run current, @NonNull Uri uri, @Nullable byte[] ready,
            @NonNull String key, @NonNull String model, @NonNull String languageCode) {
        byte[] picture = ready;
        if (picture == null) {
            try {
                picture = SchematicImageLoader.loadJpeg(getApplication(), uri);
            } catch (SchematicImageLoader.ImageException e) {
                finish(current, null, e.pdf ? FAILURE_PDF : FAILURE_IMAGE);
                return;
            }
            byte[] prepared = picture;
            Bitmap bitmap = BitmapFactory.decodeByteArray(prepared, 0, prepared.length);
            post(current, () -> {
                jpeg = prepared;
                preview = bitmap;
                phase.setValue(Phase.RECOGNIZING);
            });
        }
        GeminiSchematicImporter.Outcome outcome = new GeminiSchematicImporter(current.transport,
                key, model, GeminiSchematicImporter.DEFAULT_TIMEOUT_MS)
                .recognize(picture, languageCode, current.cancelled);
        finish(current, outcome.schematic == null ? null
                : new SchematicImportDraft(outcome.schematic), outcome.failure);
    }

    private void finish(@NonNull Run current, @Nullable SchematicImportDraft recognized,
            @Nullable String reason) {
        post(current, () -> {
            draft = recognized;
            failure = reason;
            phase.setValue(recognized != null ? Phase.REVIEW : Phase.FAILED);
        });
    }

    private void post(@NonNull Run current, @NonNull Runnable action) {
        main.post(() -> {
            if (current == run && !current.cancelled.get()) {
                action.run();
            }
        });
    }

    /** Stops preparing or recognizing at once; the network request is aborted. */
    void cancel() {
        Phase now = phase.getValue();
        if (run != null && (now == Phase.PREPARING || now == Phase.RECOGNIZING)) {
            run.cancel();
            failure = GeminiLayoutAdvisor.REASON_CANCELLED;
            phase.setValue(Phase.FAILED);
        }
    }

    /** Saves what the user confirmed; the only place where the import reaches the database. */
    void save(long projectId) {
        if (phase.getValue() != Phase.REVIEW || draft == null || draft.includedPartCount() == 0) {
            return;
        }
        phase.setValue(Phase.SAVING);
        new ProtoRepository(getApplication()).importSchematic(projectId, draft.toImport(),
                new DataCallback<SchematicImport.Result>() {
                    @Override
                    public void onSuccess(SchematicImport.Result saved) {
                        main.post(() -> {
                            result = saved;
                            phase.setValue(Phase.SAVED);
                        });
                    }

                    @Override
                    public void onError(@NonNull Throwable error) {
                        main.post(() -> {
                            saveFailed = true;
                            phase.setValue(Phase.REVIEW);
                        });
                    }
                });
    }

    @Override
    protected void onCleared() {
        if (run != null) {
            run.cancel();
        }
        executor.shutdown();
    }
}
