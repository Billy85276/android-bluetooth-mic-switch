package com.btmicfix;

// Modified in 藍牙麥克風切換 1.1.0 from Bluetooth Mic Router 1.0.0. See NOTICE.

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioDeviceInfo;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Only display choices and headset identity are saved, privately in this app. */
final class RoutingSettings {
    private final SharedPreferences preferences;

    RoutingSettings(Context context) {
        preferences = context.getSharedPreferences("routing_settings", Context.MODE_PRIVATE);
    }

    String lastUsedKey() { return preferences.getString("last_used_key", ""); }
    String lastUsedName() { return preferences.getString("last_used_name", ""); }
    void lastUsed(AudioDeviceInfo device) {
        preferences.edit().putString("last_used_key", key(device))
                .putString("last_used_name", RoutingService.name(device)).apply();
    }

    /** Headsets, by name, that switch over on their own when they connect. Off until the user asks for it. */
    boolean onConnect(String name) {
        return !name.isEmpty() && preferences.getStringSet("on_connect", Set.of()).contains(name);
    }
    void onConnect(String name, boolean on) {
        Set<String> names = new HashSet<>(preferences.getStringSet("on_connect", Set.of()));
        if (on) names.add(name);
        else names.remove(name);
        preferences.edit().putStringSet("on_connect", names).apply();
    }
    /** True: the headset is a microphone only while some app records. False: the whole time. */
    boolean smart() { return preferences.getBoolean("smart", true); }
    void smart(boolean value) { preferences.edit().putBoolean("smart", value).apply(); }
    /** Blue microphone at the top of the screen, on phones whose status bar can show one. */
    boolean statusChip() { return preferences.getBoolean("status_chip", true); }
    void statusChip(boolean value) { preferences.edit().putBoolean("status_chip", value).apply(); }
    boolean advanced() { return preferences.getBoolean("advanced", false); }
    void advanced(boolean value) { preferences.edit().putBoolean("advanced", value).apply(); }
    boolean askedNotifications() { return preferences.getBoolean("asked_notifications", false); }
    void askedNotifications(boolean value) { preferences.edit().putBoolean("asked_notifications", value).apply(); }
    boolean notificationsDenied() { return preferences.getBoolean("notifications_denied", false); }
    void notificationsDenied(boolean value) { preferences.edit().putBoolean("notifications_denied", value).apply(); }

    static String key(AudioDeviceInfo device) {
        String address = device.getAddress();
        return device.getType() + ":" + (address.isEmpty() ? device.getProductName().toString() : address);
    }

    List<AudioDeviceInfo> candidates(List<AudioDeviceInfo> available) {
        List<AudioDeviceInfo> matches = new ArrayList<>();
        for (AudioDeviceInfo device : available) if (RoutingService.isHeadset(device)) matches.add(device);
        return matches;
    }

    /** One headset to use without asking: the last used match, else the only one. Null when ambiguous. */
    AudioDeviceInfo pick(List<AudioDeviceInfo> available) {
        List<AudioDeviceInfo> matches = candidates(available);
        if (matches.isEmpty()) return null;
        String first = RoutingService.name(matches.get(0));
        boolean same = true;
        for (AudioDeviceInfo device : matches) {
            if (key(device).equals(lastUsedKey())) return device;
            if (!first.equals(RoutingService.name(device))) same = false;
        }
        return same ? matches.get(0) : null; // Two profiles of one headset are not ambiguous.
    }
}
