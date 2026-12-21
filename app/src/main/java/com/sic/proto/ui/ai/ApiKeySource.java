package com.sic.proto.ui.ai;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Where the Gemini API key in use comes from (ADR-010): the key typed in the app settings wins
 * over the one built in from {@code local.properties}. Pure Java.
 */
public enum ApiKeySource {
    USER_PREFS,
    BUILD_CONFIG,
    NONE;

    @NonNull
    public static ApiKeySource of(@Nullable String userKey, @Nullable String buildKey) {
        if (!clean(userKey).isEmpty()) {
            return USER_PREFS;
        }
        return clean(buildKey).isEmpty() ? NONE : BUILD_CONFIG;
    }

    /** The key to use: the user's, else the build's, else {@code ""}. */
    @NonNull
    public static String effectiveKey(@Nullable String userKey, @Nullable String buildKey) {
        String user = clean(userKey);
        return !user.isEmpty() ? user : clean(buildKey);
    }

    /** A pasted key without spaces or line breaks around or inside it. */
    @NonNull
    public static String clean(@Nullable String key) {
        return key == null ? "" : key.replaceAll("\\s+", "");
    }
}
