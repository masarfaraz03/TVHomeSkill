package com.gathin.homeinfo;

import android.content.Context;
import android.net.Uri;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tonight's picks for Home: what India is watching on Netflix this week (the public Top 10 page, no key), a few
 * Indian series on Prime Video and YouTube, and great Hollywood films. Each pick is
 * "platform|title|tag|link|poster file"; posters are saved in files/posters and served by InfoProvider.
 */
final class Picks {
    static final long REFRESH_MS = 12 * 3_600_000L;
    private static final int NETFLIX_SERIES = 10, NETFLIX_FILMS = 10;

    /** {platform, title, tag, search phrase, Wikipedia page for the poster}. */
    private static final String[][] CURATED = {
            {"prime", "Panchayat", "India · Series", "Panchayat", "Panchayat_(TV_series)"},
            {"prime", "Mirzapur", "India · Series", "Mirzapur", "Mirzapur_(TV_series)"},
            {"prime", "The Family Man", "India · Series", "The Family Man", "The_Family_Man_(Indian_TV_series)"},
            {"prime", "Paatal Lok", "India · Series", "Paatal Lok", "Paatal_Lok"},
            {"youtube", "TVF Pitchers", "India · Free", "TVF Pitchers full episodes", "TVF_Pitchers"},
            {"youtube", "Permanent Roommates", "India · Free", "Permanent Roommates TVF", "Permanent_Roommates"},
            {"youtube", "TVF Tripling", "India · Free", "TVF Tripling season 1", "TVF_Tripling"},
            {"prime", "Farzi", "India · Series", "Farzi", "Farzi_(TV_series)"},
            {"prime", "Made in Heaven", "India · Series", "Made in Heaven", "Made_in_Heaven_(Indian_TV_series)"},
            {"prime", "Dahaad", "India · Series", "Dahaad", "Dahaad"},
            {"prime", "Bandish Bandits", "India · Series", "Bandish Bandits", "Bandish_Bandits"},
            {"prime", "Inside Edge", "India · Series", "Inside Edge", "Inside_Edge_(TV_series)"},
            {"youtube", "Aspirants", "India · Free", "TVF Aspirants season 1", "Aspirants_(TV_series)"},
            {"youtube", "Yeh Meri Family", "India · Free", "Yeh Meri Family TVF season 1", "Yeh_Meri_Family"},
            {"prime", "The Shawshank Redemption", "Hollywood · Classic", "The Shawshank Redemption", "The_Shawshank_Redemption"},
            {"prime", "The Godfather", "Hollywood · Classic", "The Godfather", "The_Godfather"},
            {"prime", "The Dark Knight", "Hollywood · Great", "The Dark Knight", "The_Dark_Knight"},
            {"prime", "Interstellar", "Hollywood · Great", "Interstellar", "Interstellar_(film)"},
            {"prime", "Inception", "Hollywood · Great", "Inception", "Inception"},
            {"prime", "Forrest Gump", "Hollywood · Classic", "Forrest Gump", "Forrest_Gump"},
            {"prime", "Gladiator", "Hollywood · Great", "Gladiator 2000", "Gladiator_(2000_film)"},
            {"prime", "Back to the Future", "Hollywood · Classic", "Back to the Future", "Back_to_the_Future"},
            {"prime", "The Matrix", "Hollywood · Great", "The Matrix 1999", "The_Matrix"},
            {"prime", "Pulp Fiction", "Hollywood · Classic", "Pulp Fiction", "Pulp_Fiction"},
            {"prime", "Schindler's List", "Hollywood · Classic", "Schindler's List", "Schindler%27s_List"},
            {"prime", "Saving Private Ryan", "Hollywood · Great", "Saving Private Ryan", "Saving_Private_Ryan"},
            {"prime", "Jurassic Park", "Hollywood · Classic", "Jurassic Park 1993", "Jurassic_Park_(film)"},
            {"prime", "The Lord of the Rings", "Hollywood · Great", "The Lord of the Rings Fellowship of the Ring", "The_Lord_of_the_Rings:_The_Fellowship_of_the_Ring"},
    };

    /** {Spotify playlist id, name if the lookup fails, tag}: India's charts and Bollywood first, then global. */
    private static final String[][] SPOTIFY = {
            {"37i9dQZEVXbLZ52XmnySJg", "Top 50 - India", "Music · India chart"},
            {"37i9dQZEVXbMWDif5SCBJq", "Top Songs - India", "Music · India chart"},
            {"37i9dQZF1DX0XUfTFmNBRM", "Hot Hits Hindi", "Music · Hindi"},
            {"37i9dQZF1DWXtlo6ENS92N", "Bollywood Central", "Music · Bollywood"},
            {"37i9dQZF1DXdpQPPZq3F7n", "Bollywood Mush", "Music · Romantic"},
            {"37i9dQZF1DWTwzVdyRpXm1", "Desi Hits", "Music · Desi"},
            {"37i9dQZF1DX5cZuAHLNjGz", "Punjabi 101", "Music · Punjabi"},
            {"37i9dQZF1DX6XE7HRLM75P", "Hot Hits Telugu", "Music · Telugu"},
            {"37i9dQZEVXbMDoHDwVN2tF", "Top 50 - Global", "Music · Global chart"},
            {"37i9dQZF1DXcBWIGoYBM5M", "Today's Top Hits", "Music · Global"},
            {"37i9dQZF1DX4WYpdgoIcn6", "Chill Hits", "Music · Chill"},
    };

    private static final Pattern IN_RANK = Pattern.compile("\"countryId\":\"IN\",\"rank\":(\\d+)");
    private static final Pattern CATEGORY = Pattern.compile("\"category\":\"([A-Z_]+)\"");
    private static final Pattern VIDEO_TITLE = Pattern.compile("\"top10Video\":\\{\"__typename\":\"Top10PulseVideo\",\"title\":\"((?:[^\"\\\\]|\\\\.)+)\",\"videoId\":(\\d+)");
    private static final Pattern PARENT_TITLE = Pattern.compile("\"parentShow\":\\{\"__typename\":\"Top10PulseVideo\",\"title\":\"((?:[^\"\\\\]|\\\\.)+)\"");
    private static final Pattern SHOW_ID = Pattern.compile("\"parentShow\":\\{\"__typename\":\"Show\",\"unifiedEntityId\":\"Video:(\\d+)\"");
    private static final Pattern SDP_ART = Pattern.compile("\"sdpArt\":\\{.*?\"url\":\"(https://[^\"]+)\"", Pattern.DOTALL);

    private Picks() {
    }

    static void fetch(Context ctx) {
        JSONArray out = new JSONArray();
        Set<String> seen = new HashSet<>();
        try {
            netflix(ctx, "https://www.netflix.com/tudum/top10/india/tv", "India · Top series", NETFLIX_SERIES, out, seen);
            netflix(ctx, "https://www.netflix.com/tudum/top10/india", "India · Top film", NETFLIX_FILMS, out, seen);
        } catch (Exception e) {
            Log.e(Fetch.TAG, "netflix top 10 failed: " + e);
        }
        for (String[] c : CURATED) {
            String link = "prime".equals(c[0])
                    ? "https://app.primevideo.com/search?phrase=" + Uri.encode(c[3])
                    : "https://www.youtube.com/results?search_query=" + Uri.encode(c[3]);
            put(out, seen, c[0], c[1], c[2], link, wikiPoster(c[4]), ctx);
        }
        // Spotify playlists: name and cover from Spotify's public oEmbed (no key); OK opens them in the TV app.
        for (String[] sp : SPOTIFY) {
            String title = sp[1], cover = null;
            try {
                JSONObject o = new JSONObject(new String(Fetch.get("https://open.spotify.com/oembed?url="
                        + Uri.encode("https://open.spotify.com/playlist/" + sp[0])), "UTF-8"));
                title = o.optString("title", title).trim();
                cover = o.optString("thumbnail_url", null);
            } catch (Exception ignored) {
            }
            put(out, seen, "spotify", title, sp[2], "spotify:playlist:" + sp[0], cover, ctx);
        }
        if (out.length() == 0) return;
        Fetch.prefs(ctx).edit().putString("picks", out.toString()).putLong("picks_at_v4", System.currentTimeMillis()).apply();
        prune(ctx, out, 4, "posters");
    }

    /** The Top 10 page carries one entity per title: its India rank, title, show id and a 390×219 artwork. */
    private static void netflix(Context ctx, String url, String tag, int max, JSONArray out, Set<String> seen) throws Exception {
        String html = new String(Fetch.get(url), "UTF-8");
        TreeMap<Integer, String[]> ranked = new TreeMap<>();
        String[] parts = html.split("\"PulseTop10ItemEntity:top10-");
        for (int i = 1; i < parts.length; i++) {
            String p = parts[i];
            Matcher rank = IN_RANK.matcher(p), title = VIDEO_TITLE.matcher(p);
            if (!rank.find() || !title.find()) continue;
            int r = Integer.parseInt(rank.group(1));
            if (ranked.containsKey(r)) continue;
            Matcher parent = PARENT_TITLE.matcher(p), show = SHOW_ID.matcher(p), art = SDP_ART.matcher(p);
            String name = unescape(parent.find() ? parent.group(1) : title.group(1));
            String id = show.find() ? show.group(1) : title.group(2);
            ranked.put(r, new String[] {name, id, art.find() ? art.group(1) : null});
        }
        int taken = 0;
        for (java.util.Map.Entry<Integer, String[]> e : ranked.entrySet()) {
            if (taken == max) break;
            String[] v = e.getValue();
            if (put(out, seen, "netflix", v[0], "#" + e.getKey() + " " + tag, "https://www.netflix.com/title/" + v[1], v[2], ctx)) taken++;
        }
    }

    private static boolean put(JSONArray out, Set<String> seen, String platform, String title, String tag, String link,
                               String image, Context ctx) {
        if (!seen.add(title.toLowerCase(Locale.ROOT))) return false;
        String file = image == null ? "" : poster(ctx, image, "posters");
        String clean = title.replace('|', '/');
        out.put(platform + "|" + clean + "|" + tag + "|" + link + "|" + file);
        return true;
    }

    /** A Wikipedia page's lead image (the poster), or null: the summary API, then the page-images API. */
    private static String wikiPoster(String page) {
        try {
            JSONObject o = new JSONObject(new String(Fetch.get("https://en.wikipedia.org/api/rest_v1/page/summary/" + page), "UTF-8"));
            JSONObject t = o.optJSONObject("thumbnail");
            if (t != null && t.has("source")) return t.getString("source");
        } catch (Exception ignored) {
        }
        try {
            Thread.sleep(400);
            JSONObject pages = new JSONObject(new String(Fetch.get("https://en.wikipedia.org/w/api.php?action=query&format=json"
                    + "&prop=pageimages&piprop=thumbnail&pithumbsize=400&redirects=1&titles=" + Uri.encode(page.replace('_', ' '))), "UTF-8"))
                    .getJSONObject("query").getJSONObject("pages");
            for (java.util.Iterator<String> it = pages.keys(); it.hasNext(); ) {
                JSONObject t = pages.getJSONObject(it.next()).optJSONObject("thumbnail");
                if (t != null && t.has("source")) return t.getString("source");
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    /** Saves the picture once under a name made from its URL; returns that name, or "" if it failed. */
    static String poster(Context ctx, String url, String folder) {
        String name = Integer.toHexString(url.hashCode()) + ".img";
        File dir = new File(ctx.getFilesDir(), folder);
        File f = new File(dir, name);
        if (f.length() > 0) return name;
        try {
            byte[] b = Fetch.get(url);
            if (b.length < 500) return "";
            dir.mkdirs();
            File tmp = new File(dir, name + ".tmp");
            try (FileOutputStream o = new FileOutputStream(tmp)) {
                o.write(b);
            }
            return tmp.renameTo(f) ? name : "";
        } catch (Exception e) {
            Log.e(Fetch.TAG, "poster failed: " + e);
            return "";
        }
    }

    /** Posters no pick uses any more are deleted. */
    static void prune(Context ctx, JSONArray rows, int fileField, String folder) {
        Set<String> keep = new LinkedHashSet<>();
        for (int i = 0; i < rows.length(); i++) {
            String[] p = rows.optString(i).split("\\|", -1);
            if (p.length > fileField && !p[fileField].isEmpty()) keep.add(p[fileField]);
        }
        File[] files = new File(ctx.getFilesDir(), folder).listFiles();
        if (files == null) return;
        for (File f : files) if (!keep.contains(f.getName())) f.delete();
    }

    private static String unescape(String s) {
        return s.replace("\\'", "'").replace("\\\"", "\"").replace("\\u0026", "&").replace("\\/", "/");
    }
}
