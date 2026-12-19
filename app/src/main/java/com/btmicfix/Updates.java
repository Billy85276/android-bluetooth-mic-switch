package com.btmicfix;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.function.Consumer;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Updates without a store. The app only ever requests two files from its own site: update.json and the APK.
 * The APK is streamed into Android's installer session, so no file is left behind. A wrong SHA-256 abandons
 * the session; Android itself refuses another package name, an older version or a different signing key.
 */
final class Updates {
    enum Phase { IDLE, DOWNLOADING, INSTALLING, FAILED }

    static final String DOWNLOAD_URL = BuildConfig.SITE_URL + "/download/latest.apk";
    private static final String CHANNEL = "updates";
    private static final int JOB = 41, NOTICE = 42;
    private static final int MAX_APK = 30 * 1024 * 1024;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    static int visibleScreens;             // main thread only
    static boolean waitingForPermission;   // main thread only
    private static boolean checking;       // main thread only
    private static volatile Phase phase = Phase.IDLE;
    private static volatile int percent;
    private static volatile String problem = "";

    private Updates() { }

    static Phase phase() { return phase; }
    static int percent() { return percent; }
    static String problem() { return problem; }

    private static SharedPreferences saved(Context context) {
        return context.getSharedPreferences("updates", Context.MODE_PRIVATE);
    }

    static boolean automatic(Context context) { return saved(context).getBoolean("automatic", true); }
    static void automatic(Context context, boolean on) {
        saved(context).edit().putBoolean("automatic", on).apply();
        schedule(context);
    }

    // ---- What is offered ----

    static final class Offer {
        final int code;
        final String name, url, hash, notes;

        Offer(String json) throws JSONException {
            JSONObject value = new JSONObject(json);
            code = value.getInt("versionCode");
            name = value.getString("versionName");
            url = value.getString("apkUrl");
            hash = value.getString("sha256");
            notes = value.optString("notes");
            if (!UpdatePolicy.validHash(hash) || !UpdatePolicy.trusted(url, BuildConfig.SITE_URL)) {
                throw new JSONException("untrusted update information");
            }
        }
    }

    /** The last offer that is newer than this installation, or null. */
    static Offer available(Context context) {
        String json = saved(context).getString("offer", "");
        if (json.isEmpty()) return null;
        try {
            Offer offer = new Offer(json);
            return UpdatePolicy.newer(offer.code, BuildConfig.VERSION_CODE) ? offer : null;
        } catch (JSONException outdated) {
            return null;
        }
    }

    /** Blocking. "Could not check" must never look like "up to date", so every failure throws. */
    static void fetch(Context context) throws IOException, JSONException {
        HttpURLConnection connection = open(BuildConfig.SITE_URL + "/update.json?t="
                + System.currentTimeMillis() / 60_000);
        try (InputStream in = connection.getInputStream()) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int count;
            while ((count = in.read(buffer)) != -1) {
                bytes.write(buffer, 0, count);
                if (bytes.size() > 64 * 1024) throw new IOException("update information too large");
            }
            String json = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
            new Offer(json);
            saved(context).edit().putString("offer", json)
                    .putLong("checked", System.currentTimeMillis()).apply();
        } finally {
            connection.disconnect();
        }
    }

    /** Quiet check when a screen opens, at most every 30 minutes. */
    static void checkIfDue(Context context) {
        if (automatic(context) && UpdatePolicy.due(System.currentTimeMillis(), saved(context).getLong("checked", 0))) {
            check(context, message -> { });
        }
    }

    static void check(Context context, Consumer<String> result) {
        if (checking) return;
        checking = true;
        Context app = context.getApplicationContext();
        new Thread(() -> {
            String message;
            try {
                fetch(app);
                Offer offer = available(app);
                message = offer == null ? app.getString(R.string.update_latest, BuildConfig.VERSION_NAME)
                        : app.getString(R.string.update_found, offer.name);
            } catch (IOException | JSONException | RuntimeException failure) {
                message = app.getString(R.string.update_check_failed);
            }
            String text = message;
            MAIN.post(() -> {
                checking = false;
                result.accept(text);
            });
        }, "update-check").start();
    }

    // ---- Download and install ----

    static boolean mayInstall(Context context) {
        return context.getPackageManager().canRequestPackageInstalls();
    }

    static void install(Context context) {
        if (phase == Phase.DOWNLOADING) return;
        Context app = context.getApplicationContext();
        percent = 0;
        phase = Phase.DOWNLOADING;
        new Thread(() -> {
            try {
                // Read it again: a newer release may have replaced the file since the last check.
                fetch(app);
                Offer offer = available(app);
                if (offer == null) finished();
                else stream(app, offer);
            } catch (HashMismatch failure) {
                fail(app.getString(R.string.update_bad_file));
            } catch (IOException | JSONException | RuntimeException failure) {
                fail(app.getString(R.string.update_download_failed));
            }
        }, "update-download").start();
    }

    private static final class HashMismatch extends IOException {
        private static final long serialVersionUID = 1;
    }

    private static void stream(Context app, Offer offer) throws IOException {
        PackageInstaller installer = app.getPackageManager().getPackageInstaller();
        for (PackageInstaller.SessionInfo old : installer.getMySessions()) {
            try {
                installer.abandonSession(old.getSessionId());
            } catch (RuntimeException finished) {
                // The session ended on its own.
            }
        }
        PackageInstaller.SessionParams params =
                new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(app.getPackageName());
        int id = installer.createSession(params);
        boolean committed = false;
        HttpURLConnection connection = null;
        try (PackageInstaller.Session session = installer.openSession(id)) {
            connection = open(offer.url);
            long total = connection.getContentLengthLong();
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream in = connection.getInputStream();
                    OutputStream out = session.openWrite("update", 0, -1)) {
                byte[] buffer = new byte[32 * 1024];
                long done = 0;
                int count;
                while ((count = in.read(buffer)) != -1) {
                    done += count;
                    if (done > MAX_APK) throw new IOException("file too large");
                    out.write(buffer, 0, count);
                    digest.update(buffer, 0, count);
                    if (total > 0) percent = (int) Math.min(100, done * 100 / total);
                }
                session.fsync(out);
            }
            StringBuilder hash = new StringBuilder();
            for (byte value : digest.digest()) {
                hash.append(Character.forDigit(value >> 4 & 15, 16)).append(Character.forDigit(value & 15, 16));
            }
            if (!offer.hash.contentEquals(hash)) throw new HashMismatch();
            phase = Phase.INSTALLING;
            // Mutable because Android adds the result; explicit, so only our own receiver gets it.
            session.commit(PendingIntent.getBroadcast(app, id, new Intent(app, UpdateReceiver.class)
                    .setAction(UpdateReceiver.RESULT), PendingIntent.FLAG_UPDATE_CURRENT
                    | PendingIntent.FLAG_MUTABLE).getIntentSender());
            committed = true;
        } catch (NoSuchAlgorithmException impossible) {
            throw new IOException(impossible);
        } finally {
            if (connection != null) connection.disconnect();
            if (!committed) installer.abandonSession(id);
        }
    }

    static void fail(String message) {
        problem = message;
        phase = Phase.FAILED;
    }

    static void finished() { phase = Phase.IDLE; }

    private static HttpURLConnection open(String address) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setConnectTimeout(12_000);
        connection.setReadTimeout(20_000);
        connection.setUseCaches(false);
        connection.setRequestProperty("Cache-Control", "no-cache");
        connection.setRequestProperty("User-Agent", "BluetoothMicSwitch"); // no phone model or Android version
        if (connection.getResponseCode() != 200) {
            connection.disconnect();
            throw new IOException("unexpected server answer");
        }
        return connection;
    }

    // ---- Background check and notifications ----

    static void schedule(Context context) {
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        if (!automatic(context)) {
            scheduler.cancel(JOB);
        } else if (scheduler.getPendingJob(JOB) == null) {
            scheduler.schedule(new JobInfo.Builder(JOB, new ComponentName(context, UpdateJob.class))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPeriodic(UpdatePolicy.BACKGROUND_INTERVAL_MS).setPersisted(true).build());
        }
    }

    static void announce(Context context) {
        Offer offer = available(context);
        if (offer == null || !UpdatePolicy.announce(offer.code, BuildConfig.VERSION_CODE,
                saved(context).getInt("announced", 0))) return;
        saved(context).edit().putInt("announced", offer.code).apply();
        notify(context, context.getString(R.string.update_found, offer.name),
                context.getString(R.string.update_notice), openApp(context));
    }

    static PendingIntent openApp(Context context) {
        return PendingIntent.getActivity(context, JOB, new Intent(context, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE);
    }

    static void notify(Context context, String title, String text, PendingIntent tap) {
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) return;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL,
                context.getString(R.string.update_channel), NotificationManager.IMPORTANCE_DEFAULT));
        manager.notify(NOTICE, new Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_download).setContentTitle(title).setContentText(text)
                .setContentIntent(tap).setAutoCancel(true).build());
    }

    static void clearNotice(Context context) {
        context.getSystemService(NotificationManager.class).cancel(NOTICE);
    }

    /** True once after this version replaced an older one. */
    static boolean justUpdated(Context context) {
        int seen = saved(context).getInt("seen", 0);
        if (seen == BuildConfig.VERSION_CODE) return false;
        saved(context).edit().putInt("seen", BuildConfig.VERSION_CODE).apply();
        return seen > 0 && seen < BuildConfig.VERSION_CODE;
    }
}
