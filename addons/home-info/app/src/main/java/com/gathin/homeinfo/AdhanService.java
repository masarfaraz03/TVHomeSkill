package com.gathin.homeinfo;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.AudioPlaybackConfiguration;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;

import java.util.List;

/**
 * Plays the adhan once, with nothing else sounding until it ends:
 * - whatever was playing is paused first (a media PAUSE key, plus exclusive audio focus for apps that only listen
 *   to focus), and resumed when the adhan finishes;
 * - anything started while it plays (a shortcut button, the remote's Play key) is paused again at once and the
 *   focus taken back.
 * Shows the small adhan panel (AdhanActivity) with a Stop button. The next adhan is scheduled right away.
 */
public class AdhanService extends Service {
    static final String STOP = "com.gathin.homeinfo.STOP_ADHAN";
    private final Handler main = new Handler(Looper.getMainLooper());
    private MediaPlayer player;
    /** The player for the guide in the panel (same process, main thread). */
    private static volatile MediaPlayer playing;
    /** A test may start only this many minutes clear of a prayer; the longest recording is under three. */
    private static final int TEST_CLEAR_MINUTES = 5;
    /** A silent run for checking the panel: no sound, and nothing else on the TV is touched. */
    private boolean silent;
    private AudioManager am;
    private Intent panel;
    private AudioFocusRequest focus;
    private AudioManager.AudioPlaybackCallback watcher;
    private PowerManager.WakeLock wake;
    /** Something was playing before the adhan: resume it after. */
    private boolean resumeAfter;
    /** Media volume before the adhan raised it, and what it was raised to; -1 when it was loud enough already. */
    private int volumeBefore = -1;
    private int volumeRaised = -1;
    /** Once-a-second checks in a row that found another app still sounding, and how often the screen was covered. */
    private int stubborn;
    private int covers;

    /** Started by the alarm. */
    public static class AdhanReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context ctx, Intent intent) {
            if (!Prayers.enabled(ctx)) return;
            Prayers.schedule(ctx);   // the following prayer
            long at = intent.getLongExtra("at", 0);
            // An alarm delivered far too late (the TV was off) is skipped rather than sounding at the wrong time.
            if (at > 0 && System.currentTimeMillis() - at > 10 * 60_000L) return;
            ctx.startForegroundService(new Intent(ctx, AdhanService.class)
                    .putExtra("prayer", intent.getStringExtra("prayer")));
        }
    }

    /**
     * Plays the adhan now, for testing: adb shell am broadcast -n com.gathin.homeinfo/.AdhanService\$TestReceiver
     * With --ez silent true it shows the panel and guide without a sound.
     * Guarded by the DUMP permission in the manifest, so only adb (and the system) can send it.
     */
    public static class TestReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context ctx, Intent intent) {
            String prayer = intent.getStringExtra("prayer");
            ctx.startForegroundService(new Intent(ctx, AdhanService.class)
                    .putExtra("prayer", prayer == null ? "Test" : prayer)
                    .putExtra("silent", intent.getBooleanExtra("silent", false)));
        }
    }

    /** Plays the adhan once for Home's test button; the alarms are not touched. Null when started, else why not. */
    static String startTest(Context ctx) {
        if (playing != null) return "playing";
        if (Prayers.near(ctx, TEST_CLEAR_MINUTES)) return "prayer";
        ctx.startForegroundService(new Intent(ctx, AdhanService.class).putExtra("prayer", "Test").putExtra("test", true));
        return null;
    }

    /** Puts the next alarm back after a reboot. */
    public static class BootReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context ctx, Intent intent) {
            Prayers.schedule(ctx);
            Fetch.refreshIfStale(ctx);
        }
    }

    /** Another app took the audio: pause it and take the focus back, the adhan keeps going. */
    private final AudioManager.OnAudioFocusChangeListener onFocus = change -> {
        if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT
                || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
            Log.e(Fetch.TAG, "adhan: focus lost (" + change + "), pausing the other app");
            main.postDelayed(this::silenceOthers, 300);
        }
    };

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        String prayer = intent == null ? "Prayer" : String.valueOf(intent.getStringExtra("prayer"));
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("adhan", "Adhan", NotificationManager.IMPORTANCE_LOW));
        Notification n = new Notification.Builder(this, "adhan")
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle("Adhan · " + prayer)
                .build();
        startForeground(1, n);
        if (player != null) return START_NOT_STICKY;

        wake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "homeinfo:adhan");
        wake.acquire(10 * 60_000L);
        AudioAttributes attrs = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build();
        am = getSystemService(AudioManager.class);

        // 1. Pause what is playing now, both ways: the PAUSE key reaches the active media session, exclusive focus
        //    reaches apps that only follow focus. Nothing may duck under the adhan.
        silent = intent != null && intent.getBooleanExtra("silent", false);
        resumeAfter = !silent && am.isMusicActive();
        if (resumeAfter) mediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE);
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                .setAudioAttributes(attrs)
                .setWillPauseWhenDucked(true)
                .setOnAudioFocusChangeListener(onFocus, main)
                .build();
        if (!silent) am.requestAudioFocus(focus);

        int sound = sound(prayer);
        player = MediaPlayer.create(this, sound, attrs, am.generateAudioSessionId());
        if (player == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        player.setOnCompletionListener(mp -> stopSelf());
        playing = player;
        if (silent) player.setVolume(0, 0);
        // Give the paused app a moment to fall silent so the adhan starts clean.
        main.postDelayed(() -> {
            if (player == null) return;
            // Still sounding after the PAUSE key and the focus request: it will not pause by itself.
            if (resumeAfter && am.getActivePlaybackConfigurations().size() > 0) coverOthers();
            if (!silent) raiseVolume(prayer);
            player.start();
            Log.e(Fetch.TAG, "adhan playing: " + prayer + (resumeAfter ? " (paused other audio)" : ""));
            if (!silent) main.postDelayed(this::watchForNewPlayers, 1500);
        }, resumeAfter ? 600 : 0);
        panel = new Intent(this, AdhanActivity.class).putExtra("prayer", prayer)
                .putExtra("recording", getResources().getResourceEntryName(sound))
                .putExtra("test", intent != null && intent.getBooleanExtra("test", false))
                // Clear: a panel left behind when the app was killed would come back without its prayer.
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        try {
            startActivity(panel);
        } catch (RuntimeException blocked) {
            // The panel is a nicety; the adhan plays either way.
        }
        return START_NOT_STICKY;
    }

    /** Where the recording is, in milliseconds; 0 when nothing plays. */
    static int positionMs() {
        try {
            return playing == null ? 0 : playing.getCurrentPosition();
        } catch (IllegalStateException released) {
            return 0;
        }
    }

    /** A TV left turned down would make the adhan inaudible: lift it to the set minimum, never lower it. */
    private void raiseVolume(String prayer) {
        int percent = getResources().getInteger("Fajr".equals(prayer) ? R.integer.adhan_min_volume_fajr
                : R.integer.adhan_min_volume);
        int want = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC) * percent / 100;
        int now = am.getStreamVolume(AudioManager.STREAM_MUSIC);
        if (now >= want) return;
        volumeBefore = now;
        volumeRaised = want;
        am.setStreamVolume(AudioManager.STREAM_MUSIC, want, 0);
    }

    /** Back to the volume from before, unless someone changed it with the remote meanwhile. */
    private void restoreVolume() {
        if (volumeBefore < 0 || am == null) return;
        if (am.getStreamVolume(AudioManager.STREAM_MUSIC) == volumeRaised) {
            am.setStreamVolume(AudioManager.STREAM_MUSIC, volumeBefore, 0);
        }
        volumeBefore = -1;
    }

    /**
     * The recording for this prayer: the owner's local adhan_voice / adhan_voice_fajr when the build has them (they
     * are git-ignored), else the bundled CC0 adhan. Looked up by name so the project builds without the local files.
     */
    private int sound(String prayer) {
        int id = 0;
        if ("Fajr".equals(prayer)) id = getResources().getIdentifier("adhan_voice_fajr", "raw", getPackageName());
        if (id == 0) id = getResources().getIdentifier("adhan_voice", "raw", getPackageName());
        return id == 0 ? R.raw.adhan : id;
    }

    /**
     * 2. Catch apps that start playing during the adhan without asking for focus (VLC and Spotify resume on Play
     *    without a new focus request): while any player other than the adhan is active, it gets the PAUSE key,
     *    checked on every playback change and once a second, until it stops.
     */
    private void watchForNewPlayers() {
        if (player == null || am == null) return;
        watcher = new AudioManager.AudioPlaybackCallback() {
            @Override
            public void onPlaybackConfigChanged(List<AudioPlaybackConfiguration> configs) {
                checkOthers(configs.size());
            }
        };
        am.registerAudioPlaybackCallback(watcher, main);
        guard.run();
    }

    private final Runnable guard = new Runnable() {
        @Override
        public void run() {
            if (player == null || am == null) return;
            int active = am.getActivePlaybackConfigurations().size();
            checkOthers(active);
            stubborn = active > 1 ? stubborn + 1 : 0;
            if (stubborn >= 2) coverOthers();
            main.postDelayed(this, 1000);
        }
    };

    /** The adhan is one active player; any more is something else sounding. */
    private void checkOthers(int active) {
        if (player == null || active <= 1) return;
        Log.e(Fetch.TAG, "adhan: " + (active - 1) + " other player(s) active, pausing");
        silenceOthers();
    }

    /**
     * 2b. An app that ignores both the PAUSE key and the focus (StarShare: no media session, plays on) is only paused
     *     behind the pop-up, not stopped, so it keeps sounding. Hiding it completely stops its screen, which is when
     *     players fall silent; it comes back when the panel closes.
     */
    private void coverOthers() {
        if (AdhanActivity.cover() || covers >= 3) return;
        covers++;
        stubborn = 0;   // give it time to stop before trying again
        Log.e(Fetch.TAG, "adhan: another app ignores the pause, covering it");
        try {
            startActivity(panel.putExtra("cover", true));
        } catch (RuntimeException blocked) {
            // Without the panel only the pause key and the focus are left.
        }
    }

    private void silenceOthers() {
        if (player == null || am == null) return;
        mediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE);
        am.requestAudioFocus(focus);
    }

    private void mediaKey(int code) {
        long t = SystemClock.uptimeMillis();
        am.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0));
        am.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0));
    }

    @Override
    public void onDestroy() {
        main.removeCallbacksAndMessages(null);
        if (watcher != null && am != null) am.unregisterAudioPlaybackCallback(watcher);
        playing = null;
        if (player != null) {
            player.release();
            player = null;
        }
        restoreVolume();   // before anything resumes
        if (focus != null && am != null) am.abandonAudioFocusRequest(focus);
        // 3. Bring back what the adhan interrupted. PLAY (not play/pause), so an app that already resumed on
        //    regaining focus is left playing.
        if (resumeAfter && am != null) {
            AudioManager a = am;
            new Handler(Looper.getMainLooper()).postDelayed(() -> {
                long t = SystemClock.uptimeMillis();
                a.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY, 0));
                a.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY, 0));
            }, 500);
        }
        if (wake != null && wake.isHeld()) wake.release();
        sendBroadcast(new Intent(AdhanActivity.CLOSE).setPackage(getPackageName()));
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
