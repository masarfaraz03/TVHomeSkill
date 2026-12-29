package com.askai.tv;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import java.util.Locale;

/** Reads answers aloud, sentence by sentence as they arrive. Silent while anything else plays (the Azaan above all), and stops when something starts. */
final class Voice {
    private final AudioManager am;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AudioFocusRequest focus;
    private final TextToSpeech tts;
    private boolean ready, holding, skip, blocked;
    private int waiting;
    private final StringBuilder rest = new StringBuilder();
    Runnable onBlocked = () -> { };

    Voice(Context c) {
        am = c.getSystemService(AudioManager.class);
        AudioAttributes a = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(a)
                .setOnAudioFocusChangeListener(x -> { if (x < 0) stop(); }, main).build();
        tts = new TextToSpeech(c, s -> main.post(() -> { ready = s == TextToSpeech.SUCCESS; pump(false); }));
        tts.setAudioAttributes(a);
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override public void onStart(String id) { }
            @Override public void onDone(String id) { main.post(Voice.this::one); }
            @Override public void onError(String id) { main.post(Voice.this::one); }
            @Override public void onStop(String id, boolean cut) { main.post(Voice.this::one); }
        });
    }

    private void one() {
        waiting = Math.max(0, waiting - 1);
        if (waiting == 0) release();
    }

    private void release() {
        if (holding) am.abandonAudioFocusRequest(focus);
        holding = false;
    }

    /** A new answer begins. */
    void begin(boolean aloud) {
        stop();
        skip = !aloud;
        blocked = false;
    }

    void more(String s) {
        if (skip) return;
        rest.append(s);
        pump(false);
    }

    void end() { if (!skip) pump(true); }

    private void pump(boolean all) {
        if (!ready || skip) return;
        while (rest.length() > 0) {
            int cut = -1;
            for (int i = 0; i < rest.length() && cut < 0; i++) {
                char ch = rest.charAt(i);
                boolean stop = ".!?।؟۔".indexOf(ch) >= 0 && i + 1 < rest.length() && Character.isWhitespace(rest.charAt(i + 1)) && i > 12;
                if (stop || ch == '\n' || i > 600 && ch == ' ' || i > 1500) cut = i + 1;
            }
            if (cut < 0 && !all) return;
            if (cut < 0) cut = rest.length();
            String s = rest.substring(0, cut).replaceAll("https?://\\S+", "").replaceAll("[*_#`•|]", "").trim();
            rest.delete(0, cut);
            if (!s.isEmpty() && !say(s)) return;
        }
    }

    private boolean say(String s) {
        if (!holding) {
            if (am.isMusicActive() || am.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                skip = true;
                rest.setLength(0);
                if (!blocked) onBlocked.run();
                blocked = true;
                return false;
            }
            holding = true;
        }
        int ok = tts.setLanguage(language(s));
        if (ok == TextToSpeech.LANG_MISSING_DATA || ok == TextToSpeech.LANG_NOT_SUPPORTED) {   // better silent than nonsense
            if (waiting == 0) release();
            return true;
        }
        waiting++;
        if (tts.speak(s, TextToSpeech.QUEUE_ADD, new Bundle(), String.valueOf(System.nanoTime())) != TextToSpeech.SUCCESS) one();
        return true;
    }

    private static Locale language(String s) {
        int[] n = new int[3];
        for (char c : s.toCharArray()) {
            if (c >= 0x0900 && c < 0x0980) n[0]++;
            else if (c >= 0x0600 && c < 0x0700) n[1]++;
            else if (c >= 0x0C00 && c < 0x0C80) n[2]++;
        }
        int least = s.length() / 4;
        if (n[0] > least) return new Locale("hi", "IN");
        if (n[1] > least) return new Locale(s.matches(".*[ٹڈڑںےھگچپ].*") ? "ur" : "ar");
        if (n[2] > least) return new Locale("te", "IN");
        return Locale.US;
    }

    boolean speaking() { return waiting > 0; }

    void stop() {
        skip = true;
        rest.setLength(0);
        waiting = 0;
        tts.stop();
        release();
    }

    void close() {
        stop();
        tts.shutdown();
    }
}
