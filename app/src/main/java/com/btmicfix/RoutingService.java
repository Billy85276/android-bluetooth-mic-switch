package com.btmicfix;

// Modified in 藍牙麥克風切換 1.1.0 from Bluetooth Mic Router 1.0.0. See NOTICE.
// Locally hardened replacement: public audio APIs only; nonexported worker service.
import android.Manifest;
import android.app.Notification;
import android.app.AlarmManager;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.AudioRecordingConfiguration;
import android.media.MediaRecorder;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import java.util.List;

public final class RoutingService extends Service {
    static final String START = "com.btmicfix.local.START";
    static final String STOP = "com.btmicfix.local.STOP";
    static final String REAPPLY = "com.btmicfix.local.REAPPLY";
    static final String EXTEND = "com.btmicfix.local.EXTEND";
    static final String ARM = "com.btmicfix.local.ARM";
    static final String PAUSE = "com.btmicfix.local.PAUSE";
    static final String REFRESH = "com.btmicfix.local.REFRESH";
    static final String DEVICE_ID = "device_id";
    static final String CHANNEL = "manual_routing";
    private static final int NOTIFICATION = 1;
    private static final long SETTLE_MS = 4_000;
    private AudioManager audio;
    private NotificationManager notifications;
    private Integer requestedId;
    private String requestedName;
    private boolean ownsRoute;
    private boolean foreground;
    private boolean monitoring;
    private AudioTrack keepalive;
    private boolean paused;
    private long routedAt;
    private String problem;
    private final Runnable settleCallback = this::publish;
    private final Set<Runnable> listeners = new HashSet<>();
    private final Handler timerHandler = new Handler(Looper.getMainLooper());
    private final SessionDeadline session = new SessionDeadline();
    private AlarmManager alarms;
    private final AlarmManager.OnAlarmListener timeoutAlarm = this::checkTimeout;
    private final Runnable timeoutCallback = this::checkTimeout;
    private boolean automaticArmed;
    private boolean automaticSession;
    private final AutomaticPolicy automaticPolicy = new AutomaticPolicy();
    private final Runnable idleCallback = () -> {
        if (!automaticArmed) return;
        readRecordingState();
        if (!automaticPolicy.recording() && automaticSession) {
            finishSession(null, false);
        }
    };
    private final AudioManager.AudioRecordingCallback recordingListener =
            new AudioManager.AudioRecordingCallback() {
                @Override public void onRecordingConfigChanged(List<AudioRecordingConfiguration> configs) {
                    if (automaticArmed) recordingChanged(configs);
                }
            };
    private final LocalBinder binder = new LocalBinder();

    final class LocalBinder extends Binder {
        RoutingService service() { return RoutingService.this; }
    }

    private final AudioManager.OnCommunicationDeviceChangedListener routeListener =
            device -> publish();
    private final AudioManager.OnModeChangedListener modeListener = mode -> {
        if (automaticSession && (mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_RINGTONE)) {
            finishSession(getString(R.string.problem_call), true);
        } else publish();
    };
    private final AudioDeviceCallback deviceListener = new AudioDeviceCallback() {
        @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] removed) {
            if (requestedId == null) return;
            for (AudioDeviceInfo device : removed) {
                if (device.getId() == requestedId) {
                    finishSession(getString(R.string.problem_disconnected), false);
                    return;
                }
            }
            publish();
        }
        @Override public void onAudioDevicesAdded(AudioDeviceInfo[] added) {
            if (automaticArmed) readRecordingState();
            publish();
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        audio = getSystemService(AudioManager.class);
        alarms = getSystemService(AlarmManager.class);
        notifications = getSystemService(NotificationManager.class);
        NotificationChannel channel = new NotificationChannel(
                CHANNEL, getString(R.string.channel_name), NotificationManager.IMPORTANCE_LOW);
        channel.setDescription(getString(R.string.channel_detail));
        channel.setShowBadge(false);
        notifications.createNotificationChannel(channel);
    }

    @Override public IBinder onBind(Intent intent) { return binder; }
    @Override public boolean onUnbind(Intent intent) {
        return false;
    }

    void addListener(Runnable listener) { listeners.add(listener); }
    void removeListener(Runnable listener) { listeners.remove(listener); }
    boolean hasRequest() { return requestedId != null; }
    boolean enabled() { return automaticArmed || hasRequest(); }
    boolean automatic() { return automaticArmed; }
    boolean timed() { return hasRequest() && session.timed(); }
    boolean routeMatches() {
        AudioDeviceInfo selected = audio.getCommunicationDevice();
        return hasRequest() && selected != null && selected.getId() == requestedId;
    }

    boolean paused() { return paused; }
    boolean settling() { return hasRequest() && SystemClock.elapsedRealtime() - routedAt < SETTLE_MS; }
    String headsetName() { return requestedName; }
    int requestedId() { return requestedId == null ? -1 : requestedId; }
    /** Why the last request failed or ended, in the user's words. Null when nothing went wrong. */
    String problem() { return problem; }

    String timeStatus() {
        if (!hasRequest() || !session.timed()) return getString(R.string.until_stopped);
        long seconds = (session.remaining(SystemClock.elapsedRealtime()) + 999) / 1000;
        return getString(R.string.auto_stop_in, seconds / 60, seconds % 60);
    }

    /** Technical values for advanced mode only. */
    String diagnostics() {
        AudioDeviceInfo selected = audio.getCommunicationDevice();
        boolean playing = keepalive != null && keepalive.getPlayState() == AudioTrack.PLAYSTATE_PLAYING;
        return getString(R.string.diagnostics,
                selected == null ? getString(R.string.none) : name(selected) + " (" + profile(selected) + ")",
                audio.getMode(),
                getString(playing ? R.string.on : R.string.off),
                hasRequest() ? timeStatus() : RoutingSettings.durationLabel(this, new RoutingSettings(this).minutes()),
                getString(automaticArmed ? R.string.on : R.string.off));
    }

    static boolean isHeadset(AudioDeviceInfo device) {
        return device.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                || device.getType() == AudioDeviceInfo.TYPE_BLE_HEADSET;
    }

    static String name(AudioDeviceInfo device) { return device.getProductName().toString(); }

    static String profile(AudioDeviceInfo device) {
        String profile = device.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ? "SCO / HFP"
                : device.getType() == AudioDeviceInfo.TYPE_BLE_HEADSET ? "BLE"
                : "type " + device.getType();
        return profile + ", ID " + device.getId();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) { stopSelf(); return START_NOT_STICKY; }
        if (STOP.equals(intent.getAction())) {
            stopRouting();
            return START_NOT_STICKY;
        }
        if (PAUSE.equals(intent.getAction())) {
            pause();
            if (!enabled() && !paused) stopSelf();
            return START_NOT_STICKY;
        }
        if (REFRESH.equals(intent.getAction())) {
            if (foreground) publish();
            else if (!enabled() && !paused) stopSelf();
            return START_NOT_STICKY;
        }
        if (ARM.equals(intent.getAction())) {
            armAutomatic();
            return START_NOT_STICKY;
        }
        if (EXTEND.equals(intent.getAction())) {
            if (hasRequest() && session.expired(SystemClock.elapsedRealtime())) checkTimeout();
            else if (hasRequest() && session.extend(SystemClock.elapsedRealtime())) {
                scheduleTimeout();
                publish();
            }
            if (!enabled() && !paused) stopSelf();
            return START_NOT_STICKY;
        }
        boolean reapply = REAPPLY.equals(intent.getAction());
        if (!START.equals(intent.getAction()) && !reapply) {
            if (!enabled() && !paused) stopSelf();
            return START_NOT_STICKY;
        }
        if (hasRequest() && session.expired(SystemClock.elapsedRealtime())) {
            checkTimeout();
            if (reapply) return START_NOT_STICKY;
        }
        if (reapply && !hasRequest()) {
            if (!enabled() && !paused) stopSelf();
            return START_NOT_STICKY;
        }

        if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                != PackageManager.PERMISSION_GRANTED) {
            stopRouting(getString(R.string.detail_permission));
            return START_NOT_STICKY;
        }

        if (!prepareForeground()) return START_NOT_STICKY;
        RoutingSettings settings = new RoutingSettings(this);
        int id;
        if (reapply) id = requestedId;
        else if (intent.hasExtra(DEVICE_ID)) id = intent.getIntExtra(DEVICE_ID, -1);
        else {
            List<AudioDeviceInfo> available = audio.getAvailableCommunicationDevices();
            AudioDeviceInfo device = settings.pick(available);
            if (device == null) {
                boolean connected = false;
                for (AudioDeviceInfo other : available) connected |= isHeadset(other);
                finishSession(getString(!connected ? R.string.problem_no_headset
                        : settings.headsetKey().isEmpty() ? R.string.problem_choose
                        : R.string.problem_preferred_missing), false);
                return START_NOT_STICKY;
            }
            id = device.getId();
        }
        // Once the user starts routing, keep automatic mode ready for after this session ends.
        if (route(id, reapply && automaticSession) && settings.automatic() && !automaticArmed) armAutomatic();
        return START_NOT_STICKY;
    }

    private boolean prepareForeground() {
        try {
            startForeground(NOTIFICATION, notification(),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
            foreground = true;
            return true;
        } catch (RuntimeException error) {
            stopRouting(getString(R.string.problem_start));
            return false;
        }
    }

    private boolean route(int id, boolean automaticRequest) {
        boolean newSession = !hasRequest();
        AudioDeviceInfo target = null;
        for (AudioDeviceInfo device : audio.getAvailableCommunicationDevices()) {
            if (device.getId() == id && isHeadset(device)) { target = device; break; }
        }
        if (target == null) {
            finishSession(getString(R.string.problem_no_headset), true);
            return false;
        }

        try {
            if (!ownsRoute) {
                int existingMode = audio.getMode();
                // Avoid overriding an existing call or another app's communication session.
                if (existingMode != AudioManager.MODE_NORMAL
                        && !(automaticRequest && existingMode == AudioManager.MODE_IN_COMMUNICATION)) {
                    finishSession(getString(R.string.problem_busy), true);
                    return false;
                }
                ownsRoute = true;
            }
            // LOCAL CHANGE: never enter MODE_IN_COMMUNICATION. Dictation apps such as Typeless refuse to
            // start while that mode is set (error -30002). The route only needs the communication device,
            // kept alive by active voice playback from this app.
            // A one-second all-zero PCM buffer loops in AudioTrack; no recorder, files or worker loop.
            startKeepalive();
            if (!audio.setCommunicationDevice(target)) {
                finishSession(getString(R.string.problem_rejected), true);
                return false;
            }
            requestedId = target.getId();
            requestedName = name(target);
            paused = false;
            problem = null;
            routedAt = SystemClock.elapsedRealtime();
            new RoutingSettings(this).lastUsed(target);
            automaticSession = automaticRequest;
            if (newSession) {
                session.start(SystemClock.elapsedRealtime(), new RoutingSettings(this).minutes());
                scheduleTimeout();
            }
            monitorDevices();
            // Log numeric device identity/profile only; no MAC address or device name.
            Log.i("BTMicFix", "Route accepted: id=" + id + " type=" + target.getType());
            publish();
            // Bluetooth needs a moment to open the call link; check again once it should be up.
            timerHandler.removeCallbacks(settleCallback);
            timerHandler.postDelayed(settleCallback, SETTLE_MS + 100);
            return true;
        } catch (RuntimeException error) {
            Log.w("BTMicFix", "Route request failed: " + error.getClass().getSimpleName());
            finishSession(getString(R.string.problem_rejected), true);
            return false;
        }
    }

    private void monitorDevices() {
        if (monitoring) return;
        audio.registerAudioDeviceCallback(deviceListener, timerHandler);
        audio.addOnCommunicationDeviceChangedListener(getMainExecutor(), routeListener);
        audio.addOnModeChangedListener(getMainExecutor(), modeListener);
        monitoring = true;
    }

    private void armAutomatic() {
        if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            stopRouting(getString(R.string.detail_permission));
            return;
        }
        if (!prepareForeground()) return;
        try {
            if (!automaticArmed) {
                audio.registerAudioRecordingCallback(recordingListener, timerHandler);
                automaticArmed = true;
            }
            monitorDevices();
            paused = false;
            readRecordingState();
            publish();
        } catch (RuntimeException error) {
            stopRouting(getString(R.string.problem_automatic));
        }
    }

    private void readRecordingState() {
        if (automaticArmed) recordingChanged(audio.getActiveRecordingConfigurations());
    }

    private void recordingChanged(List<AudioRecordingConfiguration> configs) {
        boolean recording = false;
        for (AudioRecordingConfiguration config : configs) {
            int source = config.getClientAudioSource();
            if (!config.isClientSilenced() && source != MediaRecorder.AudioSource.REMOTE_SUBMIX
                    && source != MediaRecorder.AudioSource.VOICE_CALL
                    && source != MediaRecorder.AudioSource.VOICE_UPLINK
                    && source != MediaRecorder.AudioSource.VOICE_DOWNLINK) recording = true;
        }
        automaticPolicy.update(recording);
        timerHandler.removeCallbacks(idleCallback);
        if (!recording) {
            // Allow brief recording restarts and route reconfigurations without flapping the headset.
            if (automaticSession) timerHandler.postDelayed(idleCallback, 5_000);
            return;
        }
        if (hasRequest() || !automaticPolicy.mayStart()) return;
        AudioDeviceInfo device = new RoutingSettings(this).pick(audio.getAvailableCommunicationDevices());
        if (device != null) route(device.getId(), true);
    }

    private void scheduleTimeout() {
        timerHandler.removeCallbacks(timeoutCallback);
        alarms.cancel(timeoutAlarm);
        if (!session.timed()) return;
        // Listener alarms need no exact-alarm permission. They live only with this service.
        alarms.setExact(AlarmManager.ELAPSED_REALTIME_WAKEUP, session.at(),
                "BTMicFix auto-stop", timeoutAlarm, timerHandler);
        timerHandler.postDelayed(timeoutCallback, session.remaining(SystemClock.elapsedRealtime()));
    }

    private void checkTimeout() {
        if (hasRequest() && session.expired(SystemClock.elapsedRealtime())) {
            finishSession(getString(R.string.problem_timeout), true);
        }
    }

    private void startKeepalive() {
        if (keepalive != null && keepalive.getPlayState() == AudioTrack.PLAYSTATE_PLAYING) return;
        stopKeepalive();
        final int sampleRate = 16000;
        final int frames = sampleRate;
        AudioTrack track = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setAudioFormat(new AudioFormat.Builder()
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(frames * Short.BYTES)
                .build();
        keepalive = track; // Ensure failure cleanup releases the native platform track.
        short[] silence = new short[frames];
        if (track.write(silence, 0, frames) != frames
                || track.setLoopPoints(0, frames, -1) != AudioTrack.SUCCESS) {
            throw new IllegalStateException("Could not initialize silent voice playback");
        }
        track.play();
        if (track.getPlayState() != AudioTrack.PLAYSTATE_PLAYING) {
            throw new IllegalStateException("Silent voice playback did not start");
        }
    }

    private void stopKeepalive() {
        if (keepalive == null) return;
        AudioTrack track = keepalive;
        keepalive = null;
        try {
            track.stop();
        } catch (IllegalStateException error) {
            Log.w("BTMicFix", "Silent playback already stopped");
        } finally {
            track.release();
        }
    }

    void stopRouting() { stopRouting(null); }

    private void stopRouting(String message) {
        clearAutomatic();
        paused = false;
        finishSession(message, false);
    }

    /** Give the phone its own microphone back, but keep the notification so one tap can resume. */
    void pause() {
        if (!enabled()) return;
        clearAutomatic();
        paused = true;
        finishSession(null, false);
    }

    /** Automatic mode switched off in settings; a session the user started by hand keeps running. */
    void disarm() {
        if (!automaticArmed) return;
        boolean keep = hasRequest() && !automaticSession;
        clearAutomatic();
        if (keep) publish();
        else finishSession(null, false);
    }

    private void clearAutomatic() {
        if (automaticArmed) audio.unregisterAudioRecordingCallback(recordingListener);
        automaticArmed = false;
        automaticPolicy.clear();
        timerHandler.removeCallbacks(idleCallback);
    }

    private void finishSession(String message, boolean blockUntilIdle) {
        if (automaticArmed && blockUntilIdle) automaticPolicy.suppressUntilIdle();
        timerHandler.removeCallbacks(idleCallback);
        releaseRoute();
        problem = message;
        if (foreground && !automaticArmed && !paused) {
            stopForeground(STOP_FOREGROUND_REMOVE);
            foreground = false;
        }
        publish();
        if (!automaticArmed && !paused) stopSelf();
    }

    private void releaseRoute() {
        timerHandler.removeCallbacks(timeoutCallback);
        timerHandler.removeCallbacks(settleCallback);
        alarms.cancel(timeoutAlarm);
        session.clear();
        stopKeepalive();
        if (monitoring && !automaticArmed) {
            audio.unregisterAudioDeviceCallback(deviceListener);
            audio.removeOnCommunicationDeviceChangedListener(routeListener);
            audio.removeOnModeChangedListener(modeListener);
            monitoring = false;
        }
        if (ownsRoute) {
            try {
                audio.clearCommunicationDevice();
            } catch (RuntimeException error) {
                Log.w("BTMicFix", "Route cleanup failed: " + error.getClass().getSimpleName());
            }
        }
        ownsRoute = false;
        requestedId = null;
        requestedName = null;
        automaticSession = false;
    }

    void publish() {
        if (foreground) notifications.notify(NOTIFICATION, notification());
        RoutingTileService.refreshTile(this);
        for (Runnable listener : new ArrayList<>(listeners)) listener.run();
    }

    private Notification notification() {
        RouteState state = new RouteState(this, this);
        Notification.Builder builder = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(paused ? R.drawable.ic_pause : R.drawable.ic_mic)
                .setColor(getColor(state.color()))
                .setContentTitle(state.title(this))
                .setContentText(hasRequest() ? requestedName : state.detail(this))
                .setContentIntent(PendingIntent.getActivity(this, 0,
                        new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE))
                // Android 14 lets users swipe ongoing notifications away; bring the controls back while running.
                .setDeleteIntent(command(4, REFRESH))
                .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
                .setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false)
                .setCategory(Notification.CATEGORY_SERVICE);
        if (hasRequest()) {
            if (state.phase == RoutePhase.LOST) builder.addAction(action(R.drawable.ic_refresh, R.string.reapply, 2, REAPPLY));
            else builder.addAction(action(R.drawable.ic_pause, R.string.pause, 5, PAUSE));
        } else if (paused) builder.addAction(action(R.drawable.ic_play, R.string.resume, 6, START));
        else builder.addAction(action(R.drawable.ic_mic, R.string.enable, 6, START));
        builder.addAction(action(R.drawable.ic_close, R.string.end, 1, STOP));
        if (timed()) {
            builder.setWhen(System.currentTimeMillis() + session.remaining(SystemClock.elapsedRealtime()))
                    .setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true)
                    .addAction(action(R.drawable.ic_timer, R.string.extend_short, 3, EXTEND));
        }
        return builder.build();
    }

    private PendingIntent command(int code, String action) {
        return PendingIntent.getService(this, code,
                new Intent(this, RoutingService.class).setAction(action), PendingIntent.FLAG_IMMUTABLE);
    }

    private Notification.Action action(int icon, int label, int code, String command) {
        return new Notification.Action.Builder(Icon.createWithResource(this, icon),
                getString(label), command(code, command)).build();
    }

    @Override public void onDestroy() {
        listeners.clear();
        if (automaticArmed) audio.unregisterAudioRecordingCallback(recordingListener);
        automaticArmed = false;
        timerHandler.removeCallbacks(idleCallback);
        releaseRoute();
        if (foreground) stopForeground(STOP_FOREGROUND_REMOVE);
        RoutingTileService.refreshTile(this);
        super.onDestroy();
    }
}
