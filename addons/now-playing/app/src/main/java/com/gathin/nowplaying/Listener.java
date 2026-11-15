package com.gathin.nowplaying;

import android.content.ComponentName;
import android.content.pm.PackageManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.service.notification.NotificationListenerService;

import java.util.ArrayList;
import java.util.List;

/**
 * Follows the TV's media sessions (Spotify, YouTube Music, YouTube...) and keeps Now up to date with whichever one
 * is playing. Notification access is only the key Android asks for to see other apps' sessions; no notification is
 * read.
 */
public class Listener extends NotificationListenerService {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<MediaController> watched = new ArrayList<>();
    private MediaSessionManager sessions;

    private final MediaSessionManager.OnActiveSessionsChangedListener onSessions = this::watch;

    private final MediaController.Callback onChange = new MediaController.Callback() {
        @Override public void onPlaybackStateChanged(PlaybackState state) { refresh(); }
        @Override public void onMetadataChanged(MediaMetadata metadata) { refresh(); }
        @Override public void onSessionDestroyed() { refresh(); }
    };

    @Override
    public void onListenerConnected() {
        sessions = getSystemService(MediaSessionManager.class);
        ComponentName me = new ComponentName(this, Listener.class);
        sessions.addOnActiveSessionsChangedListener(onSessions, me, main);
        watch(sessions.getActiveSessions(me));
    }

    @Override
    public void onListenerDisconnected() {
        if (sessions != null) sessions.removeOnActiveSessionsChangedListener(onSessions);
        watch(null);
    }

    private void watch(List<MediaController> controllers) {
        for (MediaController c : watched) c.unregisterCallback(onChange);
        watched.clear();
        if (controllers != null) {
            for (MediaController c : controllers) {
                c.registerCallback(onChange, main);
                watched.add(c);
            }
        }
        refresh();
    }

    private void refresh() {
        scan(this, watched);
    }

    /**
     * Picks the session to show (the playing one, else a paused one with a track) and updates Now. Also called by
     * the provider on every query, straight from the system's session list, so a missed callback (a player that
     * re-created its session) can never leave Home showing nothing.
     */
    static void scan(android.content.Context ctx, List<MediaController> controllers) {
        MediaController playing = null, paused = null;
        for (MediaController c : controllers) {
            PlaybackState s = c.getPlaybackState();
            if (s == null) continue;
            if (s.getState() == PlaybackState.STATE_PLAYING || s.getState() == PlaybackState.STATE_BUFFERING) {
                playing = c;
                break;
            }
            // Paused, or (video apps) stopped with a title still set: something to resume.
            boolean resumable = s.getState() == PlaybackState.STATE_PAUSED
                    || (s.getState() == PlaybackState.STATE_STOPPED && !Now.isMusic(c.getPackageName()));
            if (paused == null && resumable && c.getMetadata() != null) paused = c;
        }
        MediaController shown = playing != null ? playing : paused;
        if (shown == null) {
            Now.set(ctx, null, null, null, null, false, 0);
            return;
        }
        MediaMetadata m = shown.getMetadata();
        String title = text(m, MediaMetadata.METADATA_KEY_TITLE, MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
        String artist = text(m, MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_ALBUM_ARTIST,
                MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE);
        long duration = m == null ? 0 : m.getLong(MediaMetadata.METADATA_KEY_DURATION);
        Art.update(ctx, shown.getPackageName(), title, m);
        Now.set(ctx, shown.getPackageName(), label(ctx, shown.getPackageName()), title, artist, playing != null, duration);
        PlaybackState s = shown.getPlaybackState();
        if (s != null) {
            Now.timing(ctx, s.getPosition(), s.getLastPositionUpdateTime(),
                    playing != null ? s.getPlaybackSpeed() : 0f);
        }
    }

    private static String text(MediaMetadata m, String... keys) {
        if (m == null) return null;
        for (String k : keys) {
            CharSequence v = m.getText(k);
            if (v != null && v.toString().trim().length() > 0) return v.toString().trim();
        }
        return null;
    }

    private static String label(android.content.Context ctx, String pkg) {
        try {
            PackageManager pm = ctx.getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (PackageManager.NameNotFoundException e) {
            return pkg;
        }
    }
}
