package com.btmicfix;

import android.Manifest;
import android.app.Activity;
import android.bluetooth.BluetoothManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.widget.Toast;

/**
 * Behind every "enable" icon, and the only entry point for other apps such as Samsung Modes and Routines.
 * It has no window, so the app on screen stays there. It reads no extras and can do exactly two things:
 * switch the headset microphone on (default) or off.
 */
public final class AutomationActivity extends Activity {
    static final String ENABLE = "com.btmicfix.action.ENABLE";
    static final String DISABLE = "com.btmicfix.action.DISABLE";

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        boolean stop = DISABLE.equals(getIntent().getAction());
        if (!stop && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                != PackageManager.PERMISSION_GRANTED) {
            startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } else {
            Intent command = new Intent(this, RoutingService.class)
                    .setAction(stop ? RoutingService.STOP : RoutingService.START_WHEN_READY);
            BluetoothManager bluetooth = getSystemService(BluetoothManager.class);
            try {
                if (stop) startService(command);
                else if (bluetooth.getAdapter() == null || !bluetooth.getAdapter().isEnabled()) say(R.string.title_bluetooth_off);
                else startForegroundService(command);
            } catch (RuntimeException failure) {
                say(R.string.problem_start);
            }
        }
        finish(); // Theme.NoDisplay requires finishing before the activity would become visible.
    }

    private void say(int message) { Toast.makeText(this, message, Toast.LENGTH_LONG).show(); }
}
