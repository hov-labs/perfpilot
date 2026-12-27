package com.sic.proto.ui.reminder;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.app.TaskStackBuilder;
import androidx.core.content.ContextCompat;

import com.sic.proto.R;
import com.sic.proto.domain.reminder.Reminder;
import com.sic.proto.ui.MainActivity;
import com.sic.proto.ui.project.ProjectScreenActivity;
import com.sic.proto.ui.project.ProjectWorkspaceActivity;
import com.sic.proto.ui.project.StepAssemblyActivity;

/** Builds and shows the reminder notification in the language chosen in the app. */
final class ReminderNotifier {

    private static final String CHANNEL_ID = "reminders";
    /** One id: a new reminder replaces the previous one. */
    private static final int NOTIFICATION_ID = 1;
    private static final int REQUEST_ASSEMBLY = 2;
    private static final int REQUEST_TIP = 3;

    private ReminderNotifier() {
    }

    /** {@code true} when Android 13+ still needs the runtime permission. */
    static boolean needsPermission(@NonNull Context context) {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(context,
                Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED;
    }

    /** {@code false} without the permission or when the user blocked the app or the channel. */
    static boolean canNotify(@NonNull Context context) {
        NotificationManagerCompat manager = NotificationManagerCompat.from(context);
        if (needsPermission(context) || !manager.areNotificationsEnabled()) {
            return false;
        }
        NotificationChannel channel = manager.getNotificationChannel(CHANNEL_ID);
        return channel == null || channel.getImportance() != NotificationManager.IMPORTANCE_NONE;
    }

    static int tipCount(@NonNull Context context) {
        return context.getResources().getStringArray(R.array.reminder_tips).length;
    }

    /** Shows the reminder; does nothing when notifications are not allowed. */
    static void show(@NonNull Context appContext, @NonNull Reminder reminder) {
        // Below Android 13 a receiver would otherwise get the system language.
        Context context = ContextCompat.getContextForLanguage(appContext);
        Resources res = context.getResources();
        String title;
        String text;
        PendingIntent open;
        if (reminder.kind == Reminder.Kind.ASSEMBLY) {
            int total = reminder.totalSteps;
            if (reminder.doneSteps > 0) {
                title = res.getString(R.string.reminder_assembly_title, reminder.projectName);
                text = res.getQuantityString(R.plurals.reminder_assembly_text, total,
                        reminder.doneSteps, total);
            } else {
                title = res.getString(R.string.reminder_assembly_new_title, reminder.projectName);
                text = res.getQuantityString(R.plurals.reminder_assembly_new_text, total, total);
            }
            open = openAssembly(appContext, reminder.projectId);
        } else {
            title = res.getString(R.string.reminder_tip_title);
            text = res.getString(R.string.reminder_tip_text,
                    res.getStringArray(R.array.reminder_tips)[reminder.tipIndex]);
            open = openProjects(appContext);
        }

        NotificationManagerCompat manager = NotificationManagerCompat.from(appContext);
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                res.getString(R.string.reminder_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT);
        channel.setDescription(res.getString(R.string.reminder_channel_description));
        manager.createNotificationChannel(channel);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(appContext,
                Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        manager.notify(NOTIFICATION_ID, new NotificationCompat.Builder(appContext, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setColor(ContextCompat.getColor(appContext, R.color.green_primary))
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(text))
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setContentIntent(open)
                .setAutoCancel(true)
                .build());
    }

    /** Screen 8 of the project; "Back" leads to the project and then to "My projects". */
    @NonNull
    private static PendingIntent openAssembly(@NonNull Context context, long projectId) {
        PendingIntent intent = TaskStackBuilder.create(context)
                .addNextIntent(new Intent(context, MainActivity.class))
                .addNextIntent(ProjectScreenActivity.intentFor(context,
                        ProjectWorkspaceActivity.class, projectId))
                .addNextIntent(ProjectScreenActivity.intentFor(context,
                        StepAssemblyActivity.class, projectId))
                .getPendingIntent(REQUEST_ASSEMBLY,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return intent != null ? intent : openProjects(context);
    }

    /** Screen 1. */
    @NonNull
    private static PendingIntent openProjects(@NonNull Context context) {
        Intent intent = new Intent(context, MainActivity.class).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                        | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(context, REQUEST_TIP, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
}
