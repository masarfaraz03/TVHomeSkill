package com.gathin.homeinfo;

import android.content.Context;
import android.util.Log;
import android.util.Xml;

import org.json.JSONArray;
import org.xmlpull.v1.XmlPullParser;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Top stories with pictures for Home's thumbnail row: feeds that carry an image per item (Google News does not).
 * Each story is "topic|title|source|link|picture file"; pictures are kept in files/stories, served by InfoProvider.
 */
final class Stories {
    static final long REFRESH_MS = 30 * 60_000L;
    private static final int PER_FEED = 4;

    /** {topic, source shown, RSS URL}. */
    private static final String[][] FEEDS = {
            {"World", "BBC", "https://feeds.bbci.co.uk/news/world/rss.xml"},
            {"India", "NDTV", "https://feeds.feedburner.com/ndtvnews-top-stories"},
            {"India", "Times of India", "https://timesofindia.indiatimes.com/rssfeedstopstories.cms"},
            {"US", "New York Times", "https://rss.nytimes.com/services/xml/rss/nyt/US.xml"},
            {"Tech", "BBC", "https://feeds.bbci.co.uk/news/technology/rss.xml"},
    };

    private Stories() {
    }

    static void fetch(Context ctx) {
        JSONArray out = new JSONArray();
        Set<String> seen = new HashSet<>();
        for (String[] feed : FEEDS) {
            try {
                int taken = 0;
                for (String[] item : items(Fetch.get(feed[2]))) {
                    if (taken == PER_FEED) break;
                    String title = item[0].replace('|', '/').trim();
                    if (title.isEmpty() || item[2] == null || !seen.add(title.toLowerCase(Locale.ROOT))) continue;
                    // BBC sends 240 px pictures; the same address serves 480 px, sharper on a TV.
                    String image = item[2].replace("/ace/standard/240/", "/ace/standard/480/");
                    String file = Picks.poster(ctx, image, "stories");
                    if (file.isEmpty()) continue;
                    out.put(feed[0] + "|" + title + "|" + feed[1] + "|" + (item[1] == null ? "" : item[1]) + "|" + file);
                    taken++;
                }
            } catch (Exception e) {
                Log.e(Fetch.TAG, "stories " + feed[1] + " failed: " + e);
            }
        }
        if (out.length() == 0) return;   // offline: keep the last ones
        Fetch.prefs(ctx).edit().putString("stories", out.toString()).putLong("stories_at", System.currentTimeMillis()).apply();
        Picks.prune(ctx, out, 4, "stories");
    }

    /** {title, link, image URL} per item, the image from media:thumbnail, media:content or enclosure. */
    private static java.util.List<String[]> items(byte[] rss) throws Exception {
        java.util.List<String[]> out = new java.util.ArrayList<>();
        XmlPullParser x = Xml.newPullParser();
        x.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false);
        x.setInput(new java.io.ByteArrayInputStream(rss), null);
        String[] cur = null;
        for (int e = x.getEventType(); e != XmlPullParser.END_DOCUMENT; e = x.next()) {
            if (e == XmlPullParser.START_TAG) {
                String n = x.getName();
                if ("item".equals(n)) cur = new String[3];
                else if (cur != null && "title".equals(n)) cur[0] = x.nextText();
                else if (cur != null && "link".equals(n)) cur[1] = x.nextText().trim();
                else if (cur != null && cur[2] == null
                        && ("media:thumbnail".equals(n) || "media:content".equals(n) || "enclosure".equals(n))) {
                    String url = x.getAttributeValue(null, "url");
                    if (url != null && url.startsWith("http")) cur[2] = url;
                }
            } else if (e == XmlPullParser.END_TAG && "item".equals(x.getName()) && cur != null) {
                if (cur[0] != null) out.add(cur);
                cur = null;
            }
        }
        return out;
    }
}
