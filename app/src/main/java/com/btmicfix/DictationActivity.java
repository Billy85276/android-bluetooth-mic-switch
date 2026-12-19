package com.btmicfix;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

/** A ready-focused text box, so a dictation app's floating button appears without opening another app. */
public final class DictationActivity extends RouteActivity {
    private EditText text;
    private SharedPreferences drafts;
    private RouteState state;
    private boolean started;

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        started = savedInstanceState != null;
        setContentView(R.layout.dictation);
        applyInsets(findViewById(R.id.root));
        drafts = getSharedPreferences("dictation", MODE_PRIVATE);
        text = findViewById(R.id.text);
        if (savedInstanceState == null) {
            text.setText(drafts.getString("draft", ""));
            text.setSelection(text.length());
        }
        text.requestFocus();
        findViewById(R.id.back).setOnClickListener(view -> finish());
        findViewById(R.id.mic_state).setOnClickListener(view -> { if (state != null) act(state); });
        findViewById(R.id.copy).setOnClickListener(view -> copy());
        findViewById(R.id.share).setOnClickListener(view -> {
            if (empty()) return;
            startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, text.getText().toString()), null));
        });
        findViewById(R.id.clear).setOnClickListener(view -> text.setText(""));
    }

    private boolean empty() {
        if (text.length() > 0) return false;
        Toast.makeText(this, R.string.nothing_yet, Toast.LENGTH_SHORT).show();
        return true;
    }

    private void copy() {
        if (empty()) return;
        getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("", text.getText().toString()));
        // Android 13 and newer show their own confirmation.
        if (Build.VERSION.SDK_INT < 33) Toast.makeText(this, R.string.copied, Toast.LENGTH_SHORT).show();
    }

    @Override void render(RouteState current) {
        state = current;
        if (!started && (current.phase.canStart() || current.phase.routing())) {
            started = true;
            if (!current.phase.routing()) enable(null);
        }
        TextView chip = findViewById(R.id.mic_state);
        chip.setBackgroundTintList(tint(current.color()));
        setText(chip, current.title(this));
    }

    @Override protected void onPause() {
        drafts.edit().putString("draft", text.getText().toString()).apply();
        super.onPause();
    }
}
