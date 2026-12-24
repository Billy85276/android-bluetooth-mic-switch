package com.btmicfix;

// Modified in 藍牙麥克風切換 1.1.0 from Bluetooth Mic Router 1.0.0. See NOTICE.
// Locally hardened replacement: public audio APIs only; nonexported worker service.
import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHeadset;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioPlaybackConfiguration;
import android.media.AudioTrack;
import android.media.AudioRecordingConfiguration;
import android.media.MediaRecorder;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;
import android.util.Log;
import android.view.KeyEvent;
import android.view.View;
import android.widget.RemoteViews;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import java.util.List;

public final class RoutingService extends Service {
    static final String START = "com.btmicfix.local.START";
    static final String STOP = "com.btmicfix.local.STOP";
    static final String REAPPLY = "com.btmicfix.local.REAPPLY";
    /** From the headset-connected receiver or an automation app: may wait briefly for the headset. */
    static final String START_WHEN_READY = "com.btmicfix.local.START_WHEN_READY";
    static final String PAUSE = "com.btmicfix.local.PAUSE";
    /** Ends a pause: smart mode goes back to standby without taking the headset or stopping the music. */
    static final String RESUME = "com.btmicfix.local.RESUME";
    static final String REFRESH = "com.btmicfix.local.REFRESH";
    static final String DEVICE_ID = "device_id";
    static final String DEVICE_NAME = "device_name";
    static final String CHANNEL = "manual_routing";
    private static final int NOTIFICATION = 1;
    private static final long SETTLE_MS = 4_000;
    /** After a tap the headset microphone is ready at once and waits this long for a recording to start. */
    private static final long READY_MS = 20_000;
    /** Long enough for a dictation app to restart its recorder, short enough to get the music back. */
    private static final long IDLE_MS = 2_500;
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
    private final Runnable settleCallback = () -> {
        scheduleRecovery();
        publish();
    };
    private final Set<Runnable> listeners = new HashSet<>();
    private final Handler timerHandler = new Handler(Looper.getMainLooper());
    private static final long WAIT_MS = 60_000;
    private static final long RECOVER_MS = 1_500;
    private static final int MAX_RECOVERIES = 3;
    private boolean waiting;
    private String waitingFor;      // null: any headset
    private int recoveries;
    private final Runnable waitOver = () -> {
        if (waiting) stopRouting(getString(R.string.problem_wait));
    };
    private final Runnable recover = this::recoverRoute;
    private boolean automaticArmed;
    private boolean automaticSession;
    private long readyUntil;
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
            device -> {
                scheduleRecovery();
                publish();
            };
    private final AudioManager.OnModeChangedListener modeListener = this::modeChangedTo;
    /** Internet call apps may ring without changing the audio mode; the ringtone itself still shows it. */
    private final AudioManager.AudioPlaybackCallback ringListener = new AudioManager.AudioPlaybackCallback() {
        @Override public void onPlaybackConfigChanged(List<AudioPlaybackConfiguration> configs) {
            boolean before = ringing;
            readRinging(configs);
            if (ringing != before) callChanged();
        }
    };
    private boolean ringing;
    private boolean called;
    /** Always-on mode during a call: switched off, but to be switched on again afterwards. */
    private boolean suspended;

    private void readRinging(List<AudioPlaybackConfiguration> configs) {
        ringing = false;
        for (AudioPlaybackConfiguration config : configs) {
            if (config.getAudioAttributes().getUsage() == AudioAttributes.USAGE_NOTIFICATION_RINGTONE) ringing = true;
        }
    }

    /** A phone or internet call is ringing or running. It decides alone which microphone and speaker to use. */
    private boolean inCall() { return ringing || audio.getMode() != AudioManager.MODE_NORMAL; }

    private void modeChangedTo(int mode) {
        if (borrowedMode && !borrowedLeft && mode == AudioManager.MODE_RINGTONE) {
            // Only this event confirms the new owner, getMode() runs ahead of it. The Bluetooth part follows just behind.
            timerHandler.removeCallbacks(leave);
            timerHandler.postDelayed(leave, OWNER_MS);
        } else callChanged();
    }

    private void callChanged() {
        timerHandler.removeCallbacks(afterCall);
        if (!inCall()) {
            if (called) timerHandler.postDelayed(afterCall, RECOVER_MS);
            scheduleRecovery();
            publish();
            return;
        }
        called = true;
        if (borrowedMode) return;
        boolean internetCall = audio.getMode() == AudioManager.MODE_IN_COMMUNICATION;
        if (!internetCall && hasRequest()) {
            // Android closes the link itself for a phone call. An app that rings like a phone leaves it stuck too,
            // but that can only be told apart once its call begins.
            leftRinging = true;
            leaveToCall();
        } else if (!hasRequest() && !(internetCall && leftRinging && onHeadset())) {
            publish();
        } else {
            // Once another app owns the audio mode, Android ignores that this app lets go, and the call stays stuck
            // on the headset. Own the mode for a moment, let go, and hand it back. Asking for the mode that is
            // already set would not change the owner. Never done outside a call: dictation apps would refuse to start.
            borrowedMode = true;
            borrowedLeft = false;
            audio.setMode(AudioManager.MODE_RINGTONE);
            timerHandler.postDelayed(leave, OWNER_LIMIT_MS);
        }
    }

    private static final long OWNER_MS = 150;
    private static final long OWNER_LIMIT_MS = 1_000;
    private boolean borrowedMode;
    private final Runnable returnMode = this::returnMode;
    private final Runnable leave = this::leaveBorrowed;

    private boolean borrowedLeft;
    private boolean leftRinging;

    private boolean onHeadset() {
        AudioDeviceInfo device = audio.getCommunicationDevice();
        return device != null && device.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_SCO;
    }

    private void leaveBorrowed() {
        borrowedLeft = true;
        leftRinging = false;
        if (hasRequest()) {
            leaveToCall();
        } else if (onHeadset()) {
            // Let go a second time, now as the owner. If the call app chose the headset, its choice is applied again.
            audio.setCommunicationDevice(audio.getCommunicationDevice());
            audio.clearCommunicationDevice();
        }
        timerHandler.postDelayed(returnMode, OWNER_MS);
    }

    private void returnMode() {
        timerHandler.removeCallbacks(leave);
        timerHandler.removeCallbacks(returnMode);
        if (borrowedMode) audio.setMode(AudioManager.MODE_NORMAL);
        borrowedMode = false;
    }

    private void leaveToCall() {
        if (automaticSession) finishSession(null, true);
        else suspend();
    }

    private void suspend() {
        suspended = true;
        releaseRoute();
        monitorDevices();
        publish();
    }

    /** Waits a moment, because ringing ends just before the call itself begins. */
    private final Runnable afterCall = () -> {
        if (inCall()) return;
        called = false;
        leftRinging = false;
        if (suspended) {
            AudioDeviceInfo device = new RoutingSettings(this).pick(audio.getAvailableCommunicationDevices());
            if (device != null) start(device.getId());
            else waitForHeadset(new RoutingSettings(this).lastUsedName());
        }
        publish();
    };

    /** Younger links may still be the end of someone else's call. */
    private static final long LINKED_MS = 1_500;
    private static final long REOPEN_MS = 4_000;
    private long linkedAt;
    private long droppedAt;
    /**
     * While its microphone is on, a headset believes it is in a call, so its play/pause button means "hang up".
     * Android hides that press and opens the link again at once; the short gap is all there is to see.
     */
    private final BroadcastReceiver linkListener = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            int state = intent.getIntExtra(AudioManager.EXTRA_SCO_AUDIO_STATE, AudioManager.SCO_AUDIO_STATE_ERROR);
            long now = SystemClock.elapsedRealtime();
            if (state == AudioManager.SCO_AUDIO_STATE_CONNECTED) {
                linkedAt = now;
                boolean reopened = droppedAt != 0 && now - droppedAt < REOPEN_MS;
                droppedAt = 0;
                if (reopened) headsetPressed();
            } else if (state == AudioManager.SCO_AUDIO_STATE_DISCONNECTED && !isInitialStickyBroadcast()) {
                // A lost headset does not come back like this, and a call shows itself before the link returns.
                droppedAt = linkedAt != 0 && hasRequest() && now - routedAt > LINKED_MS ? now : 0;
                linkedAt = 0;
            }
        }
    };

    private void headsetPressed() {
        if (!hasRequest() || inCall()) return;
        Log.i("BTMicFix", "Headset button");
        // Do what the button would have done without this app.
        if (audio.isMusicActive()) mediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE);
        else if (!automaticSession && audio.getActiveRecordingConfigurations().isEmpty()) {
            mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY);
        }
        // Music this app had paused continues as soon as the headset is free.
        if (automaticSession) finishSession(null, true);
    }

    private void mediaKey(int code) {
        audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code));
        audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
    }
    private final AudioDeviceCallback deviceListener = new AudioDeviceCallback() {
        @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] removed) {
            if (automaticArmed && new RouteState(RoutingService.this, RoutingService.this).headsets.isEmpty()) {
                // Standby belongs to a connected headset: end it unless the headset returns soon.
                releaseRoute();
                waitForHeadset(new RoutingSettings(RoutingService.this).lastUsedName());
                return;
            }
            if (requestedId == null) return;
            for (AudioDeviceInfo device : removed) {
                if (device.getId() == requestedId) {
                    // Keep the user's choice through a short dropout, then give up.
                    String name = requestedName;
                    boolean standby = automaticArmed;
                    releaseRoute();
                    if (standby) publish();
                    else waitForHeadset(name);
                    return;
                }
            }
            publish();
        }
        @Override public void onAudioDevicesAdded(AudioDeviceInfo[] added) {
            if (waiting) tryWaitingHeadset();
            if (automaticArmed) readRecordingState();
            publish();
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        audio = getSystemService(AudioManager.class);
        notifications = getSystemService(NotificationManager.class);
        NotificationChannel channel = new NotificationChannel(
                CHANNEL, getString(R.string.channel_name), NotificationManager.IMPORTANCE_LOW);
        channel.setDescription(getString(R.string.channel_detail));
        channel.setShowBadge(false);
        notifications.createNotificationChannel(channel);
        openHeadsetProfile();
    }

    private BluetoothHeadset profile;
    private void openHeadsetProfile() {
        BluetoothManager manager = getSystemService(BluetoothManager.class);
        if (profile != null || manager == null || manager.getAdapter() == null) return;
        manager.getAdapter().getProfileProxy(this, new BluetoothProfile.ServiceListener() {
            @Override public void onServiceConnected(int id, BluetoothProfile proxy) {
                profile = (BluetoothHeadset) proxy;
                publish();
            }
            @Override public void onServiceDisconnected(int id) { profile = null; }
        }, BluetoothProfile.HEADSET);
    }

    /** Android offers one classic headset microphone at a time; these are connected but not the offered one. */
    List<String> otherHeadsets(List<AudioDeviceInfo> offered) {
        List<String> names = new ArrayList<>();
        if (profile == null || checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                != PackageManager.PERMISSION_GRANTED) return names;
        Set<String> known = new HashSet<>();
        for (AudioDeviceInfo device : offered) known.add(name(device));
        for (BluetoothDevice device : profile.getConnectedDevices()) {
            String name = device.getName();
            if (name != null && known.add(name)) names.add(name);
        }
        return names;
    }

    @Override public IBinder onBind(Intent intent) { return binder; }
    @Override public boolean onUnbind(Intent intent) {
        return false;
    }

    void addListener(Runnable listener) { listeners.add(listener); }
    void removeListener(Runnable listener) { listeners.remove(listener); }
    boolean hasRequest() { return requestedId != null; }
    boolean enabled() { return automaticArmed || waiting || suspended || hasRequest(); }
    /** Enabled, but a call has the headset to itself for now. */
    boolean yielding() { return (automaticArmed || suspended) && inCall(); }
    boolean waiting() { return waiting; }
    boolean automatic() { return automaticArmed; }
    /** In use for one recording: the normal sound returns by itself afterwards. */
    boolean returnsByItself() { return automaticSession; }
    boolean routeMatches() {
        AudioDeviceInfo selected = audio.getCommunicationDevice();
        return hasRequest() && selected != null && selected.getId() == requestedId;
    }

    boolean paused() { return paused; }
    boolean settling() { return hasRequest() && SystemClock.elapsedRealtime() - routedAt < SETTLE_MS; }
    String headsetName() { return waiting ? waitingFor : requestedName; }
    int requestedId() { return requestedId == null ? -1 : requestedId; }
    /** Why the last request failed or ended, in the user's words. Null when nothing went wrong. */
    String problem() { return problem; }

    /** Technical values for advanced mode only. */
    String diagnostics() {
        AudioDeviceInfo selected = audio.getCommunicationDevice();
        boolean playing = keepalive != null && keepalive.getPlayState() == AudioTrack.PLAYSTATE_PLAYING;
        return getString(R.string.diagnostics,
                selected == null ? getString(R.string.none) : name(selected) + " (" + profile(selected) + ")",
                audio.getMode(),
                getString(playing ? R.string.on : R.string.off),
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
        if (START_WHEN_READY.equals(intent.getAction())) {
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                stopRouting(getString(R.string.detail_permission));
            } else {
                String name = intent.getStringExtra(DEVICE_NAME);
                if (paused && name != null) {
                    // The user paused on purpose. A headset that merely reconnects must not undo that.
                    prepareForeground();
                    return START_NOT_STICKY;
                }
                // A tap on an icon names no headset: if one is connected, be ready to speak right now.
                AudioDeviceInfo connected = name != null ? null
                        : new RoutingSettings(this).pick(audio.getAvailableCommunicationDevices());
                if (connected != null) {
                    if (prepareForeground()) start(connected.getId());
                } else if (enabled()) prepareForeground(); // Answers startForegroundService, changes nothing.
                else waitForHeadset(name);
            }
            return START_NOT_STICKY;
        }
        boolean reapply = REAPPLY.equals(intent.getAction());
        boolean resume = RESUME.equals(intent.getAction());
        if (!START.equals(intent.getAction()) && !reapply && !resume) {
            if (!enabled() && !paused) stopSelf();
            return START_NOT_STICKY;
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
        if (resume && settings.smart()) {
            // Standby needs no headset yet; it switches over once one is connected and something records.
            if (armAutomatic() && inCall()) callChanged();
            return START_NOT_STICKY;
        }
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
                        : R.string.problem_choose), false);
                return START_NOT_STICKY;
            }
            id = device.getId();
        }
        if (reapply) route(id, automaticSession);
        else start(id);
        return START_NOT_STICKY;
    }

    /** The user wants to speak now. Smart mode gives the normal sound back after the recording. */
    private void start(int id) {
        stopWaiting();
        if (!new RoutingSettings(this).smart()) {
            clearAutomatic();
            if (inCall()) {
                paused = false;
                called = true;
                suspend();
                return;
            }
            route(id, false);
            MusicPause.release();
            return;
        }
        suspended = false;
        readyUntil = SystemClock.elapsedRealtime() + READY_MS;
        if (!armAutomatic()) return;
        if (inCall()) callChanged();
        else if (route(id, true)) readRecordingState();
    }

    /** Applies a changed setting to a running session at once. */
    void modeChanged() {
        if (waiting || !enabled()) return;
        if (!new RoutingSettings(this).smart()) {
            AudioDeviceInfo device = new RoutingSettings(this).pick(audio.getAvailableCommunicationDevices());
            if (device != null) start(device.getId());
        } else if (!automaticArmed) {
            readyUntil = 0;
            automaticSession = hasRequest();
            armAutomatic();
        }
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
        AudioDeviceInfo target = null;
        for (AudioDeviceInfo device : audio.getAvailableCommunicationDevices()) {
            if (device.getId() == id && isHeadset(device)) { target = device; break; }
        }
        if (target == null) {
            finishSession(getString(R.string.problem_no_headset), true);
            return false;
        }

        try {
            // Before the route changes, so nothing plays aloud.
            if (automaticRequest && automaticPolicy.recording()) MusicPause.holdIfStillPlaying(this);
            else if (automaticRequest) MusicPause.hold(this);
            if (!ownsRoute) {
                // Never override a call or another app's communication session.
                if (inCall()) {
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
            suspended = false;
            stopWaiting();
            problem = null;
            routedAt = SystemClock.elapsedRealtime();
            new RoutingSettings(this).lastUsed(target);
            automaticSession = automaticRequest;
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
        audio.registerAudioPlaybackCallback(ringListener, timerHandler);
        readRinging(audio.getActivePlaybackConfigurations());
        registerReceiver(linkListener, new IntentFilter(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED));
        monitoring = true;
    }

    /** Uses a matching headset now, or waits up to a minute for it. Never waits without the notification. */
    private void waitForHeadset(String name) {
        if (!prepareForeground()) return;
        clearAutomatic();
        paused = false;
        suspended = false;
        problem = null;
        waiting = true;
        waitingFor = name;
        monitorDevices();
        timerHandler.removeCallbacks(waitOver);
        timerHandler.postDelayed(waitOver, WAIT_MS);
        tryWaitingHeadset();
        publish();
    }

    private void tryWaitingHeadset() {
        List<AudioDeviceInfo> matches = new ArrayList<>();
        for (AudioDeviceInfo device : audio.getAvailableCommunicationDevices()) {
            if (waitingFor == null || waitingFor.equals(name(device))) matches.add(device);
        }
        AudioDeviceInfo device = new RoutingSettings(this).pick(matches);
        if (device == null) return;
        stopWaiting();
        if (new RoutingSettings(this).smart()) armAutomatic();
        else start(device.getId());
    }

    private void stopWaiting() {
        waiting = false;
        waitingFor = null;
        timerHandler.removeCallbacks(waitOver);
    }

    /** Enabled stays enabled: put the route back after a call or another app changed it, a few times at most. */
    private void scheduleRecovery() {
        timerHandler.removeCallbacks(recover);
        if (hasRequest() && !routeMatches()) timerHandler.postDelayed(recover, RECOVER_MS);
    }

    private void recoverRoute() {
        if (!hasRequest() || routeMatches() || inCall()) return;
        if (SystemClock.elapsedRealtime() - routedAt > WAIT_MS) recoveries = 0;
        if (recoveries++ < MAX_RECOVERIES) route(requestedId, automaticSession);
    }

    private boolean armAutomatic() {
        if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            stopRouting(getString(R.string.detail_permission));
            return false;
        }
        if (!prepareForeground()) return false;
        try {
            if (!automaticArmed) {
                audio.registerAudioRecordingCallback(recordingListener, timerHandler);
                automaticArmed = true;
            }
            monitorDevices();
            paused = false;
            readRecordingState();
            publish();
            return true;
        } catch (RuntimeException error) {
            stopRouting(getString(R.string.problem_automatic));
            return false;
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
        // A call also records. Leave that recording alone, even if it outlives the call by a moment.
        if (inCall()) automaticPolicy.suppressUntilIdle();
        timerHandler.removeCallbacks(idleCallback);
        if (!recording) {
            // Allow brief recording restarts and route reconfigurations without flapping the headset.
            if (automaticSession) {
                MusicPause.hold(this); // The dictation app has just let the music go; the headset is not back yet.
                timerHandler.postDelayed(idleCallback,
                        Math.max(IDLE_MS, readyUntil - SystemClock.elapsedRealtime()));
            }
            return;
        }
        readyUntil = 0;
        if (hasRequest() || !automaticPolicy.mayStart()) return;
        AudioDeviceInfo device = new RoutingSettings(this).pick(audio.getAvailableCommunicationDevices());
        if (device != null) route(device.getId(), true);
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
        stopWaiting();
        paused = false;
        suspended = false;
        finishSession(message, false);
    }

    /** Give the phone its own microphone back, but keep the notification so one tap can resume. */
    void pause() {
        if (!enabled()) return;
        clearAutomatic();
        stopWaiting();
        suspended = false;
        paused = true;
        finishSession(null, false);
    }

    private void clearAutomatic() {
        if (automaticArmed) audio.unregisterAudioRecordingCallback(recordingListener);
        automaticArmed = false;
        automaticPolicy.clear();
        readyUntil = 0;
        timerHandler.removeCallbacks(idleCallback);
    }

    private void finishSession(String message, boolean blockUntilIdle) {
        if (automaticArmed && blockUntilIdle) automaticPolicy.suppressUntilIdle();
        timerHandler.removeCallbacks(idleCallback);
        releaseRoute();
        problem = message;
        if (foreground && !enabled() && !paused) {
            stopForeground(STOP_FOREGROUND_REMOVE);
            foreground = false;
        }
        publish();
        if (!enabled() && !paused) {
            // Android may freeze the app right after its service ends, so stay until the music is back.
            timerHandler.removeCallbacks(stopWhenIdle);
            timerHandler.postDelayed(stopWhenIdle, MusicPause.RETURN_MS + 100);
        }
    }

    private final Runnable stopWhenIdle = () -> {
        if (!enabled() && !paused) stopSelf();
    };

    private void releaseRoute() {
        timerHandler.removeCallbacks(recover);
        timerHandler.removeCallbacks(settleCallback);
        linkedAt = 0;
        droppedAt = 0;
        MusicPause.release();
        stopKeepalive();
        if (monitoring && !automaticArmed && !waiting && !suspended) {
            audio.unregisterAudioDeviceCallback(deviceListener);
            audio.removeOnCommunicationDeviceChangedListener(routeListener);
            audio.removeOnModeChangedListener(modeListener);
            audio.unregisterAudioPlaybackCallback(ringListener);
            unregisterReceiver(linkListener);
            timerHandler.removeCallbacks(afterCall);
            ringing = false;
            called = false;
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
        if (foreground) {
            notifications.notify(NOTIFICATION, notification());
            timerHandler.removeCallbacks(checkChip);
            if (usesChip(new RouteState(this, this))) timerHandler.postDelayed(checkChip, CHIP_CHECK_MS);
        }
        RoutingTileService.refreshTile(this);
        for (Runnable listener : new ArrayList<>(listeners)) listener.run();
    }

    private static final long CHIP_CHECK_MS = 700;
    private static boolean chipRefused;
    /** Without the chip the folded buttons are more useful, so go back to them if Android did not accept it. */
    private final Runnable checkChip = () -> {
        for (StatusBarNotification shown : notifications.getActiveNotifications()) {
            if (shown.getId() != NOTIFICATION || StatusChip.accepted(shown.getNotification())
                    || !usesChip(new RouteState(this, this))) continue;
            chipRefused = true;
            publish();
            return;
        }
    };

    private boolean usesChip(RouteState state) {
        return state.phase.routing() && !chipRefused && StatusChip.supported()
                && new RoutingSettings(this).statusChip();
    }

    /** The setting was changed: ask Android again. */
    void chipChanged() {
        chipRefused = false;
        publish();
    }

    private Notification notification() {
        RouteState state = new RouteState(this, this);
        Notification.Builder builder = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(paused ? R.drawable.ic_pause : R.drawable.ic_mic)
                .setColor(getColor(state.color()))
                .setContentTitle(state.title(this))
                .setContentText(state.device(this))
                .setContentIntent(PendingIntent.getActivity(this, 0,
                        new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE))
                // Android 14 lets users swipe ongoing notifications away; bring the controls back while running.
                .setDeleteIntent(command(4, REFRESH))
                .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
                .setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false)
                .setCategory(Notification.CATEGORY_SERVICE);
        // Android shows the status-bar chip only for its own layout, so the two cannot be combined.
        if (usesChip(state)) {
            builder.setColor(getColor(R.color.status_blue)).addExtras(StatusChip.extras(this));
        } else {
            builder.setStyle(new Notification.DecoratedCustomViewStyle()).setCustomContentView(compact(state));
        }
        if (hasRequest()) {
            if (state.phase == RoutePhase.LOST) builder.addAction(action(R.drawable.ic_refresh, R.string.reapply, 2, REAPPLY));
            else builder.addAction(action(R.drawable.ic_pause, R.string.pause, 5, PAUSE));
        } else if (paused) builder.addAction(action(R.drawable.ic_play, R.string.resume, 7, RESUME));
        else if (automaticArmed && !yielding()) {
            builder.addAction(action(R.drawable.ic_pause, R.string.pause, 5, PAUSE));
            builder.addAction(action(R.drawable.ic_mic, R.string.prepare, 6, START));
        } else if (!waiting && !yielding()) builder.addAction(action(R.drawable.ic_mic, R.string.enable, 6, START));
        builder.addAction(action(R.drawable.ic_close, R.string.end, 1, STOP));
        return builder.build();
    }

    /** Two lines and the buttons in the folded notification, so nothing has to be pulled open first. */
    private RemoteViews compact(RouteState state) {
        RemoteViews view = new RemoteViews(getPackageName(), R.layout.notification);
        view.setTextViewText(R.id.notice_title, state.title(this));
        view.setTextViewText(R.id.notice_device, state.device(this));
        boolean lost = state.phase == RoutePhase.LOST;
        // Standby is switched on too: it takes over every recording, so its button must be able to pause that.
        boolean running = (hasRequest() || automaticArmed) && !lost;
        int label = running ? R.string.pause : lost ? R.string.reapply : paused ? R.string.resume : R.string.enable;
        view.setImageViewResource(R.id.notice_toggle, running ? R.drawable.ic_pause
                : lost ? R.drawable.ic_refresh : R.drawable.ic_play);
        view.setContentDescription(R.id.notice_toggle, getString(label));
        view.setOnClickPendingIntent(R.id.notice_toggle, running ? command(5, PAUSE)
                : lost ? command(2, REAPPLY) : paused ? command(7, RESUME) : command(6, START));
        view.setViewVisibility(R.id.notice_toggle, waiting || yielding() ? View.GONE : View.VISIBLE);
        view.setOnClickPendingIntent(R.id.notice_end, command(1, STOP));
        // Theme attributes resolve to the light theme here, so name the light and dark colors explicitly.
        int ink = getColor(R.color.notice_day), paper = getColor(R.color.text);
        for (int text : new int[]{R.id.notice_title, R.id.notice_device}) {
            view.setColorInt(text, "setTextColor", ink, paper);
        }
        for (int icon : new int[]{R.id.notice_toggle, R.id.notice_end}) {
            view.setColorInt(icon, "setColorFilter", ink, paper);
        }
        return view;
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
        if (profile != null) {
            getSystemService(BluetoothManager.class).getAdapter().closeProfileProxy(BluetoothProfile.HEADSET, profile);
            profile = null;
        }
        if (automaticArmed) audio.unregisterAudioRecordingCallback(recordingListener);
        automaticArmed = false;
        timerHandler.removeCallbacks(idleCallback);
        timerHandler.removeCallbacks(checkChip);
        stopWaiting();
        suspended = false;
        timerHandler.removeCallbacks(stopWhenIdle);
        releaseRoute();
        returnMode();
        MusicPause.releaseNow();
        if (foreground) stopForeground(STOP_FOREGROUND_REMOVE);
        RoutingTileService.refreshTile(this);
        super.onDestroy();
    }
}
