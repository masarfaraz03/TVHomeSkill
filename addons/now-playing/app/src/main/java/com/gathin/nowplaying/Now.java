package com.gathin.nowplaying;

import android.content.Context;
import android.net.Uri;

import java.util.Objects;

/** What is playing right now, shared by the listener (writer) and the provider (reader) in this process. */
final class Now {
    static final Uri TURNS = Uri.parse("content://com.gathin.nowplaying/turns");

    static volatile String pkg, app, title, artist;
    /** False while the shown session is paused (Home can still resume it). */
    static volatile boolean playing;
    static final Uri NOW = Uri.parse("content://com.gathin.nowplaying/now");
    /** Music players; every other app with a session is treated as video. */
    static final java.util.Set<String> MUSIC = new java.util.HashSet<>(java.util.Arrays.asList(
            "com.spotify.tv.android", "com.google.android.youtube.tvmusic", "com.amazon.music.tv",
            "com.apple.android.music", "com.gaana", "com.jio.media.jiobeats", "com.wynk.music"));
    /** When the shown session stopped playing (System.currentTimeMillis), 0 while it plays. */
    static volatile long pausedAt;
    /** The last video seen, kept for a while after its app lets the session go (Home's Continue watching). */
    static volatile String lastVideoPkg, lastVideoApp, lastVideoTitle, lastVideoArtist;
    static volatile long lastVideoAt;

    static boolean isMusic(String pkg) {
        return pkg != null && MUSIC.contains(pkg);
    }
    /** Where the track was (ms) at elapsedRealtime positionAt, and how fast it moves (1.0 playing, 0 paused). */
    static volatile long position, positionAt;
    static volatile float speed;

    /** The playback position now, from the last state the player reported. */
    static long positionNow() {
        if (positionAt <= 0) return position;
        return position + (long) ((android.os.SystemClock.elapsedRealtime() - positionAt) * speed);
    }

    /** A new report from the player: tells Home only on a jump (seek, pause, resume), not on steady progress. */
    static synchronized void timing(Context ctx, long pos, long at, float spd) {
        long expected = positionNow();
        boolean jump = Math.abs(pos + (long) ((android.os.SystemClock.elapsedRealtime() - at) * spd) - expected) > 1500
                || spd != speed;
        position = pos;
        positionAt = at;
        speed = spd;
        if (jump) ctx.getContentResolver().notifyChange(NOW, null);
    }

    /** Null pkg means no player at all. Tells Home only when something changed. */
    static synchronized void set(Context ctx, String pkg, String app, String title, String artist, boolean playing,
            long durationMs) {
        if (pkg != null) Lyrics.fetch(ctx, title, artist, durationMs);
        if (pkg != null && !isMusic(pkg) && title != null) {
            lastVideoPkg = pkg;
            lastVideoApp = app;
            lastVideoTitle = title;
            lastVideoArtist = artist;
            lastVideoAt = System.currentTimeMillis();
        }
        if (playing) pausedAt = 0;
        else if (pausedAt == 0 || !Objects.equals(Now.pkg, pkg)) pausedAt = System.currentTimeMillis();
        if (Objects.equals(Now.pkg, pkg) && Objects.equals(Now.title, title) && Objects.equals(Now.artist, artist)
                && Now.playing == playing) return;
        Now.playing = playing;
        Now.pkg = pkg;
        Now.app = app;
        Now.title = title;
        Now.artist = artist;
        ctx.getContentResolver().notifyChange(TURNS, null);
        ctx.getContentResolver().notifyChange(NOW, null);
    }

    /** "Surah Ar-Rahman · Mishary Rashid Alafasy", or the app's name when the app sends no title. */
    static String line() {
        String t = clip(title == null ? app : title, 50);
        // Each part in its own direction isolate, so an Arabic title next to an English artist keeps the order
        // and the dot Home puts in front of the line stays in front.
        String out = isolate(t);
        if (artist != null && !artist.equalsIgnoreCase(t)) out = out + " · " + isolate(clip(artist, 30));
        return out;
    }

    private static String isolate(String s) {
        return "⁨" + s + "⁩";
    }

    private static String clip(String s, int max) {
        return s.length() > max ? s.substring(0, max - 1) + "…" : s;
    }
}
