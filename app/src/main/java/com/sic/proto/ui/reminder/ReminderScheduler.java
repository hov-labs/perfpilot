package com.sic.proto.ui.reminder;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;

import androidx.annotation.NonNull;

import com.sic.proto.domain.reminder.ReminderPlanner;

/**
 * Plans the inactivity check with an inexact {@link AlarmManager} alarm (no exact-alarm
 * permission). Every visit to the app moves the alarm 3 days ahead, so an active user is never
 * disturbed.
 */
public final class ReminderScheduler {

    private static final int REQUEST_CHECK = 1;

    private ReminderScheduler() {
    }

    /** The app is on the screen: remembers the time and moves the check 3 days ahead. */
    public static void onAppActive(@NonNull Context context) {
        new ReminderStore(context).setLastActiveMs(System.currentTimeMillis());
        scheduleIfEnabled(context);
    }

    static void setEnabled(@NonNull Context context, boolean enabled) {
        new ReminderStore(context).setEnabled(enabled);
        if (enabled) {
            scheduleIfEnabled(context);
        } else {
            AlarmManager alarms = context.getSystemService(AlarmManager.class);
            if (alarms != null) {
                alarms.cancel(checkIntent(context));
            }
        }
    }

    /** Plans the next check; replaces the one planned before. Does nothing when switched off. */
    static void scheduleIfEnabled(@NonNull Context context) {
        ReminderStore store = new ReminderStore(context);
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        if (!store.isEnabled() || alarms == null) {
            return;
        }
        long at = ReminderPlanner.nextCheckAt(System.currentTimeMillis(),
                store.getLastActiveMs(), store.getLastReminderMs());
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, checkIntent(context));
    }

    @NonNull
    private static PendingIntent checkIntent(@NonNull Context context) {
        Intent intent = new Intent(context, ReminderReceiver.class)
                .setAction(ReminderReceiver.ACTION_CHECK);
        return PendingIntent.getBroadcast(context, REQUEST_CHECK, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
}
