package com.btmicfix;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Build;

/** Not exported: receives the installer's answer, and Android's notice that this app was replaced. */
public final class UpdateReceiver extends BroadcastReceiver {
    static final String RESULT = "com.btmicfix.INSTALL_RESULT";

    @Override public void onReceive(Context context, Intent intent) {
        if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) {
            Updates.schedule(context);
            Shortcuts.publish(context);
            // The update ended any waiting service, so ask to open the app again.
            Updates.notify(context, context.getString(R.string.update_done, BuildConfig.VERSION_NAME),
                    context.getString(R.string.update_reopen), Updates.openApp(context));
            return;
        }
        if (!RESULT.equals(intent.getAction())) return;
        switch (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            case PackageInstaller.STATUS_PENDING_USER_ACTION: confirm(context, intent); break;
            case PackageInstaller.STATUS_SUCCESS: Updates.finished(); break;
            case PackageInstaller.STATUS_FAILURE_ABORTED:
                Updates.fail(context.getString(R.string.update_cancelled)); break;
            case PackageInstaller.STATUS_FAILURE_STORAGE:
                Updates.fail(context.getString(R.string.update_no_space)); break;
            default: Updates.fail(context.getString(R.string.update_rejected));
        }
    }

    @SuppressWarnings("deprecation")
    private void confirm(Context context, Intent result) {
        Intent screen = Build.VERSION.SDK_INT >= 33
                ? result.getParcelableExtra(Intent.EXTRA_INTENT, Intent.class)
                : result.getParcelableExtra(Intent.EXTRA_INTENT);
        if (screen == null) {
            Updates.fail(context.getString(R.string.update_rejected));
            return;
        }
        screen.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        // Android silently drops screens opened from the background, so use a notification then.
        if (Updates.visibleScreens > 0) context.startActivity(screen);
        else Updates.notify(context, context.getString(R.string.update_last_step),
                context.getString(R.string.update_confirm), PendingIntent.getActivity(context, 43, screen,
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
    }
}
