package com.btmicfix;

import android.app.Notification;
import android.content.Context;
import android.os.Build;
import android.os.Bundle;

/**
 * Colored microphone in the status bar while the headset is in use. Ordinary status-bar icons are always drawn
 * in the system's single color; only Android 16 "Live Updates" may carry the app's own color.
 */
final class StatusChip {
    private static final int ONE_UI_8_5 = 80_500;

    private StatusChip() { }

    static boolean supported() {
        if (Build.VERSION.SDK_INT < 36) return false;
        return !samsung() || oneUi() >= ONE_UI_8_5;
    }

    static Bundle extras(Context context) {
        Bundle extras = new Bundle();
        // Notification.EXTRA_REQUEST_PROMOTED_ONGOING, written out because this app compiles against API 35.
        extras.putBoolean("android.requestPromotedOngoing", true);
        if (samsung()) {
            // Undocumented: One UI shows Live Updates only for apps on its own list unless this is present.
            // Display only. The user can still turn it off here or on the system's notification page.
            extras.putBoolean("android.ongoingActivityNoti.automation", true);
            extras.putString("android.ongoingActivityNoti.automationPackage", context.getPackageName());
        }
        return extras;
    }

    /** Notification.FLAG_PROMOTED_ONGOING, which Android itself sets once it treats this as a Live Update. */
    static boolean accepted(Notification shown) { return (shown.flags & 0x00040000) != 0; }

    private static boolean samsung() { return "samsung".equalsIgnoreCase(Build.MANUFACTURER); }

    /** 80500 means One UI 8.5. There is no public API for it; 0 when it cannot be read. */
    @android.annotation.SuppressLint("PrivateApi")
    private static int oneUi() {
        try {
            Object value = Class.forName("android.os.SystemProperties").getMethod("get", String.class)
                    .invoke(null, "ro.build.version.oneui");
            return value == null ? 0 : Integer.parseInt(value.toString());
        } catch (ReflectiveOperationException | RuntimeException unreadable) {
            return 0;
        }
    }
}
