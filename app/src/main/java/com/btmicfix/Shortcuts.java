package com.btmicfix;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.drawable.Icon;
import android.widget.Toast;
import java.util.Collections;

/** The two icons that enable without opening the app: one on the home screen, one in the app list. */
final class Shortcuts {
    private static final String QUICK = "quick_start";
    private static final String ENABLE_ICON = "com.btmicfix.EnableIcon";

    private Shortcuts() { }

    private static ShortcutInfo quick(Context context) {
        return new ShortcutInfo.Builder(context, QUICK)
                .setShortLabel(context.getString(R.string.icon_name))
                .setIcon(Icon.createWithResource(context, R.mipmap.ic_shortcut_quick))
                .setIntent(new Intent(AutomationActivity.ENABLE, null, context, AutomationActivity.class)).build();
    }

    /** The long-press menu and the actions offered to automation apps are fixed in res/xml/shortcuts.xml. */
    static void publish(Context context) {
        ShortcutManager manager = context.getSystemService(ShortcutManager.class);
        if (manager == null) return;
        try {
            manager.removeAllDynamicShortcuts(); // Versions before 1.3.0 published them at run time.
            // Before 1.4.0 the home-screen icon opened a panel; point an existing icon at the silent start.
            if (pinned(context)) manager.updateShortcuts(Collections.singletonList(quick(context)));
        } catch (RuntimeException ignored) {
            // Shortcuts are a convenience; a locked user must not block the app.
        }
    }

    static boolean enableIconShown(Context context) {
        return context.getPackageManager().getComponentEnabledSetting(new ComponentName(context, ENABLE_ICON))
                != PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
    }

    static void enableIcon(Context context, boolean show) {
        context.getPackageManager().setComponentEnabledSetting(new ComponentName(context, ENABLE_ICON),
                show ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                        : PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
    }

    /** Refreshes an icon that is already pinned, then asks the launcher to add one. */
    static void pin(Activity activity) {
        ShortcutManager manager = activity.getSystemService(ShortcutManager.class);
        boolean asked = false;
        if (manager != null && manager.isRequestPinShortcutSupported()) {
            try {
                ShortcutInfo shortcut = quick(activity);
                manager.updateShortcuts(Collections.singletonList(shortcut));
                asked = manager.requestPinShortcut(shortcut, null);
            } catch (RuntimeException ignored) {
                // Reported below like an unsupported launcher.
            }
        }
        if (!asked) Toast.makeText(activity, R.string.shortcut_unsupported, Toast.LENGTH_LONG).show();
    }

    static boolean pinned(Context context) {
        ShortcutManager manager = context.getSystemService(ShortcutManager.class);
        if (manager == null) return false;
        for (ShortcutInfo shortcut : manager.getPinnedShortcuts()) if (QUICK.equals(shortcut.getId())) return true;
        return false;
    }
}
