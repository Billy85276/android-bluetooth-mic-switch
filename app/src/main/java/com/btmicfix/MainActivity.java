package com.btmicfix;

// Modified in 藍牙麥克風切換 1.1.0 from Bluetooth Mic Router 1.0.0. See NOTICE.
// Modified from BTMicFix: public-API routing UI; no external routing extras are accepted.
import android.Manifest;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioDeviceInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.service.quicksettings.TileService;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.HashSet;
import java.util.Set;

public final class MainActivity extends RouteActivity {
    private RoutingSettings settings;
    private RouteState state;
    private String drawnDevices;
    private boolean automaticStartupAttempted;

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        settings = new RoutingSettings(this);
        setContentView(R.layout.main);
        applyInsets(findViewById(R.id.root));
        findViewById(R.id.hero).setOnClickListener(view -> { if (state != null) act(state); });
        findViewById(R.id.end).setOnClickListener(view -> { if (service != null) service.stopRouting(); });
        findViewById(R.id.dictate).setOnClickListener(view ->
                startActivity(new Intent(this, DictationActivity.class)));
        findViewById(R.id.settings).setOnClickListener(view ->
                startActivity(new Intent(this, SettingsActivity.class)));
        findViewById(R.id.advanced).setOnClickListener(view -> {
            settings.advanced(!settings.advanced());
            drawnDevices = null;
            update();
        });
        findViewById(R.id.reapply).setOnClickListener(view -> enable(null));
        findViewById(R.id.extend).setOnClickListener(view -> startService(
                new Intent(this, RoutingService.class).setAction(RoutingService.EXTEND)));
        findViewById(R.id.source).setOnClickListener(view ->
                open(new Intent(Intent.ACTION_VIEW, Uri.parse(getString(R.string.source_url)))));
        findViewById(R.id.license).setOnClickListener(view -> showLicense());
        findViewById(R.id.update_button).setOnClickListener(view -> startUpdate());
        TextView version = findViewById(R.id.version);
        version.setText(getString(R.string.version, BuildConfig.VERSION_NAME));
        version.setOnClickListener(view -> checkForUpdate());
        version.setOnLongClickListener(view -> {
            openDownload();
            return true;
        });
        Updates.schedule(this);
        Updates.clearNotice(this);
        if (Updates.justUpdated(this)) {
            Toast.makeText(this, getString(R.string.update_done, BuildConfig.VERSION_NAME), Toast.LENGTH_LONG).show();
        }
        Shortcuts.publish(this);
        // Only the system's fixed tile-preferences action opens settings; no routing input is accepted.
        if (savedInstanceState == null && TileService.ACTION_QS_TILE_PREFERENCES.equals(getIntent().getAction())) {
            startActivity(new Intent(this, SettingsActivity.class));
        }
    }

    @Override protected void onStart() {
        automaticStartupAttempted = false;
        super.onStart();
    }

    @Override void onServiceReady() {
        if (automaticStartupAttempted
                || checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) return;
        automaticStartupAttempted = true;
        if (Build.VERSION.SDK_INT >= 33 && !settings.askedNotifications()) {
            // Updates from older versions already have Nearby devices; offer the notification controls once.
            settings.askedNotifications(true);
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 2);
            }
        }
        // A pause made by the user survives reopening the app.
        if (settings.automatic() && !service.enabled() && !service.paused()) {
            startRouting(new Intent(this, RoutingService.class).setAction(RoutingService.ARM));
        }
    }

    @Override void render(RouteState current) {
        state = current;
        ImageButton hero = findViewById(R.id.hero);
        hero.setBackgroundTintList(tint(current.color()));
        hero.setImageResource(current.icon());
        hero.setContentDescription(getString(current.actionLabel()));
        setText(findViewById(R.id.hero_title), current.title(this));
        setText(findViewById(R.id.hero_detail), current.detail(this));
        findViewById(R.id.end).setVisibility(service.enabled() || service.paused() ? View.VISIBLE : View.INVISIBLE);

        View bluetooth = findViewById(R.id.bluetooth);
        fill(bluetooth, R.drawable.ic_bluetooth, getString(R.string.bluetooth), null,
                getString(current.bluetoothOn ? R.string.on : R.string.off_tap),
                current.bluetoothOn ? R.color.card_high : R.color.state_warn);
        bluetooth.setOnClickListener(view -> open(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)));
        drawDevices(current);
        drawUpdate();

        boolean advanced = settings.advanced();
        ((ImageButton) findViewById(R.id.advanced)).setImageTintList(tint(advanced ? R.color.accent : R.color.text));
        findViewById(R.id.advanced_panel).setVisibility(advanced ? View.VISIBLE : View.GONE);
        if (advanced) {
            setText(findViewById(R.id.diagnostics), service.diagnostics());
            findViewById(R.id.reapply).setVisibility(service.hasRequest() ? View.VISIBLE : View.GONE);
            findViewById(R.id.extend).setVisibility(service.timed() ? View.VISIBLE : View.GONE);
        }
    }

    private void drawUpdate() {
        Updates.Offer offer = Updates.available(this);
        findViewById(R.id.update).setVisibility(offer == null ? View.GONE : View.VISIBLE);
        if (offer == null) return;
        Updates.Phase phase = Updates.phase();
        setText(findViewById(R.id.update_title), getString(R.string.update_found, offer.name));
        setText(findViewById(R.id.update_detail), phase == Updates.Phase.FAILED ? Updates.problem()
                : phase == Updates.Phase.INSTALLING ? getString(R.string.update_confirm) : offer.notes);
        TextView button = findViewById(R.id.update_button);
        button.setEnabled(phase != Updates.Phase.DOWNLOADING);
        setText(button, phase == Updates.Phase.DOWNLOADING
                ? getString(R.string.update_progress, Updates.percent())
                : getString(phase == Updates.Phase.FAILED ? R.string.update_retry : R.string.update_now));
    }

    private void drawDevices(RouteState current) {
        StringBuilder signature = new StringBuilder(current.phase.name());
        for (AudioDeviceInfo device : current.headsets) signature.append('|').append(device.getId());
        if (service.hasRequest()) signature.append('>').append(service.requestedId());
        if (signature.toString().equals(drawnDevices)) return;
        drawnDevices = signature.toString();
        ViewGroup list = findViewById(R.id.devices);
        list.removeAllViews();
        Set<String> shown = new HashSet<>();
        for (AudioDeviceInfo device : current.headsets) {
            boolean selected = service.hasRequest() && service.requestedId() == device.getId();
            // One headset can offer two Bluetooth profiles; list both only in advanced mode.
            if (!settings.advanced() && shown.contains(RoutingService.name(device))) continue;
            shown.add(RoutingService.name(device));
            if (!settings.advanced() && service.hasRequest()
                    && RoutingService.name(device).equals(service.headsetName())) selected = true;
            boolean active = selected && current.phase == RoutePhase.ACTIVE;
            boolean paused = current.phase == RoutePhase.PAUSED && RoutingService.name(device).equals(current.name);
            View row = LayoutInflater.from(this).inflate(R.layout.row, list, false);
            fill(row, R.drawable.ic_headset, RoutingService.name(device),
                    settings.advanced() ? RoutingService.profile(device) : getString(R.string.connected),
                    getString(active ? R.string.in_use : paused ? R.string.paused : R.string.tap_to_switch),
                    active ? R.color.state_active : paused ? R.color.state_warn : R.color.state_idle);
            row.setOnClickListener(view -> {
                if (active && service != null) service.pause();
                else enable(device);
            });
            list.addView(row);
        }
        if (shown.isEmpty() && current.bluetoothOn && current.phase != RoutePhase.PERMISSION) {
            View row = LayoutInflater.from(this).inflate(R.layout.row, list, false);
            fill(row, R.drawable.ic_headset, getString(R.string.headset), null,
                    getString(R.string.not_connected), R.color.state_idle);
            row.setOnClickListener(view -> open(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)));
            list.addView(row);
        }
    }

    private void fill(View row, int icon, String title, String detail, String pill, int color) {
        ImageView image = row.findViewById(R.id.row_icon);
        image.setImageResource(icon);
        image.setImageTintList(tint(R.color.text));
        setText(row.findViewById(R.id.row_title), title);
        TextView text = row.findViewById(R.id.row_detail);
        text.setVisibility(detail == null ? View.GONE : View.VISIBLE);
        if (detail != null) setText(text, detail);
        TextView badge = row.findViewById(R.id.row_pill);
        badge.setVisibility(View.VISIBLE);
        setText(badge, pill);
        badge.setBackgroundTintList(tint(color));
    }

    private void showLicense() {
        String license;
        try (java.io.InputStream file = getAssets().open("LICENSE")) {
            java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int count;
            while ((count = file.read(buffer)) != -1) bytes.write(buffer, 0, count);
            license = bytes.toString(java.nio.charset.StandardCharsets.UTF_8.name());
        } catch (java.io.IOException failure) {
            license = "Apache License 2.0";
        }
        TextView text = new TextView(this);
        text.setText(getString(R.string.about_text, BuildConfig.VERSION_NAME, license));
        text.setTextIsSelectable(true);
        int padding = (int) (20 * getResources().getDisplayMetrics().density);
        text.setPadding(padding, padding, padding, padding);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(text);
        new AlertDialog.Builder(this).setTitle(R.string.license)
                .setView(scroll).setPositiveButton(R.string.close, null).show();
    }
}
