package com.sic.proto.ui.reminder;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import androidx.annotation.NonNull;

import com.sic.proto.data.db.AppDatabase;
import com.sic.proto.data.repository.ProtoRepository;
import com.sic.proto.domain.reminder.Reminder;
import com.sic.proto.domain.reminder.ReminderPlanner;

/**
 * Shows the reminder: after 3 days without the app ({@link #ACTION_CHECK}, from the alarm) or at
 * once ({@link #ACTION_TEST}, "Send test"). The database is read on a background thread.
 */
public final class ReminderReceiver extends BroadcastReceiver {

    static final String ACTION_CHECK = "com.sic.proto.action.REMINDER_CHECK";
    static final String ACTION_TEST = "com.sic.proto.action.REMINDER_TEST";

    private static final String TAG = "ReminderReceiver";

    /** Sends a real reminder about the current account's projects right now. */
    static void sendTest(@NonNull Context context) {
        context.sendBroadcast(new Intent(context, ReminderReceiver.class).setAction(ACTION_TEST));
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        boolean test = ACTION_TEST.equals(intent.getAction());
        if (!test && !ACTION_CHECK.equals(intent.getAction())) {
            return;
        }
        Context app = context.getApplicationContext();
        PendingResult pending = goAsync();
        AppDatabase.DATABASE_EXECUTOR.execute(() -> {
            try {
                if (test) {
                    remind(app);
                } else {
                    check(app);
                }
            } catch (RuntimeException e) {
                Log.e(TAG, "Reminder failed", e);
            } finally {
                pending.finish();
            }
        });
    }

    private static void check(@NonNull Context app) {
        ReminderStore store = new ReminderStore(app);
        if (!store.isEnabled()) {
            return;
        }
        try {
            long now = System.currentTimeMillis();
            if (ReminderPlanner.isInactive(now, store.getLastActiveMs())) {
                store.setLastReminderMs(now);
                remind(app);
            }
        } finally {
            ReminderScheduler.scheduleIfEnabled(app);
        }
    }

    private static void remind(@NonNull Context app) {
        if (!ReminderNotifier.canNotify(app)) {
            return;
        }
        ReminderStore store = new ReminderStore(app);
        ProtoRepository projects = new ProtoRepository(app);
        Reminder reminder = ReminderPlanner.plan(projects.getAllProjectsSync(),
                projects::getProjectWithDetailsSync, store.getLastTipIndex(),
                ReminderNotifier.tipCount(app));
        ReminderNotifier.show(app, reminder);
        if (reminder.kind == Reminder.Kind.TIP) {
            store.setLastTipIndex(reminder.tipIndex);
        }
    }
}
