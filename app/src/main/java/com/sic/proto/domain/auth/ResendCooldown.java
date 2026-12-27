package com.sic.proto.domain.auth;

/** Pause between two verification emails, so that Firebase does not block the sender. Pure Java. */
public final class ResendCooldown {

    public static final int COOLDOWN_SECONDS = 60;

    private ResendCooldown() {
    }

    /**
     * Seconds until the next email may be sent, {@code 0} when it may be sent now.
     *
     * @param nowMs  time of a clock that never goes back
     * @param sentMs time of the last email on the same clock, negative if there was none
     */
    public static int secondsLeft(long nowMs, long sentMs) {
        if (sentMs < 0) {
            return 0;
        }
        long leftMs = COOLDOWN_SECONDS * 1000L - (nowMs - sentMs);
        return (int) Math.max(0, Math.min(COOLDOWN_SECONDS, (leftMs + 999) / 1000));
    }
}
