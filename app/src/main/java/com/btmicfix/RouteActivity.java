package com.btmicfix;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Insets;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.view.WindowInsets;
import android.widget.TextView;
import android.widget.Toast;

/** Shared service binding, live refresh and one-tap fixes for every screen that shows the route. */
abstract class RouteActivity extends Activity {
    private static final int REQUEST_PERMISSIONS = 1;
    RoutingService service;
    private AudioManager audio;
    private boolean bound;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable serviceListener = this::update;
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            update();
            handler.postDelayed(this, 1_000);
        }
    };
    private final AudioDeviceCallback deviceListener = new AudioDeviceCallback() {
        @Override public void onAudioDevicesAdded(AudioDeviceInfo[] added) { update(); }
        @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] removed) { update(); }
    };
    private final ServiceConnection connection = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            service = ((RoutingService.LocalBinder) binder).service();
            service.addListener(serviceListener);
            onServiceReady();
            update();
        }
        @Override public void onServiceDisconnected(ComponentName name) { service = null; }
    };

    /** Draw the current state. Runs at least once per second while visible; service is never null here. */
    abstract void render(RouteState state);
    void onServiceReady() { }

    final void update() {
        if (service != null) render(new RouteState(this, service));
    }

    @Override protected void onStart() {
        super.onStart();
        audio = getSystemService(AudioManager.class);
        bound = bindService(new Intent(this, RoutingService.class), connection, BIND_AUTO_CREATE);
        audio.registerAudioDeviceCallback(deviceListener, handler);
        handler.post(tick);
        Updates.visibleScreens++;
        Updates.checkIfDue(this);
    }

    @Override protected void onResume() {
        super.onResume();
        if (!Updates.waitingForPermission) return;
        // Back from the system page: continue the update without another tap.
        Updates.waitingForPermission = false;
        if (Updates.mayInstall(this)) Updates.install(this);
    }

    /** One tap: ask Android's one-time permission if needed, then download and hand over to the installer. */
    final void startUpdate() {
        if (Updates.mayInstall(this)) {
            Updates.install(this);
            update();
            return;
        }
        new AlertDialog.Builder(this).setTitle(R.string.update_allow_title).setMessage(R.string.update_allow_detail)
                .setPositiveButton(R.string.update_allow_go, (dialog, which) -> {
                    Updates.waitingForPermission = true;
                    open(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.fromParts("package", getPackageName(), null)));
                }).setNegativeButton(R.string.close, null).show();
    }

    final void checkForUpdate() {
        Toast.makeText(this, R.string.update_checking, Toast.LENGTH_SHORT).show();
        Updates.check(this, message -> {
            if (isDestroyed()) return;
            Toast.makeText(this, message, Toast.LENGTH_LONG).show();
            update();
        });
    }

    /** Does not use the updater, so it still works if the updater itself is ever broken. */
    final void openDownload() { open(new Intent(Intent.ACTION_VIEW, Uri.parse(Updates.DOWNLOAD_URL))); }

    @Override protected void onStop() {
        Updates.visibleScreens--;
        handler.removeCallbacks(tick);
        audio.unregisterAudioDeviceCallback(deviceListener);
        if (service != null) service.removeListener(serviceListener);
        if (bound) unbindService(connection);
        bound = false;
        service = null;
        super.onStop();
    }

    /** Target SDK 35 draws edge to edge: keep every control inside the bars and above the keyboard. */
    final void applyInsets(View root) {
        int left = root.getPaddingLeft(), top = root.getPaddingTop();
        int right = root.getPaddingRight(), bottom = root.getPaddingBottom();
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            view.setPadding(left + bars.left, top + bars.top, right + bars.right, bottom + bars.bottom);
            return insets;
        });
    }

    final ColorStateList tint(int color) { return ColorStateList.valueOf(getColor(color)); }

    /** Skips identical text so screen readers and text selection are not disturbed every second. */
    static void setText(TextView view, String text) {
        if (!text.contentEquals(view.getText())) view.setText(text);
    }

    /** One tap does the next useful thing: fix what is missing, start, or pause. */
    final void act(RouteState state) {
        switch (state.phase) {
            case PERMISSION: askPermissions(); break;
            case BLUETOOTH_OFF: open(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)); break;
            case NO_HEADSET: case NO_CALL_MIC: open(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)); break;
            case WAITING: open(new Intent(state.bluetoothOn ? Settings.ACTION_BLUETOOTH_SETTINGS
                    : BluetoothAdapter.ACTION_REQUEST_ENABLE)); break;
            case ACTIVE: case CONNECTING: if (service != null) service.pause(); break;
            case PAUSED: startRouting(new Intent(this, RoutingService.class).setAction(RoutingService.RESUME)); break;
            case CALL: break; // It continues by itself after the call.
            default: enable(null);
        }
    }

    /** device null means: the last used or only connected headset. */
    final void enable(AudioDeviceInfo device) {
        Intent intent = new Intent(this, RoutingService.class).setAction(RoutingService.START);
        if (device != null) intent.putExtra(RoutingService.DEVICE_ID, device.getId());
        startRouting(intent);
    }

    final void startRouting(Intent intent) {
        try {
            startForegroundService(intent);
        } catch (RuntimeException failure) {
            Toast.makeText(this, R.string.problem_start, Toast.LENGTH_LONG).show();
        }
    }

    final void askPermissions() {
        // Notifications are optional: denying them never stops routing, it only hides the controls.
        requestPermissions(Build.VERSION.SDK_INT >= 33
                ? new String[]{Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.POST_NOTIFICATIONS}
                : new String[]{Manifest.permission.BLUETOOTH_CONNECT}, REQUEST_PERMISSIONS);
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] names, int[] grants) {
        super.onRequestPermissionsResult(requestCode, names, grants);
        if (requestCode == REQUEST_PERMISSIONS && names.length > 0
                && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
                && !shouldShowRequestPermissionRationale(Manifest.permission.BLUETOOTH_CONNECT)) {
            // Android stops showing the question after repeated denials; only its own page can allow it then.
            open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", getPackageName(), null)));
        }
        if (service != null) onServiceReady();
        update();
    }

    final void open(Intent intent) {
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException failure) {
            Toast.makeText(this, R.string.problem_open, Toast.LENGTH_LONG).show();
        }
    }
}
