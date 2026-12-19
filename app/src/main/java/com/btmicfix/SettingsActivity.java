package com.btmicfix;

import android.Manifest;
import android.app.AlertDialog;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.StatusBarManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.SpannableString;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.view.View;
import android.widget.ImageView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

public final class SettingsActivity extends RouteActivity {
    private static final int REQUEST_NOTIFICATIONS = 2;
    private RoutingSettings settings;

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        settings = new RoutingSettings(this);
        setContentView(R.layout.settings);
        applyInsets(findViewById(R.id.root));
        findViewById(R.id.back).setOnClickListener(view -> finish());
        row(R.id.shortcut, R.drawable.ic_shortcut, R.string.shortcut_title, view -> Shortcuts.pin(this));
        row(R.id.tile, R.drawable.ic_tile, R.string.tile_title, view -> addTile());
        row(R.id.notification, R.drawable.ic_bell, R.string.notification_title, view -> toggleNotification());
        row(R.id.connect_mode, R.drawable.ic_headset, R.string.connect_mode_title, view -> chooseConnectMode());
        row(R.id.app_icon, R.drawable.ic_mic, R.string.app_icon_title, view -> {
            Shortcuts.enableIcon(this, !Shortcuts.enableIconShown(this));
            update();
        });
        row(R.id.update_auto, R.drawable.ic_auto, R.string.update_auto_title, view -> {
            Updates.automatic(this, !Updates.automatic(this));
            update();
        });
        row(R.id.update_check, R.drawable.ic_refresh, R.string.update_check_title, view -> {
            if (Updates.available(this) == null) checkForUpdate();
            else startUpdate();
        });
        row(R.id.update_browser, R.drawable.ic_download, R.string.update_browser_title, view -> openDownload());
        row(R.id.privacy, R.drawable.ic_shield, R.string.privacy_title, null);
    }

    private void row(int id, int icon, int title, View.OnClickListener action) {
        View row = findViewById(id);
        ImageView image = row.findViewById(R.id.row_icon);
        image.setImageResource(icon);
        image.setImageTintList(tint(R.color.accent));
        ((TextView) row.findViewById(R.id.row_title)).setText(title);
        if (action != null) row.setOnClickListener(action);
    }

    private void detail(int id, String text) {
        setText(findViewById(id).findViewById(R.id.row_detail), text);
    }

    private void toggle(int id, boolean on) {
        Switch view = findViewById(id).findViewById(R.id.row_switch);
        view.setVisibility(View.VISIBLE);
        view.setChecked(on);
        findViewById(id).setStateDescription(getString(on ? R.string.on : R.string.off));
    }

    @Override void render(RouteState current) {
        detail(R.id.shortcut, getString(Shortcuts.pinned(this) ? R.string.shortcut_added : R.string.shortcut_detail));
        detail(R.id.tile, getString(R.string.tile_detail));
        detail(R.id.notification, getString(R.string.notification_detail));
        toggle(R.id.notification, notificationsVisible());
        detail(R.id.connect_mode, getString(settings.standby() ? R.string.connect_standby : R.string.connect_now));
        detail(R.id.app_icon, getString(R.string.app_icon_detail));
        toggle(R.id.app_icon, Shortcuts.enableIconShown(this));
        detail(R.id.update_auto, getString(R.string.update_auto_detail));
        toggle(R.id.update_auto, Updates.automatic(this));
        detail(R.id.update_check, updateDetail());
        detail(R.id.update_browser, getString(R.string.update_browser_detail));
        detail(R.id.privacy, getString(R.string.privacy_detail));
    }

    private String updateDetail() {
        Updates.Offer offer = Updates.available(this);
        if (offer == null) return getString(R.string.update_current, BuildConfig.VERSION_NAME);
        switch (Updates.phase()) {
            case DOWNLOADING: return getString(R.string.update_progress, Updates.percent());
            case INSTALLING: return getString(R.string.update_confirm);
            case FAILED: return Updates.problem();
            default: return getString(R.string.update_tap, offer.name);
        }
    }

    private boolean notificationsVisible() {
        NotificationManager manager = getSystemService(NotificationManager.class);
        NotificationChannel channel = manager.getNotificationChannel(RoutingService.CHANNEL);
        return manager.areNotificationsEnabled()
                && (channel == null || channel.getImportance() != NotificationManager.IMPORTANCE_NONE);
    }

    /** Android lets only the user hide or show notifications, so this opens the matching system switch. */
    private void toggleNotification() {
        if (Build.VERSION.SDK_INT >= 33 && !settings.notificationsDenied()
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQUEST_NOTIFICATIONS);
            return;
        }
        open(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] names, int[] grants) {
        super.onRequestPermissionsResult(requestCode, names, grants);
        if (requestCode != REQUEST_NOTIFICATIONS || grants.length == 0) return;
        boolean denied = grants[0] != PackageManager.PERMISSION_GRANTED;
        settings.notificationsDenied(denied);
        if (!denied && service != null) service.publish();
    }

    private CharSequence choice(int title, int detail) {
        SpannableString text = new SpannableString("\n" + getString(title) + "\n" + getString(detail) + "\n");
        int from = getString(title).length() + 2;
        text.setSpan(new RelativeSizeSpan(0.4f), 0, 1, 0);
        text.setSpan(new RelativeSizeSpan(0.82f), from, text.length(), 0);
        text.setSpan(new ForegroundColorSpan(getColor(R.color.text_dim)), from, text.length(), 0);
        return text;
    }

    private void chooseConnectMode() {
        CharSequence[] labels = {choice(R.string.connect_now, R.string.connect_now_detail),
                choice(R.string.connect_standby, R.string.connect_standby_detail)};
        new AlertDialog.Builder(this).setTitle(R.string.connect_mode_title)
                .setSingleChoiceItems(labels, settings.standby() ? 1 : 0, (dialog, which) -> {
                    settings.standby(which == 1);
                    dialog.dismiss();
                    Toast.makeText(this, R.string.next_time, Toast.LENGTH_SHORT).show();
                    update();
                }).setNegativeButton(R.string.close, null).show();
    }

    private void addTile() {
        if (Build.VERSION.SDK_INT < 33) {
            Toast.makeText(this, R.string.tile_manual, Toast.LENGTH_LONG).show();
            return;
        }
        getSystemService(StatusBarManager.class).requestAddTileService(
                new ComponentName(this, RoutingTileService.class), getString(R.string.tile_name),
                Icon.createWithResource(this, R.drawable.ic_headset_tile), getMainExecutor(), result ->
                        Toast.makeText(this, result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED
                                || result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED
                                ? R.string.tile_added : R.string.tile_manual, Toast.LENGTH_LONG).show());
    }
}
