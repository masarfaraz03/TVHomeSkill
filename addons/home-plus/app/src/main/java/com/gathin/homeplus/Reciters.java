package com.gathin.homeplus;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Locale;

/**
 * Who can be listened to, and where the recitation of a surah is. Everything here is streamed, nothing is kept in the
 * app. Most reciters are Quran.com's own: one recording for each surah, with the time of every ayah and word. The
 * others are on Quran.com's audio mirror as one recording for each ayah, without word times.
 */
final class Reciters {
    private static final String TIMES = "https://api.qurancdn.com/api/qdc/audio/reciters/%d/audio_files?chapter=%d&segments=true";
    private static final String AYAT = "https://mirrors.quranicaudio.com/everyayah/%s/%03d%03d.mp3";

    static final class Reciter {
        final String name;
        final int id;          // Quran.com's number; 0 for one with a recording for each ayah
        final String folder;

        private Reciter(String name, int id, String folder) {
            this.name = name;
            this.id = id;
            this.folder = folder;
        }
    }

    private static Reciter surahs(String name, int id) {
        return new Reciter(name, id, null);
    }

    private static Reciter ayat(String name, String folder) {
        return new Reciter(name, 0, folder);
    }

    /** The first is the one heard until another is chosen. */
    static final Reciter[] ALL = {
            surahs("Mishary Alafasy", 7),
            surahs("Abdul Basit", 2),
            surahs("Abdul Basit · Mujawwad", 1),
            surahs("Abdur-Rahman As-Sudais", 3),
            ayat("Saad Al-Ghamdi", "Ghamadi_40kbps"),
            ayat("Maher Al-Muaiqly", "Maher_AlMuaiqly_64kbps"),
            surahs("Saud Al-Shuraim", 10),
            surahs("Al-Husary", 6),
            surahs("Al-Husary · Teaching", 12),
            surahs("Al-Minshawi", 9),
            surahs("Al-Minshawi · Children repeat", 168),
            surahs("Yasser Al-Dosari", 97),
            surahs("Abu Bakr Al-Shatri", 4),
            surahs("Hani Ar-Rifai", 5),
            surahs("Khalifah Al-Tunaiji", 161),
            ayat("Mohamed Al-Tablawi", "Mohammad_al_Tablaway_128kbps"),
    };

    /**
     * Where each ayah of a surah is heard. Place 0 is the Bismillah before it (no url: the recording has none, or the
     * surah has none), place k is ayah k.
     */
    static final class Track {
        final String[] url;
        final int[] from, to;    // milliseconds in that recording; to 0: to its end
        final int[][] words;     // when each word begins; null where it isn't known for every word

        private Track(int ayat) {
            url = new String[ayat + 1];
            from = new int[ayat + 1];
            to = new int[ayat + 1];
            words = new int[ayat + 1][];
        }
    }

    /**
     * Not on the main thread: may ask the network. count[k] is the number of words of ayah k + 1. A word's time is used
     * only as the source gives it; where one is missing the ayah has none, rather than a guess.
     */
    static Track track(Context c, Reciter r, int surah, int[] count) throws Exception {
        int ayat = count.length;
        Track t = new Track(ayat);
        boolean bismillah = surah != 1 && surah != 9;
        if (r.id == 0) {
            for (int k = 1; k <= ayat; k++) t.url[k] = String.format(Locale.ENGLISH, AYAT, r.folder, surah, k);
            if (bismillah) t.url[0] = String.format(Locale.ENGLISH, AYAT, r.folder, 1, 1);
            return t;
        }
        JSONObject file = times(c, r.id, surah);
        String url = file.getString("audio_url");
        JSONArray verses = file.getJSONArray("verse_timings");
        if (verses.length() != ayat) throw new IllegalStateException(verses.length() + " ayat in the recording, " + ayat + " in the text");
        for (int k = 1; k <= ayat; k++) {
            JSONObject v = verses.getJSONObject(k - 1);
            t.url[k] = url;
            t.from[k] = v.getInt("timestamp_from");
            JSONArray segments = v.optJSONArray("segments");
            int[] at = new int[count[k - 1]];
            java.util.Arrays.fill(at, -1);
            for (int i = 0; segments != null && i < segments.length(); i++) {
                JSONArray s = segments.getJSONArray(i);
                if (s.length() < 3) continue;
                int w = s.getInt(0) - 1;
                if (w >= 0 && w < at.length && at[w] < 0) at[w] = s.getInt(1);
            }
            boolean all = true;
            for (int x : at) all &= x >= 0;
            if (all) t.words[k] = at;
        }
        if (bismillah) {
            // Some recordings put it before the first ayah's time, others inside it.
            int end = t.from[1] > 1500 ? t.from[1] : t.words[1] != null && t.words[1][0] > 2000 ? t.words[1][0] : 0;
            if (end > 0) {
                t.url[0] = url;
                t.from[1] = end;
            }
        }
        for (int k = 0; k < ayat; k++) if (t.url[k] != null) t.to[k] = t.from[k + 1];
        return t;
    }

    /** Quran.com's times for a surah, asked for once and then kept. */
    private static JSONObject times(Context c, int id, int surah) throws Exception {
        File dir = new File(c.getCacheDir(), "recitation");
        File kept = new File(dir, id + "-" + surah + ".json");
        if (kept.exists()) {
            try {
                return first(new String(Files.readAllBytes(kept.toPath()), StandardCharsets.UTF_8));
            } catch (Exception broken) {
                kept.delete();
            }
        }
        HttpURLConnection h = (HttpURLConnection) new URL(String.format(Locale.ENGLISH, TIMES, id, surah)).openConnection();
        h.setConnectTimeout(10_000);
        h.setReadTimeout(20_000);
        h.setRequestProperty("User-Agent", "tv-screensaver");
        String body;
        try (InputStream in = h.getInputStream()) {
            body = MasjidTimes.read(in);
        } finally {
            h.disconnect();
        }
        JSONObject file = first(body);
        dir.mkdirs();
        Files.write(kept.toPath(), body.getBytes(StandardCharsets.UTF_8));
        return file;
    }

    private static JSONObject first(String body) throws Exception {
        return new JSONObject(body).getJSONArray("audio_files").getJSONObject(0);
    }
}
