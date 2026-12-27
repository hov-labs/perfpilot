package com.sic.proto.ui;

import android.os.Bundle;
import android.view.MenuItem;
import android.view.View;

import androidx.activity.EdgeToEdge;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.appbar.MaterialToolbar;
import com.sic.proto.R;
import com.sic.proto.domain.auth.AuthGate;
import com.sic.proto.ui.auth.AuthSession;
import com.sic.proto.ui.reminder.ReminderScheduler;

/**
 * Common base for all screens: account gate (ADR-012), edge-to-edge insets handling and the
 * shared toolbar.
 *
 * <p>Every layout must have a root view with id {@code root} and include {@code view_toolbar}.
 */
public abstract class BaseActivity extends AppCompatActivity {

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        if (AuthSession.screen() != requiredScreen()) {
            AuthSession.openScreen(this);
        }
    }

    /**
     * What the account must have reached to see this screen; otherwise {@link #onCreate} opens the
     * right screen and finishes this one, and subclasses must stop when {@link #isFinishing()}.
     * Checked on every screen, because a reminder opens Screen 8 directly.
     */
    @NonNull
    protected AuthGate.Screen requiredScreen() {
        return AuthGate.Screen.MAIN;
    }

    @Override
    protected void onResume() {
        super.onResume();
        ReminderScheduler.onAppActive(this);
    }

    @Override
    protected void onPostCreate(@Nullable Bundle savedInstanceState) {
        super.onPostCreate(savedInstanceState);
        View root = findViewById(R.id.root);
        if (root != null) {
            ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
                Insets bars = insets.getInsets(
                        WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.ime());
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return WindowInsetsCompat.CONSUMED;
            });
        }
    }

    /**
     * Installs the toolbar from {@code view_toolbar} as the action bar.
     *
     * @param title       toolbar title
     * @param showBackArrow whether to show the "Up" arrow that closes this screen
     */
    protected void setupToolbar(@NonNull CharSequence title, boolean showBackArrow) {
        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        ActionBar actionBar = getSupportActionBar();
        if (actionBar != null) {
            actionBar.setTitle(title);
            actionBar.setDisplayHomeAsUpEnabled(showBackArrow);
        }
    }

    protected void setToolbarSubtitle(@Nullable CharSequence subtitle) {
        ActionBar actionBar = getSupportActionBar();
        if (actionBar != null) {
            actionBar.setSubtitle(subtitle);
        }
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            getOnBackPressedDispatcher().onBackPressed();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }
}
