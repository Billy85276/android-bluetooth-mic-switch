package com.btmicfix;

import android.Manifest;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHeadset;
import android.bluetooth.BluetoothLeAudio;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.util.Log;

/**
 * Android reports that a headset connected. Only headsets the user switched on by name start anything.
 * Exported because the Bluetooth process sends it; both actions are protected, so other apps cannot send them.
 */
public final class HeadsetReceiver extends BroadcastReceiver {
    @SuppressWarnings("deprecation")
    @Override public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if (!BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED.equals(action)
                && !(Build.VERSION.SDK_INT >= 33
                && BluetoothLeAudio.ACTION_LE_AUDIO_CONNECTION_STATE_CHANGED.equals(action))) return;
        if (intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1) != BluetoothProfile.STATE_CONNECTED
                || context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                != PackageManager.PERMISSION_GRANTED) return;
        BluetoothDevice device = Build.VERSION.SDK_INT >= 33
                ? intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice.class)
                : intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
        String name = device == null ? null : device.getName();
        RoutingSettings settings = new RoutingSettings(context);
        if (name == null || !settings.onConnect(name)) return;
        try {
            context.startForegroundService(new Intent(context, RoutingService.class)
                    .setAction(RoutingService.START_WHEN_READY).putExtra(RoutingService.DEVICE_NAME, name)
                    .putExtra(RoutingService.STANDBY, settings.standby()));
        } catch (RuntimeException refused) {
            Log.w("BTMicFix", "Start on connect refused: " + refused.getClass().getSimpleName());
        }
    }
}
