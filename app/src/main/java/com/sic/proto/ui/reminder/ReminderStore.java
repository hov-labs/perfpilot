package com.sic.proto.ui.reminder;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;

/** Reminder settings and state in the private {@code perfpilot_reminder_prefs} file. */
final class ReminderStore {

    private static final String PREFS_NAME = "perfpilot_reminder_prefs";

    private static final String KEY_ENABLED = "enabled";
    private static final String KEY_LAST_ACTIVE = "lastActiveTimestampMs";
    private static final String KEY_LAST_REMINDER = "lastReminderTimestampMs";
    private static final String KEY_LAST_TIP = "lastTipIndex";

    @NonNull
    private final SharedPreferences prefs;

    ReminderStore(@NonNull Context context) {
        prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    /** Off until the user switches reminders on. */
    boolean isEnabled() {
        return prefs.getBoolean(KEY_ENABLED, false);
    }

    void setEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply();
    }

    /** When the app was last on the screen, {@code 0} if unknown. */
    long getLastActiveMs() {
        return prefs.getLong(KEY_LAST_ACTIVE, 0L);
    }

    void setLastActiveMs(long timeMs) {
        prefs.edit().putLong(KEY_LAST_ACTIVE, timeMs).apply();
    }

    /** When the last scheduled reminder was shown, {@code 0} if never. */
    long getLastReminderMs() {
        return prefs.getLong(KEY_LAST_REMINDER, 0L);
    }

    void setLastReminderMs(long timeMs) {
        prefs.edit().putLong(KEY_LAST_REMINDER, timeMs).apply();
    }

    /** Index of the last shown tip, {@code -1} if none. */
    int getLastTipIndex() {
        return prefs.getInt(KEY_LAST_TIP, -1);
    }

    void setLastTipIndex(int index) {
        prefs.edit().putInt(KEY_LAST_TIP, index).apply();
    }
}
