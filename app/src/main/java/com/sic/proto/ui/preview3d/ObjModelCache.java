package com.sic.proto.ui.preview3d;

import android.content.Context;
import android.content.res.AssetManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * In-memory cache of parsed component models keyed by {@code ComponentTemplateEntity.code}
 * ({@code IC_DIP_8} → {@code IC_DIP_8.obj + .mtl}), so reopening the 3D view never re-parses a
 * file. Missing or broken models are remembered too and the scene falls back to procedural shapes.
 * The files come from a {@link Source}: app assets ({@code assets/models/}) on Android, a
 * directory in JVM tests. Thread-safe.
 */
public final class ObjModelCache implements Board3DSceneBuilder.ModelProvider {

    /** Folder of the models inside the app assets. */
    public static final String ASSET_DIR = "models";

    /** Opens a model file by plain name; {@code null} if it does not exist. */
    public interface Source {
        @Nullable
        InputStream open(@NonNull String fileName) throws IOException;
    }

    /** Codes and file names are plain identifiers: no paths, no dots. */
    private static final Pattern SAFE_CODE = Pattern.compile("[A-Z0-9_]{1,64}");
    private static final Pattern SAFE_FILE = Pattern.compile("[A-Za-z0-9_\\-]{1,64}\\.mtl");

    @Nullable
    private static ObjModelCache shared;

    @NonNull
    private final Source source;
    private final Map<String, ObjModel> models = new HashMap<>();
    private final Set<String> missing = new HashSet<>();

    public ObjModelCache(@NonNull Source source) {
        this.source = source;
    }

    /** Process-wide cache over the app's {@code assets/models/}. */
    @NonNull
    public static synchronized ObjModelCache shared(@NonNull Context context) {
        if (shared == null) {
            AssetManager assets = context.getApplicationContext().getAssets();
            shared = new ObjModelCache(fileName -> {
                try {
                    return assets.open(ASSET_DIR + "/" + fileName);
                } catch (FileNotFoundException e) {
                    return null;
                }
            });
        }
        return shared;
    }

    /** Cache over a plain directory (JVM tests read {@code app/src/main/assets/models/}). */
    @NonNull
    public static ObjModelCache forDirectory(@NonNull File dir) {
        return new ObjModelCache(fileName -> {
            File f = new File(dir, fileName);
            return f.isFile() ? new FileInputStream(f) : null;
        });
    }

    /** Normalized cache key of a template code, or {@code null} if it can't name a model. */
    @Nullable
    static String key(@Nullable String code) {
        if (code == null) {
            return null;
        }
        String k = code.trim().toUpperCase(Locale.ROOT);
        return SAFE_CODE.matcher(k).matches() ? k : null;
    }

    @Nullable
    @Override
    public ObjModel find(@NonNull String code) {
        return get(code);
    }

    /** The model of {@code code}, parsed once; {@code null} if there is none or it is broken. */
    @Nullable
    public synchronized ObjModel get(@Nullable String code) {
        String k = key(code);
        if (k == null || missing.contains(k)) {
            return null;
        }
        ObjModel cached = models.get(k);
        if (cached != null) {
            return cached;
        }
        ObjModel model = null;
        try {
            InputStream in = source.open(k + ".obj");
            if (in != null) {
                try (Reader r = reader(in)) {
                    model = ObjModelLoader.parse(k, r, this::openMaterial);
                }
            }
        } catch (IOException | RuntimeException e) {
            model = null;
        }
        if (model == null || model.vertexCount == 0) {
            missing.add(k);
            return null;
        }
        models.put(k, model);
        return model;
    }

    /** Number of models parsed so far. */
    public synchronized int size() {
        return models.size();
    }

    @Nullable
    private Reader openMaterial(@NonNull String fileName) throws IOException {
        if (!SAFE_FILE.matcher(fileName).matches()) {
            return null;
        }
        InputStream in = source.open(fileName);
        return in != null ? reader(in) : null;
    }

    @NonNull
    private static Reader reader(@NonNull InputStream in) {
        return new InputStreamReader(in, StandardCharsets.UTF_8);
    }
}
