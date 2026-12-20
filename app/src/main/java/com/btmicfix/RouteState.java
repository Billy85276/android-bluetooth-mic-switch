package com.btmicfix;

import android.Manifest;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import java.util.ArrayList;
import java.util.List;

/** Snapshot of Bluetooth, headset and service state, with the matching wording, color and icon. */
final class RouteState {
    final RoutePhase phase;
    final boolean bluetoothOn;
    final List<AudioDeviceInfo> headsets = new ArrayList<>();
    final String name;
    final String problem;
    private final boolean returnsByItself;

    RouteState(Context context, RoutingService service) {
        boolean permission = context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                == PackageManager.PERMISSION_GRANTED;
        AudioManager audio = context.getSystemService(AudioManager.class);
        BluetoothManager bluetooth = context.getSystemService(BluetoothManager.class);
        bluetoothOn = bluetooth != null && bluetooth.getAdapter() != null && bluetooth.getAdapter().isEnabled();
        if (permission) {
            for (AudioDeviceInfo device : audio.getAvailableCommunicationDevices()) {
                if (RoutingService.isHeadset(device)) headsets.add(device);
            }
        }
        boolean mediaOnly = false;
        for (AudioDeviceInfo device : audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            if (device.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP) mediaOnly = true;
        }
        phase = RoutePhase.of(permission, bluetoothOn, !headsets.isEmpty(), mediaOnly,
                service.hasRequest(), service.routeMatches(), service.settling(),
                service.paused(), service.automatic(), service.waiting(), service.yielding());
        String selected = service.headsetName();
        if (selected == null) {
            AudioDeviceInfo picked = new RoutingSettings(context).pick(headsets);
            selected = picked != null ? RoutingService.name(picked)
                    : headsets.isEmpty() ? new RoutingSettings(context).lastUsedName() : "";
        }
        name = selected;
        problem = service.problem();
        returnsByItself = service.returnsByItself();
    }

    String title(Context context) {
        switch (phase) {
            case PERMISSION: return context.getString(R.string.title_permission);
            case BLUETOOTH_OFF: return context.getString(R.string.title_bluetooth_off);
            case NO_HEADSET: return context.getString(R.string.title_no_headset);
            case NO_CALL_MIC: return context.getString(R.string.title_no_call_mic);
            case WAITING: return context.getString(R.string.title_waiting);
            case STANDBY: return context.getString(R.string.title_standby);
            case CONNECTING: return context.getString(R.string.title_connecting);
            case ACTIVE: return context.getString(R.string.title_active);
            case LOST: return context.getString(R.string.title_lost);
            case PAUSED: return context.getString(R.string.title_paused);
            case CALL: return context.getString(R.string.title_call);
            default: return context.getString(R.string.title_ready);
        }
    }

    /** One short word beside the app name. */
    int badge() {
        switch (phase) {
            case PERMISSION: return R.string.badge_permission;
            case BLUETOOTH_OFF: return R.string.badge_bluetooth_off;
            case NO_HEADSET: return R.string.badge_no_headset;
            case NO_CALL_MIC: return R.string.badge_no_call_mic;
            case WAITING: return R.string.badge_waiting;
            case STANDBY: return R.string.tile_standby;
            case CONNECTING: return R.string.badge_connecting;
            case ACTIVE: return R.string.in_use;
            case LOST: return R.string.badge_lost;
            case PAUSED: return R.string.paused;
            case CALL: return R.string.badge_call;
            default: return R.string.badge_ready;
        }
    }

    String detail(Context context) {
        // A past failure is only worth showing when nothing more basic needs fixing first.
        if (problem != null && phase.canStart() && phase != RoutePhase.LOST) return problem;
        switch (phase) {
            case PERMISSION: return context.getString(R.string.detail_permission);
            case BLUETOOTH_OFF: return context.getString(R.string.detail_bluetooth_off);
            case NO_HEADSET: return context.getString(R.string.detail_no_headset);
            case NO_CALL_MIC: return context.getString(R.string.detail_no_call_mic);
            case WAITING: return context.getString(R.string.detail_waiting);
            case STANDBY: return context.getString(R.string.detail_standby);
            case CONNECTING: case ACTIVE: return !returnsByItself ? device(context)
                    : device(context) + "\n" + context.getString(R.string.detail_returns);
            case LOST: return context.getString(R.string.detail_lost);
            case PAUSED: return context.getString(R.string.detail_paused);
            case CALL: return context.getString(R.string.detail_call);
            default: return context.getString(R.string.detail_ready);
        }
    }

    /** Second line everywhere: which Bluetooth device this is about. */
    String device(Context context) {
        return context.getString(R.string.device, name.isEmpty() ? context.getString(R.string.none) : name);
    }

    int color() {
        switch (phase) {
            case ACTIVE: return R.color.state_active;
            case STANDBY: case CONNECTING: case WAITING: case CALL: return R.color.state_standby;
            case READY: case NO_HEADSET: return R.color.state_idle;
            default: return R.color.state_warn;
        }
    }

    int icon() {
        switch (phase) {
            case PERMISSION: return R.drawable.ic_shield;
            case BLUETOOTH_OFF: return R.drawable.ic_bluetooth;
            case NO_HEADSET: case NO_CALL_MIC: case WAITING: return R.drawable.ic_headset;
            case LOST: return R.drawable.ic_alert;
            case PAUSED: return R.drawable.ic_play;
            case CALL: return R.drawable.ic_headset;
            default: return R.drawable.ic_mic;
        }
    }

    /** What the big button does in this state; also its spoken description. */
    int actionLabel() {
        switch (phase) {
            case PERMISSION: return R.string.fix_permission;
            case BLUETOOTH_OFF: return R.string.fix_bluetooth;
            case NO_HEADSET: case NO_CALL_MIC: case WAITING: return R.string.fix_headset;
            case ACTIVE: case CONNECTING: return R.string.pause;
            case LOST: return R.string.reapply;
            case PAUSED: return R.string.resume;
            case CALL: return R.string.title_call;
            default: return R.string.enable;
        }
    }
}
