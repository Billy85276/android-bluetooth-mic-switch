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
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class MainActivity extends RouteActivity {
    private RoutingSettings settings;
    private RouteState state;
    private String drawnDevices;

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        settings = new RoutingSettings(this);
        setContentView(R.layout.main);
        applyInsets(findViewById(R.id.root));
        findViewById(R.id.hero).setOnClickListener(view -> { if (state != null) act(state); });
        findViewById(R.id.end).setOnClickListener(view -> { if (service != null) service.stopRouting(); });
        findViewById(R.id.pause).setOnClickListener(view -> { if (service != null) service.pause(); });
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
        findViewById(R.id.on_connect).setOnClickListener(view -> {
            if (state == null || state.name.isEmpty()) return;
            settings.onConnect(state.name, !settings.onConnect(state.name));
            update();
        });
        findViewById(R.id.smart).setOnClickListener(view -> {
            settings.smart(!settings.smart());
            if (service != null) service.modeChanged();
            update();
        });
        findViewById(R.id.bluetooth).setOnClickListener(view -> open(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)));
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

    @Override void onServiceReady() {
        // Opening the app only shows the state. Nothing is switched until the user asks for it.
        if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) return;
        if (Build.VERSION.SDK_INT >= 33 && !settings.askedNotifications()) {
            // Updates from older versions already have Nearby devices; offer the notification controls once.
            settings.askedNotifications(true);
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 2);
            }
        }
    }

    @Override void render(RouteState current) {
        state = current;
        ImageButton hero = findViewById(R.id.hero);
        hero.setBackgroundTintList(tint(current.color()));
        hero.setImageResource(current.icon());
        hero.setContentDescription(getString(current.actionLabel()));
        TextView badge = findViewById(R.id.badge);
        setText(badge, getString(current.badge()));
        badge.setBackgroundTintList(tint(current.color()));
        setText(findViewById(R.id.hero_detail), current.detail(this));
        // While in use the big button pauses; in standby it gets the microphone ready, so pausing needs its own.
        findViewById(R.id.pause).setVisibility(current.phase == RoutePhase.STANDBY ? View.VISIBLE : View.GONE);
        findViewById(R.id.end).setVisibility(service.enabled() || service.paused() ? View.VISIBLE : View.INVISIBLE);

        ImageButton bluetooth = findViewById(R.id.bluetooth);
        bluetooth.setImageTintList(tint(current.bluetoothOn ? R.color.bluetooth_on : R.color.state_warn));
        bluetooth.setContentDescription(getString(current.bluetoothOn ? R.string.bluetooth_on : R.string.bluetooth_off));
        drawDevices(current);
        drawSwitches(current);
        drawUpdate();

        boolean advanced = settings.advanced();
        ((ImageButton) findViewById(R.id.advanced)).setImageTintList(tint(advanced ? R.color.accent : R.color.text));
        findViewById(R.id.advanced_panel).setVisibility(advanced ? View.VISIBLE : View.GONE);
        if (advanced) {
            setText(findViewById(R.id.diagnostics), service.diagnostics());
            findViewById(R.id.reapply).setVisibility(service.hasRequest() ? View.VISIBLE : View.GONE);
        }
    }

    private void drawSwitches(RouteState current) {
        boolean known = !current.name.isEmpty();
        drawSwitch(R.id.smart, R.drawable.ic_music, R.string.smart,
                getString(settings.smart() ? R.string.smart_on : R.string.smart_off), settings.smart(), true);
        drawSwitch(R.id.on_connect, R.drawable.ic_auto, R.string.on_connect, known
                ? getString(R.string.on_connect_detail, current.name) : getString(R.string.on_connect_unknown),
                settings.onConnect(current.name), known);
    }

    private void drawSwitch(int id, int icon, int title, String detail, boolean on, boolean available) {
        View row = findViewById(id);
        ImageView image = row.findViewById(R.id.row_icon);
        image.setImageResource(icon);
        image.setImageTintList(tint(R.color.text));
        setText(row.findViewById(R.id.row_title), getString(title));
        setText(row.findViewById(R.id.row_detail), detail);
        Switch toggle = row.findViewById(R.id.row_switch);
        toggle.setVisibility(View.VISIBLE);
        toggle.setEnabled(available);
        toggle.setChecked(on);
        row.setStateDescription(getString(on ? R.string.on : R.string.off));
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

    /** This list only chooses a headset. Starting, pausing and ending belong to the big button. */
    private void drawDevices(RouteState current) {
        List<String> others = service.otherHeadsets(current.headsets);
        StringBuilder signature = new StringBuilder(current.phase.name()).append(current.name).append(others);
        for (AudioDeviceInfo device : current.headsets) signature.append('|').append(device.getId());
        if (service.hasRequest()) signature.append('>').append(service.requestedId());
        if (signature.toString().equals(drawnDevices)) return;
        drawnDevices = signature.toString();
        ViewGroup list = findViewById(R.id.devices);
        list.removeAllViews();
        Set<String> shown = new HashSet<>();
        for (AudioDeviceInfo device : current.headsets) {
            String name = RoutingService.name(device);
            // One headset can offer two Bluetooth profiles; list both only in advanced mode.
            if (!settings.advanced() && shown.contains(name)) continue;
            shown.add(name);
            boolean selected = settings.advanced() && service.hasRequest()
                    ? service.requestedId() == device.getId() : name.equals(current.name);
            View row = addRow(list, name, settings.advanced() ? RoutingService.profile(device)
                    : getString(R.string.connected), selected ? R.string.selected : R.string.choose,
                    !selected ? R.color.state_idle
                    : current.phase == RoutePhase.ACTIVE ? R.color.state_active : R.color.card_high);
            if (selected) continue;
            row.setOnClickListener(view -> {
                settings.lastUsed(device);
                // Moves a running route to the new headset; otherwise only remembers the choice.
                if (service != null && service.hasRequest()) enable(device);
                drawnDevices = null;
                update();
            });
        }
        for (String name : others) {
            shown.add(name);
            addRow(list, name, getString(R.string.other_headset), R.string.choose, R.color.state_idle)
                    .setOnClickListener(view -> {
                        Toast.makeText(this, getString(R.string.other_headset_help, name), Toast.LENGTH_LONG).show();
                        open(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
                    });
        }
        if (shown.isEmpty() && current.bluetoothOn && current.phase != RoutePhase.PERMISSION) {
            addRow(list, getString(R.string.headset), null, R.string.not_connected, R.color.state_idle)
                    .setOnClickListener(view -> open(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)));
        }
    }

    private View addRow(ViewGroup list, String title, String detail, int pill, int color) {
        View row = LayoutInflater.from(this).inflate(R.layout.row, list, false);
        fill(row, R.drawable.ic_headset, title, detail, getString(pill), color);
        list.addView(row);
        return row;
    }

    private void fill(View row, int icon, String title, String detail, String pill, int color) {
        ImageView image = row.findViewById(R.id.row_icon);
        image.setImageResource(icon);
        image.setImageTintList(tint(R.color.text));
        setText(row.findViewById(R.id.row_title), title);
        TextView text = row.findViewById(R.id.row_detail);
        text.setVisibility(detail == null ? View.GONE : View.VISIBLE);
        if (detail != null) setText(text, detail);
        TextView label = row.findViewById(R.id.row_pill);
        label.setVisibility(View.VISIBLE);
        setText(label, pill);
        label.setBackgroundTintList(tint(color));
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
