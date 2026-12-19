package com.btmicfix;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;

/**
 * Asks whatever is playing to pause while the headset is a microphone, and lets it continue afterwards.
 * This is Android's normal audio focus: the player itself pauses and resumes, as it does for navigation prompts.
 */
final class MusicPause {
    /** The headset needs about a second to return to music; continuing earlier would play on the phone speaker. */
    static final long RETURN_MS = 1_200;
    /** A dictation app that pauses music itself does so before it records; give the player time to react. */
    private static final long LOOK_MS = 400;
    private static final Handler HANDLER = new Handler(Looper.getMainLooper());
    private static AudioFocusRequest held;
    private static final Runnable GIVE_BACK = MusicPause::giveBack;
    private static final Runnable LOOK = MusicPause::look;
    private static AudioManager audio;

    private MusicPause() { }

    /** Nobody is recording: pause the music now, or keep it paused until the headset is ready for it again. */
    static void hold(Context context) {
        prepare(context);
        request();
    }

    /** Someone is recording. Taking the focus from that app could stop it, so step in only if music still plays. */
    static void holdIfStillPlaying(Context context) {
        prepare(context);
        HANDLER.postDelayed(LOOK, LOOK_MS);
    }

    private static void look() {
        if (audio.isMusicActive()) request();
    }

    private static void prepare(Context context) {
        HANDLER.removeCallbacks(GIVE_BACK);
        HANDLER.removeCallbacks(LOOK);
        audio = context.getApplicationContext().getSystemService(AudioManager.class);
    }

    private static void request() {
        if (held != null) return;
        AudioFocusRequest request = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setOnAudioFocusChangeListener(change -> { }, HANDLER).build();
        if (audio.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) held = request;
    }

    static void release() {
        HANDLER.removeCallbacks(GIVE_BACK);
        HANDLER.removeCallbacks(LOOK);
        if (held != null) HANDLER.postDelayed(GIVE_BACK, RETURN_MS);
    }

    /** The process may be frozen from now on, and then nothing delayed would run. */
    static void releaseNow() {
        HANDLER.removeCallbacks(GIVE_BACK);
        HANDLER.removeCallbacks(LOOK);
        giveBack();
    }

    private static void giveBack() {
        if (held != null) audio.abandonAudioFocusRequest(held);
        held = null;
    }
}
