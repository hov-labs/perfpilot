package com.sic.proto.ui.reminder;

import android.Manifest;
import android.view.View;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.sic.proto.R;

/**
 * "Notifications": the on / off switch of the reminders and "Send test". Both ask for the
 * notification permission first when Android 13+ needs it. Create it in {@code onCreate}.
 */
public final class NotificationSettingsDialog {

    @NonNull
    private final AppCompatActivity activity;
    @NonNull
    private final ActivityResultLauncher<String> permissionLauncher;
    @Nullable
    private MaterialSwitch toggle;
    /** What to do once notifications are allowed. */
    @Nullable
    private Runnable pendingAction;

    public NotificationSettingsDialog(@NonNull AppCompatActivity activity) {
        this.activity = activity;
        permissionLauncher = activity.registerForActivityResult(
                new ActivityResultContracts.RequestPermission(), granted -> runPending());
    }

    public void show() {
        View view = View.inflate(activity, R.layout.dialog_notifications, null);
        toggle = view.findViewById(R.id.notifications_switch);
        // Off as well when the user has blocked notifications in the phone settings.
        toggle.setChecked(new ReminderStore(activity).isEnabled()
                && ReminderNotifier.canNotify(activity));
        toggle.setOnCheckedChangeListener((button, checked) -> {
            if (checked) {
                whenAllowed(() -> ReminderScheduler.setEnabled(activity, true));
            } else {
                ReminderScheduler.setEnabled(activity, false);
            }
        });
        view.findViewById(R.id.notifications_test).setOnClickListener(v -> whenAllowed(() -> {
            ReminderReceiver.sendTest(activity);
            toast(R.string.notifications_test_sent);
        }));
        new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.notifications_title)
                .setView(view)
                .setPositiveButton(R.string.action_close, null)
                .setOnDismissListener(d -> toggle = null)
                .show();
    }

    private void whenAllowed(@NonNull Runnable action) {
        pendingAction = action;
        if (ReminderNotifier.needsPermission(activity)) {
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS);
        } else {
            runPending();
        }
    }

    private void runPending() {
        Runnable action = pendingAction;
        pendingAction = null;
        if (ReminderNotifier.canNotify(activity)) {
            if (action != null) {
                action.run();
            }
            return;
        }
        if (toggle != null) {
            toggle.setChecked(false);
        }
        toast(R.string.notifications_blocked);
    }

    private void toast(@StringRes int message) {
        Toast.makeText(activity, message, Toast.LENGTH_LONG).show();
    }
}
