package com.sic.proto.ui.ai;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.sic.proto.BuildConfig;
import com.sic.proto.domain.ai.GeminiLayoutAdvisor;
import com.sic.proto.domain.placement.PlacementPreset;
import com.sic.proto.ui.board.ArrangeOptions;

/**
 * AI layout settings on the device (ADR-010), in the private {@code perfpilot_ai_prefs} file that
 * is excluded from backups: the Gemini API key typed by the user (it overrides the one built in
 * from {@code local.properties}), optional Gemini model override, and the last "Arrange options".
 */
public final class AiSettingsStore {

    public static final String PREFS_NAME = "perfpilot_ai_prefs";

    private static final String KEY_USER_API_KEY = "user_api_key";
    private static final String KEY_USER_MODEL = "user_model";
    private static final String KEY_PRESET = "arrange_preset";
    private static final String KEY_W_CROSSINGS = "arrange_w_crossings";
    private static final String KEY_W_WIRE = "arrange_w_wire";
    private static final String KEY_W_CLEARANCE = "arrange_w_clearance";
    private static final String KEY_W_EDGE = "arrange_w_connector_edge";
    private static final String KEY_W_AESTHETICS = "arrange_w_aesthetics";
    private static final String KEY_USE_AI = "arrange_use_ai";
    private static final String KEY_PIN_ANCHORS = "arrange_pin_ai_anchors";

    @NonNull
    private final SharedPreferences prefs;

    public AiSettingsStore(@NonNull Context context) {
        prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    // ------------------------------------------------------------------ API key

    /** The key typed in the app, {@code ""} if none. */
    @NonNull
    public String getUserApiKey() {
        return ApiKeySource.clean(prefs.getString(KEY_USER_API_KEY, ""));
    }

    /** The user's key if set, else {@code BuildConfig.GEMINI_API_KEY}, else {@code ""}. */
    @NonNull
    public String getEffectiveApiKey() {
        return ApiKeySource.effectiveKey(getUserApiKey(), BuildConfig.GEMINI_API_KEY);
    }

    @NonNull
    public ApiKeySource getKeySource() {
        return ApiKeySource.of(getUserApiKey(), BuildConfig.GEMINI_API_KEY);
    }

    public boolean hasApiKey() {
        return getKeySource() != ApiKeySource.NONE;
    }

    /** Saves the key (spaces removed); an empty key clears it. */
    public void saveUserApiKey(@Nullable String key) {
        String clean = ApiKeySource.clean(key);
        if (clean.isEmpty()) {
            clearUserApiKey();
        } else {
            prefs.edit().putString(KEY_USER_API_KEY, clean).apply();
        }
    }

    public void clearUserApiKey() {
        prefs.edit().remove(KEY_USER_API_KEY).apply();
    }

    // ------------------------------------------------------------------ model

    /** The Gemini model typed in the app, {@code ""} if none (uses default). */
    @NonNull
    public String getUserModel() {
        String stored = prefs.getString(KEY_USER_MODEL, "");
        return stored == null ? "" : stored.trim();
    }

    /** The user's model if valid and non-empty, else {@link GeminiLayoutAdvisor#DEFAULT_MODEL}. */
    @NonNull
    public String getEffectiveModel() {
        return GeminiLayoutAdvisor.resolveModel(getUserModel());
    }

    /** Saves the custom Gemini model; blank input clears it back to default. */
    public void saveUserModel(@Nullable String model) {
        String trimmed = model == null ? "" : model.trim();
        if (trimmed.isEmpty()) {
            clearUserModel();
        } else {
            prefs.edit().putString(KEY_USER_MODEL, trimmed).apply();
        }
    }

    public void clearUserModel() {
        prefs.edit().remove(KEY_USER_MODEL).apply();
    }

    // ------------------------------------------------------------------ arrange options

    @NonNull
    public ArrangeOptions loadArrangeOptions() {
        if (!prefs.contains(KEY_W_CROSSINGS)) {
            return ArrangeOptions.defaults();
        }
        String presetName = prefs.getString(KEY_PRESET, "");
        PlacementPreset preset = null;
        if (presetName != null && !presetName.isEmpty()) {
            for (PlacementPreset p : PlacementPreset.values()) {
                if (p.name().equals(presetName)) {
                    preset = p;
                }
            }
        }
        ArrangeOptions d = ArrangeOptions.defaults();
        return new ArrangeOptions(preset,
                prefs.getFloat(KEY_W_CROSSINGS, (float) d.weightCrossings),
                prefs.getFloat(KEY_W_WIRE, (float) d.weightWireLength),
                prefs.getFloat(KEY_W_CLEARANCE, (float) d.weightClearance),
                prefs.getFloat(KEY_W_EDGE, (float) d.weightConnectorEdge),
                prefs.getFloat(KEY_W_AESTHETICS, (float) d.weightAesthetics),
                prefs.getBoolean(KEY_USE_AI, d.useAiAdvisor),
                prefs.getBoolean(KEY_PIN_ANCHORS, d.pinAiAnchors));
    }

    public void saveArrangeOptions(@NonNull ArrangeOptions options) {
        prefs.edit()
                .putString(KEY_PRESET, options.preset != null ? options.preset.name() : "")
                .putFloat(KEY_W_CROSSINGS, (float) options.weightCrossings)
                .putFloat(KEY_W_WIRE, (float) options.weightWireLength)
                .putFloat(KEY_W_CLEARANCE, (float) options.weightClearance)
                .putFloat(KEY_W_EDGE, (float) options.weightConnectorEdge)
                .putFloat(KEY_W_AESTHETICS, (float) options.weightAesthetics)
                .putBoolean(KEY_USE_AI, options.useAiAdvisor)
                .putBoolean(KEY_PIN_ANCHORS, options.pinAiAnchors)
                .apply();
    }
}
