package com.btmicfix;

// Modified in 藍牙麥克風切換 1.1.0 from Bluetooth Mic Router 1.0.0. See NOTICE.

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioDeviceInfo;
import java.util.ArrayList;
import java.util.List;

/** Only display choices, duration and headset identity are saved, privately in this app. */
final class RoutingSettings {
    private final SharedPreferences preferences;

    RoutingSettings(Context context) {
        preferences = context.getSharedPreferences("routing_settings", Context.MODE_PRIVATE);
    }

    int minutes() { return SessionDeadline.validMinutes(preferences.getInt("minutes", 5)); }
    boolean automatic() { return preferences.getBoolean("automatic", true); }
    void automatic(boolean value) { preferences.edit().putBoolean("automatic", value).apply(); }
    void minutes(int value) {
        preferences.edit().putInt("minutes", SessionDeadline.validMinutes(value)).apply();
    }
    String headsetKey() { return preferences.getString("headset_key", ""); }
    String headsetName() { return preferences.getString("headset_name", ""); }
    void headset(AudioDeviceInfo device) {
        preferences.edit().putString("headset_key", device == null ? "" : key(device))
                .putString("headset_name", device == null ? "" : device.getProductName().toString()).apply();
    }

    String lastUsedKey() { return preferences.getString("last_used_key", ""); }
    void lastUsed(AudioDeviceInfo device) { preferences.edit().putString("last_used_key", key(device)).apply(); }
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
        String preferred = headsetKey();
        for (AudioDeviceInfo device : available) {
            if (RoutingService.isHeadset(device)
                    && (preferred.isEmpty() || preferred.equals(key(device)))) matches.add(device);
        }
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

    static String durationLabel(Context context, int minutes) {
        return minutes == 0 ? context.getString(R.string.until_stopped)
                : context.getString(R.string.minutes, minutes);
    }
}
