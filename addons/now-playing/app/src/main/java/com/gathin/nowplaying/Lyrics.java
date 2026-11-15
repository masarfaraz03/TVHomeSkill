package com.gathin.nowplaying;

import android.content.Context;
import android.net.Uri;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The current track's lyrics from LRCLIB (lrclib.net, a free community database, no key): time-synced lines when it
 * has them, else the plain text. Fetched once per track, only the title, artist and length are sent. Nothing is
 * stored on disk and nothing is logged but whether a track had lyrics.
 */
final class Lyrics {
    static final String NONE = "none", LOADING = "loading", SYNCED = "synced", PLAIN = "plain";

    /** One line: when it starts (ms into the track; -1 for plain lyrics) and its text. */
    static final class Line {
        final long at;
        final String text;

        Line(long at, String text) {
            this.at = at;
            this.text = text;
        }
    }

    static volatile String kind = NONE;
    static volatile List<Line> lines = Collections.emptyList();
    private static volatile String forKey = "";

    private static final ExecutorService NET = Executors.newSingleThreadExecutor();
    private static final Pattern LRC = Pattern.compile("^\\[(\\d+):(\\d+)(?:[.:](\\d+))?\\](.*)$");

    private Lyrics() {
    }

    /** Looks the track up unless it already did for this title and artist. */
    static void fetch(Context ctx, String title, String artist, long durationMs) {
        String key = (title == null ? "" : title) + "\u0000" + (artist == null ? "" : artist);
        if (key.equals(forKey)) return;
        forKey = key;
        lines = Collections.emptyList();
        if (title == null || title.isEmpty()) {
            kind = NONE;
            return;
        }
        kind = LOADING;
        Context app = ctx.getApplicationContext();
        NET.execute(() -> {
            String k = NONE;
            List<Line> found = Collections.emptyList();
            try {
                JSONObject hit = get(title, artist, durationMs);
                if (hit != null && !hit.optBoolean("instrumental")) {
                    String synced = hit.optString("syncedLyrics", "");
                    String plain = hit.optString("plainLyrics", "");
                    if (!synced.isEmpty() && !"null".equals(synced)) {
                        found = parseSynced(synced);
                        k = found.isEmpty() ? NONE : SYNCED;
                    }
                    if (k.equals(NONE) && !plain.isEmpty() && !"null".equals(plain)) {
                        found = parsePlain(plain);
                        k = found.isEmpty() ? NONE : PLAIN;
                    }
                }
            } catch (Exception e) {
                Log.e("NowPlaying", "lyrics lookup failed: " + e.getClass().getSimpleName());
            }
            if (!key.equals(forKey)) return;   // the track changed while this was in flight
            lines = found;
            kind = k;
            Log.e("NowPlaying", "lyrics: " + k + " (" + found.size() + " lines)");
            app.getContentResolver().notifyChange(Now.NOW, null);
        });
    }

    /** The exact match first (title, artist and length), then the best search result. */
    private static JSONObject get(String title, String artist, long durationMs) throws Exception {
        Uri.Builder exact = Uri.parse("https://lrclib.net/api/get").buildUpon()
                .appendQueryParameter("track_name", title)
                .appendQueryParameter("artist_name", artist == null ? "" : artist);
        if (durationMs > 0) exact.appendQueryParameter("duration", String.valueOf(durationMs / 1000));
        String body = http(exact.build().toString());
        if (body != null) return new JSONObject(body);
        Uri.Builder search = Uri.parse("https://lrclib.net/api/search").buildUpon()
                .appendQueryParameter("track_name", title);
        if (artist != null && !artist.isEmpty()) search.appendQueryParameter("artist_name", artist);
        body = http(search.build().toString());
        if (body == null) return null;
        JSONArray results = new JSONArray(body);
        return results.length() == 0 ? null : results.getJSONObject(0);
    }

    static List<Line> parseSynced(String lrc) {
        List<Line> out = new ArrayList<>();
        for (String raw : lrc.split("\n")) {
            Matcher m = LRC.matcher(raw.trim());
            if (!m.find()) continue;
            String frac = m.group(3) == null ? "0" : m.group(3);
            long ms = Long.parseLong(m.group(1)) * 60_000 + Long.parseLong(m.group(2)) * 1000
                    + Math.round(Long.parseLong(frac) * Math.pow(10, 3 - frac.length()));
            String text = m.group(4).trim();
            if (!text.isEmpty()) out.add(new Line(ms, text));
        }
        return out;
    }

    static List<Line> parsePlain(String plain) {
        List<Line> out = new ArrayList<>();
        for (String raw : plain.split("\n")) if (!raw.trim().isEmpty()) out.add(new Line(-1, raw.trim()));
        return out;
    }

    /** The body for 200, null for 404 (no lyrics for that track). */
    private static String http(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(10000);
        c.setRequestProperty("User-Agent", "NowPlaying TV add-on (cleanyourtv)");
        try {
            if (c.getResponseCode() != 200) return null;
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream buf = new ByteArrayOutputStream();
                byte[] b = new byte[8192];
                for (int n; (n = in.read(b)) > 0; ) buf.write(b, 0, n);
                return buf.toString("UTF-8");
            }
        } finally {
            c.disconnect();
        }
    }
}
