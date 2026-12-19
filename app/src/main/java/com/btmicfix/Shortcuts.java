package com.btmicfix;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.drawable.Icon;
import android.widget.Toast;
import java.util.Arrays;
import java.util.Collections;

/** Home-screen quick start icon, plus the long-press menu of the app icon. */
final class Shortcuts {
    private static final String QUICK = "quick_start";
    private static final String DICTATE = "dictation";

    private Shortcuts() { }

    private static ShortcutInfo build(Context context, String id, int label, int icon, Class<? extends Activity> target) {
        return new ShortcutInfo.Builder(context, id)
                .setShortLabel(context.getString(label))
                .setIcon(Icon.createWithResource(context, icon))
                .setIntent(new Intent(Intent.ACTION_VIEW, null, context, target))
                .build();
    }

    private static ShortcutInfo quick(Context context) {
        return build(context, QUICK, R.string.shortcut_quick, R.mipmap.ic_shortcut_quick, QuickStartActivity.class);
    }

    static void publish(Context context) {
        ShortcutManager manager = context.getSystemService(ShortcutManager.class);
        if (manager == null) return;
        try {
            manager.setDynamicShortcuts(Arrays.asList(quick(context), build(context, DICTATE,
                    R.string.dictate, R.mipmap.ic_shortcut_dictate, DictationActivity.class)));
        } catch (RuntimeException ignored) {
            // Shortcuts are a convenience; a locked user or launcher limit must not block the app.
        }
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
