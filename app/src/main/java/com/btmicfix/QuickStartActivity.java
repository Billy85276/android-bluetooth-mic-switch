package com.btmicfix;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;

/** Small panel opened by the home-screen icon: starts at once, or says what is missing and offers the fix. */
public final class QuickStartActivity extends RouteActivity {
    private static final long CLOSE_AFTER_MS = 6_000;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable close = this::finish;
    private boolean started;
    private boolean closing;
    private RouteState state;

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.quick);
        View root = findViewById(R.id.root);
        applyInsets(root);
        root.setOnClickListener(view -> finish());
        findViewById(R.id.primary).setOnClickListener(view -> {
            if (state == null) return;
            if (state.phase.routing()) {
                startActivity(new Intent(this, DictationActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                finish();
            } else act(state);
        });
        findViewById(R.id.toggle).setOnClickListener(view -> { if (state != null) act(state); });
        findViewById(R.id.end).setOnClickListener(view -> {
            if (service != null) service.stopRouting();
            finish();
        });
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        started = false; // The icon was tapped again while the panel was still open.
    }

    @Override void render(RouteState current) {
        state = current;
        // Starts once, including right after the user turns on Bluetooth or the headset connects.
        if (!started && current.phase.canStart()) {
            started = true;
            enable(null);
        } else if (current.phase.routing()) started = true;
        ImageView hero = findViewById(R.id.hero);
        hero.setBackgroundTintList(tint(current.color()));
        hero.setImageResource(current.icon());
        setText(findViewById(R.id.hero_title), current.title(this));
        setText(findViewById(R.id.hero_detail), current.detail(this));
        boolean routing = current.phase.routing();
        setText(findViewById(R.id.primary), getString(routing ? R.string.dictate : current.actionLabel()));
        findViewById(R.id.toggle).setVisibility(routing ? View.VISIBLE : View.GONE);
        Button end = findViewById(R.id.end);
        setText(end, getString(service.enabled() || service.paused() ? R.string.end : R.string.close));
        if (current.phase == RoutePhase.ACTIVE && !closing) {
            closing = true;
            handler.postDelayed(close, CLOSE_AFTER_MS);
        }
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        handler.removeCallbacks(close); // Someone is using the panel: leave it open.
        return super.dispatchTouchEvent(event);
    }

    @Override protected void onDestroy() {
        handler.removeCallbacks(close);
        super.onDestroy();
    }
}
