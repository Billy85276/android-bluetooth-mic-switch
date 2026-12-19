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
import android.media.AudioDeviceInfo;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.ImageView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;

public final class SettingsActivity extends RouteActivity {
    private static final int REQUEST_NOTIFICATIONS = 2;
    private static final int[] MINUTES = {1, 5, 10, 15, 30, 60, 0};
    private RoutingSettings settings;
    private RouteState state;

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        settings = new RoutingSettings(this);
        setContentView(R.layout.settings);
        applyInsets(findViewById(R.id.root));
        findViewById(R.id.back).setOnClickListener(view -> finish());
        row(R.id.shortcut, R.drawable.ic_shortcut, R.string.shortcut_title, view -> Shortcuts.pin(this));
        row(R.id.tile, R.drawable.ic_tile, R.string.tile_title, view -> addTile());
        row(R.id.notification, R.drawable.ic_bell, R.string.notification_title, view -> toggleNotification());
        row(R.id.automatic, R.drawable.ic_auto, R.string.automatic_title, view -> toggleAutomatic());
        row(R.id.duration, R.drawable.ic_timer, R.string.duration_title, view -> chooseDuration());
        row(R.id.preferred, R.drawable.ic_headset, R.string.preferred_title, view -> chooseHeadset());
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
        state = current;
        detail(R.id.shortcut, getString(Shortcuts.pinned(this) ? R.string.shortcut_added : R.string.shortcut_detail));
        detail(R.id.tile, getString(R.string.tile_detail));
        detail(R.id.notification, getString(R.string.notification_detail));
        toggle(R.id.notification, notificationsVisible());
        detail(R.id.automatic, getString(R.string.automatic_detail));
        toggle(R.id.automatic, settings.automatic());
        detail(R.id.duration, RoutingSettings.durationLabel(this, settings.minutes()));
        detail(R.id.preferred, settings.headsetKey().isEmpty()
                ? getString(R.string.preferred_any) : settings.headsetName());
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

    private void toggleAutomatic() {
        boolean on = !settings.automatic();
        settings.automatic(on);
        if (service == null) return;
        if (!on) service.disarm();
        else if (state != null && state.phase != RoutePhase.PERMISSION && !service.paused()) {
            startRouting(new Intent(this, RoutingService.class).setAction(RoutingService.ARM));
        }
        update();
    }

    private void chooseDuration() {
        String[] labels = new String[MINUTES.length];
        int selected = 1;
        for (int i = 0; i < MINUTES.length; i++) {
            labels[i] = RoutingSettings.durationLabel(this, MINUTES[i]);
            if (MINUTES[i] == settings.minutes()) selected = i;
        }
        new AlertDialog.Builder(this).setTitle(R.string.duration_title)
                .setSingleChoiceItems(labels, selected, (dialog, which) -> {
                    settings.minutes(MINUTES[which]);
                    dialog.dismiss();
                    Toast.makeText(this, R.string.next_time, Toast.LENGTH_SHORT).show();
                    update();
                }).setNegativeButton(R.string.close, null).show();
    }

    private void chooseHeadset() {
        List<AudioDeviceInfo> choices = new ArrayList<>();
        List<String> names = new ArrayList<>();
        choices.add(null);
        names.add(getString(R.string.preferred_any));
        int selected = settings.headsetKey().isEmpty() ? 0 : -1;
        if (state != null) for (AudioDeviceInfo device : state.headsets) {
            if (settings.headsetKey().equals(RoutingSettings.key(device))) selected = choices.size();
            choices.add(device);
            names.add(settings.advanced() ? RoutingService.name(device) + "\n" + RoutingService.profile(device)
                    : RoutingService.name(device));
        }
        new AlertDialog.Builder(this).setTitle(R.string.preferred_title)
                .setSingleChoiceItems(names.toArray(new String[0]), selected, (dialog, which) -> {
                    settings.headset(choices.get(which));
                    dialog.dismiss();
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
