package com.gathin.nowplaying;

import android.content.ComponentName;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Bundle;

/**
 * content://com.gathin.nowplaying/turns: one row in the launcher's game_day format while something plays (the
 * Photos screensaver reads it too). content://com.gathin.nowplaying/now: the player Home's card shows, playing or
 * paused, with pkg, app, title, artist and playing (1/0). call("toggle" | "next" | "previous") controls it.
 * Exported without a permission: it holds only what Home shows, and the commands are what the remote's media keys
 * do anyway.
 */
public class NowProvider extends ContentProvider {
    private static final String[] TURNS = {"top_line", "word", "start_ms", "end_ms", "colour", "calendar", "turn_seconds"};
    private static final String[] NOW = {"pkg", "app", "title", "artist", "playing", "position_ms", "lyrics",
            "kind", "paused_ms", "art"};
    /** How long the last video stays on Home after its app let the session go. */
    private static final long VIDEO_KEEP_MS = 3 * 3_600_000L;
    private static final String[] LYRICS = {"at_ms", "text"};

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
        String path = uri.getLastPathSegment();
        rescan();
        if ("lyrics".equals(path)) {
            MatrixCursor l = new MatrixCursor(LYRICS);
            for (Lyrics.Line line : Lyrics.lines) l.addRow(new Object[] {line.at, line.text});
            return l;
        }
        boolean now = "now".equals(path);
        MatrixCursor c = new MatrixCursor(now ? NOW : TURNS);
        if (now) {
            long t = System.currentTimeMillis();
            if (Now.pkg != null) {
                c.addRow(new Object[] {Now.pkg, Now.app, Now.title, Now.artist, Now.playing ? 1 : 0,
                        Now.positionNow(), Lyrics.kind, Now.isMusic(Now.pkg) ? "music" : "video",
                        Now.playing ? 0 : t - Now.pausedAt, Art.version});
            } else if (Now.lastVideoPkg != null && t - Now.lastVideoAt < VIDEO_KEEP_MS) {
                c.addRow(new Object[] {Now.lastVideoPkg, Now.lastVideoApp, Now.lastVideoTitle, Now.lastVideoArtist, 0,
                        0L, "none", "video", t - Now.lastVideoAt, Art.version});
            }
        } else if (Now.pkg != null && Now.playing) {
            long t = System.currentTimeMillis();
            c.addRow(new Object[] {"Now playing on " + Now.app, Now.line(), t - 60_000L, t + 12 * 3_600_000L,
                    0xFF1DB954, "now playing", 60});
        }
        if (getContext() != null) c.setNotificationUri(getContext().getContentResolver(), now ? Now.NOW : Now.TURNS);
        return c;
    }

    /** Media commands for Home's card, sent to the player that card shows. */
    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        MediaController c = shown();
        Bundle out = new Bundle();
        out.putBoolean("ok", c != null);
        if (c == null) return out;
        MediaController.TransportControls t = c.getTransportControls();
        switch (method) {
            case "toggle": {
                PlaybackState s = c.getPlaybackState();
                if (s != null && s.getState() == PlaybackState.STATE_PLAYING) t.pause();
                else t.play();
                break;
            }
            case "next":
                t.skipToNext();
                break;
            case "previous":
                t.skipToPrevious();
                break;
            default:
                out.putBoolean("ok", false);
        }
        return out;
    }

    /** Re-reads the system's sessions so the answer is current even if a callback was missed. */
    private void rescan() {
        if (getContext() == null) return;
        try {
            MediaSessionManager msm = getContext().getSystemService(MediaSessionManager.class);
            Listener.scan(getContext(), msm.getActiveSessions(new ComponentName(getContext(), Listener.class)));
        } catch (SecurityException noAccess) {
            // Notification access was taken away.
        }
    }

    private MediaController shown() {
        if (getContext() == null || Now.pkg == null) return null;
        try {
            MediaSessionManager msm = getContext().getSystemService(MediaSessionManager.class);
            for (MediaController c : msm.getActiveSessions(new ComponentName(getContext(), Listener.class))) {
                if (c.getPackageName().equals(Now.pkg)) return c;
            }
        } catch (SecurityException noAccess) {
            // Notification access was taken away.
        }
        return null;
    }

    /** content://com.gathin.nowplaying/art: the current picture as PNG (see Art). */
    @Override
    public android.os.ParcelFileDescriptor openFile(Uri uri, String mode) throws java.io.FileNotFoundException {
        if (getContext() == null || !"art".equals(uri.getLastPathSegment()) || !mode.startsWith("r")) {
            throw new java.io.FileNotFoundException(uri.toString());
        }
        return android.os.ParcelFileDescriptor.open(Art.file(getContext()), android.os.ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public String getType(Uri uri) { return "art".equals(uri.getLastPathSegment()) ? "image/png" : null; }
    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int delete(Uri uri, String s, String[] a) { return 0; }
    @Override public int update(Uri uri, ContentValues v, String s, String[] a) { return 0; }
}
