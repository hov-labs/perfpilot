package com.sic.proto.ui.ai;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.sic.proto.domain.ai.GeminiLayoutAdvisor;

/**
 * Why the layout advisor worked offline, grouped for a short message on the AI card
 * (from {@link com.sic.proto.domain.ai.LayoutPlan#fallbackReason}). Pure Java.
 */
public enum FallbackKind {
    /** Not a fallback: Gemini answered (or the offline analyzer was asked directly). */
    NONE,
    NO_KEY,
    CANCELLED,
    TIMEOUT,
    NO_NETWORK,
    /** HTTP 401 / 403: the key is wrong or not allowed. */
    KEY_REJECTED,
    /** HTTP 400: bad request, invalid key or unsupported region. */
    REQUEST_REJECTED,
    /** HTTP 429: quota or rate limit. */
    RATE_LIMITED,
    /** Any other HTTP status. */
    SERVER_ERROR,
    BAD_ANSWER,
    NO_RULES,
    UNKNOWN;

    @NonNull
    public static FallbackKind of(@Nullable String reason) {
        if (reason == null || reason.isEmpty()) {
            return NONE;
        }
        switch (reason) {
            case GeminiLayoutAdvisor.REASON_NO_API_KEY:
                return NO_KEY;
            case GeminiLayoutAdvisor.REASON_CANCELLED:
                return CANCELLED;
            case GeminiLayoutAdvisor.REASON_TIMEOUT:
                return TIMEOUT;
            case GeminiLayoutAdvisor.REASON_NETWORK_ERROR:
                return NO_NETWORK;
            case GeminiLayoutAdvisor.REASON_PARSE_ERROR:
                return BAD_ANSWER;
            case GeminiLayoutAdvisor.REASON_NO_VALID_RULES:
                return NO_RULES;
            default:
                break;
        }
        int code = httpCode(reason);
        if (code == 401 || code == 403) {
            return KEY_REJECTED;
        }
        if (code == 400) {
            return REQUEST_REJECTED;
        }
        if (code == 429) {
            return RATE_LIMITED;
        }
        return code > 0 ? SERVER_ERROR : UNKNOWN;
    }

    /** The status of an {@code HTTP_<code>} reason, {@code -1} otherwise. */
    public static int httpCode(@Nullable String reason) {
        if (reason == null || !reason.startsWith(GeminiLayoutAdvisor.REASON_HTTP_PREFIX)) {
            return -1;
        }
        try {
            int code = Integer.parseInt(
                    reason.substring(GeminiLayoutAdvisor.REASON_HTTP_PREFIX.length()));
            return code > 0 ? code : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
