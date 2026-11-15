package com.gathin.tvagent;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * The voice session: a small panel at the bottom of the screen, the remote's mic through the TV's speech service,
 * spoken replies, and the screen reading and actions Claude asks for. Back ends a session.
 */
public class AgentService extends AccessibilityService {
    static final String TAG = "TvAgent";
    static volatile AgentService instance;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private TextToSpeech tts;
    private volatile boolean ttsReady;
    private SpeechRecognizer recognizer;
    private LinearLayout panel;
    private TextView status, detail;
    private volatile boolean running;
    private volatile CompletableFuture<String> pendingListen;

    @Override
    protected void onServiceConnected() {
        instance = this;
        tts = new TextToSpeech(this, s -> ttsReady = s == TextToSpeech.SUCCESS);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) { }

    @Override
    public void onInterrupt() { }

    @Override
    public boolean onUnbind(Intent intent) {
        instance = null;
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        instance = null;
        if (tts != null) tts.shutdown();
        if (recognizer != null) recognizer.destroy();
        worker.shutdownNow();
        super.onDestroy();
    }

    /** Back closes the panel and stops the session instead of reaching the app underneath. */
    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        if (running && event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (event.getAction() == KeyEvent.ACTION_UP) stop();
            return true;
        }
        return false;
    }

    void startSession() {
        if (running) return;
        running = true;
        main.post(() -> show("Listening…", "Say what you'd like to do. Press Back to stop."));
        worker.execute(() -> {
            try {
                new Agent(this).run();
            } catch (Throwable t) {
                Log.e(TAG, "session failed", t);
                if (running) speak("Sorry, something went wrong.");
            } finally {
                running = false;
                main.post(this::hide);
            }
        });
    }

    boolean isRunning() {
        return running;
    }

    void stop() {
        running = false;
        CompletableFuture<String> l = pendingListen;
        if (l != null) l.complete(null);
        main.post(() -> {
            if (recognizer != null) recognizer.cancel();
            if (tts != null) tts.stop();
            hide();
        });
    }

    // ---- panel -------------------------------------------------------------------------------------------

    void showStatus(String title, String text) {
        main.post(() -> show(title, text));
    }

    private void show(String title, String text) {
        if (panel == null) {
            panel = new LinearLayout(this);
            panel.setOrientation(LinearLayout.VERTICAL);
            int pad = dp(20);
            panel.setPadding(pad, dp(14), pad, dp(14));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xE6101826);
            bg.setCornerRadius(dp(24));
            bg.setStroke(dp(1), 0x553B82F6);
            panel.setBackground(bg);
            status = text(20, 0xFF93C5FD);
            detail = text(16, 0xFFE5E7EB);
            panel.addView(status);
            panel.addView(detail);
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(dp(820), WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            lp.y = dp(36);
            getSystemService(WindowManager.class).addView(panel, lp);
        }
        status.setText(title);
        detail.setText(text);
    }

    private void hide() {
        if (panel != null) {
            getSystemService(WindowManager.class).removeView(panel);
            panel = null;
        }
    }

    private TextView text(int sp, int color) {
        TextView t = new TextView(this);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setMaxLines(4);
        return t;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    // ---- voice (called from the worker thread; they block until done) -----------------------------------

    /** Speaks and waits until the TV has finished, so the mic never hears the TV's own voice. */
    void speak(String text) {
        if (!running || text == null || text.isEmpty()) return;
        showStatus("TV Agent", text);
        if (!ttsReady) return;
        CompletableFuture<Void> done = new CompletableFuture<>();
        String id = "u" + System.nanoTime();
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override public void onStart(String u) { }
            @Override public void onDone(String u) { done.complete(null); }
            @Override public void onError(String u) { done.complete(null); }
        });
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, id);
        try {
            done.get(60, TimeUnit.SECONDS);
        } catch (Exception ignored) { }
    }

    /** One utterance from the remote's mic, or null for silence, an error or a stopped session. */
    String listen() {
        if (!running) return null;
        CompletableFuture<String> result = new CompletableFuture<>();
        pendingListen = result;
        main.post(() -> {
            show("Listening…", "Speak now");
            if (recognizer == null) recognizer = SpeechRecognizer.createSpeechRecognizer(this);
            recognizer.setRecognitionListener(new RecognitionListener() {
                @Override public void onReadyForSpeech(Bundle b) { }
                @Override public void onBeginningOfSpeech() { }
                @Override public void onRmsChanged(float v) { }
                @Override public void onBufferReceived(byte[] b) { }
                @Override public void onEndOfSpeech() { show("Thinking…", ""); }
                @Override public void onEvent(int t, Bundle b) { }
                @Override public void onError(int error) {
                    Log.i(TAG, "speech error " + error);
                    result.complete(null);
                }
                @Override public void onPartialResults(Bundle b) {
                    String s = first(b);
                    if (s != null) show("Listening…", s);
                }
                @Override public void onResults(Bundle b) { result.complete(first(b)); }
            });
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag());
            i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
            i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName());
            recognizer.startListening(i);
        });
        try {
            String s = result.get(20, TimeUnit.SECONDS);
            if (s != null) showStatus("You said", s);
            return s;
        } catch (Exception e) {
            main.post(() -> { if (recognizer != null) recognizer.cancel(); });
            return null;
        } finally {
            pendingListen = null;
        }
    }

    private static String first(Bundle b) {
        ArrayList<String> r = b == null ? null : b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        return r == null || r.isEmpty() || r.get(0).trim().isEmpty() ? null : r.get(0).trim();
    }

    /** Adjusts the TV volume (with its on-screen bar) and says where it ended up. */
    String volume(int direction, int steps) {
        android.media.AudioManager am = getSystemService(android.media.AudioManager.class);
        for (int k = 0; k < steps; k++) {
            am.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC, direction, android.media.AudioManager.FLAG_SHOW_UI);
        }
        if (direction == android.media.AudioManager.ADJUST_MUTE) return "Muted.";
        return "Volume " + am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) + " of "
                + am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC) + ".";
    }

    /** Runs on the main thread and waits, for accessibility actions that must not race the UI. */
    <T> T onMain(java.util.concurrent.Callable<T> c) {
        CompletableFuture<T> f = new CompletableFuture<>();
        main.post(() -> {
            try {
                f.complete(c.call());
            } catch (Exception e) {
                f.completeExceptionally(e);
            }
        });
        try {
            return f.get(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
