package com.sic.proto.ui.schematic;

import android.content.ActivityNotFoundException;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.FileProvider;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.sic.proto.R;
import com.sic.proto.ui.ai.AiSettingsDialog;
import com.sic.proto.ui.ai.AiSettingsStore;
import com.sic.proto.ui.project.ProjectScreenActivity;

import java.io.File;
import java.io.IOException;

/**
 * "Import from photo / PDF" for a project screen: checks the Gemini key, lets the user take a
 * photo or pick a file and opens {@link SchematicImportReviewActivity}. Create it in
 * {@code onScreenCreated} (activity results must be registered before the screen starts) and call
 * {@link #saveState} from {@code onSaveInstanceState}: the camera app may push ours out of memory.
 */
public final class SchematicImportLauncher {

    private static final String STATE_PHOTO = "schematic_import_photo";
    /** Shared through {@code res/xml/file_paths.xml}. */
    private static final String PHOTO_DIR = "schematic_import";
    private static final String[] MIME_TYPES = {"image/*", "application/pdf"};

    private final ProjectScreenActivity activity;
    private final long projectId;
    private final ActivityResultLauncher<Uri> takePhoto;
    private final ActivityResultLauncher<String[]> pickFile;
    @Nullable
    private Uri photoUri;

    public SchematicImportLauncher(@NonNull ProjectScreenActivity activity, long projectId,
            @Nullable Bundle savedInstanceState) {
        this.activity = activity;
        this.projectId = projectId;
        String saved = savedInstanceState != null
                ? savedInstanceState.getString(STATE_PHOTO) : null;
        photoUri = saved != null ? Uri.parse(saved) : null;
        takePhoto = activity.registerForActivityResult(
                new ActivityResultContracts.TakePicture(), taken -> {
                    if (Boolean.TRUE.equals(taken) && photoUri != null) {
                        openReview(photoUri);
                    }
                });
        pickFile = activity.registerForActivityResult(
                new ActivityResultContracts.OpenDocument(), uri -> {
                    if (uri != null) {
                        openReview(uri);
                    }
                });
    }

    public void saveState(@NonNull Bundle outState) {
        if (photoUri != null) {
            outState.putString(STATE_PHOTO, photoUri.toString());
        }
    }

    /** Asks for the key if there is none, then for the source. */
    public void start() {
        if (new AiSettingsStore(activity).hasApiKey()) {
            showSources();
            return;
        }
        new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.import_no_key_title)
                .setMessage(R.string.import_no_key_message)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.import_open_ai_settings, (d, w) ->
                        AiSettingsDialog.show(activity, () -> {
                            if (new AiSettingsStore(activity).hasApiKey()) {
                                showSources();
                            }
                        }))
                .show();
    }

    private void showSources() {
        BottomSheetDialog sheet = new BottomSheetDialog(activity);
        View view = View.inflate(activity, R.layout.sheet_import_source, null);
        view.findViewById(R.id.import_take_photo).setOnClickListener(v -> {
            sheet.dismiss();
            launchCamera();
        });
        view.findViewById(R.id.import_pick_file).setOnClickListener(v -> {
            sheet.dismiss();
            try {
                pickFile.launch(MIME_TYPES);
            } catch (ActivityNotFoundException e) {
                toast(R.string.import_no_file_app);
            }
        });
        sheet.setContentView(view);
        sheet.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        sheet.getBehavior().setSkipCollapsed(true);
        sheet.show();
    }

    private void launchCamera() {
        try {
            photoUri = newPhotoUri();
            takePhoto.launch(photoUri);
        } catch (ActivityNotFoundException e) {
            toast(R.string.import_no_camera_app);
        } catch (IOException | RuntimeException e) {
            toast(R.string.import_camera_error);
        }
    }

    /** A fresh file in the private cache; photos of earlier imports are deleted. */
    @NonNull
    private Uri newPhotoUri() throws IOException {
        File dir = new File(activity.getCacheDir(), PHOTO_DIR);
        if (!dir.isDirectory() && !dir.mkdirs()) {
            throw new IOException("Cannot create " + dir);
        }
        File[] old = dir.listFiles();
        if (old != null) {
            for (File f : old) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
        }
        File photo = File.createTempFile("photo", ".jpg", dir);
        return FileProvider.getUriForFile(
                activity, activity.getPackageName() + ".fileprovider", photo);
    }

    private void openReview(@NonNull Uri uri) {
        activity.startActivity(SchematicImportReviewActivity.intentFor(activity, projectId, uri));
    }

    private void toast(int message) {
        Toast.makeText(activity, message, Toast.LENGTH_LONG).show();
    }
}
