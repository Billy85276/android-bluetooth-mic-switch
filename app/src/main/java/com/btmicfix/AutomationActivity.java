package com.btmicfix;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.widget.Toast;

/**
 * The only entry point for other apps, such as Samsung Modes and Routines. It shows nothing, reads no extras
 * and can do exactly two things: switch the headset microphone on (default) or off.
 */
public final class AutomationActivity extends Activity {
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
            try {
                if (stop) startService(command);
                else startForegroundService(command);
            } catch (RuntimeException failure) {
                Toast.makeText(this, R.string.problem_start, Toast.LENGTH_LONG).show();
            }
        }
        finish(); // Theme.NoDisplay requires finishing before the activity would become visible.
    }
}
