package com.gathin.homeplus;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;
import android.util.Xml;

import org.json.JSONArray;
import org.json.JSONObject;
import org.xmlpull.v1.XmlPullParser;

import java.net.HttpURLConnection;
import java.io.StringReader;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** What the stocks screen shows beside the prices: the past year's closes, headlines and company events. */
final class StocksExtras {
    private static final String TAG = "Stocks";
    private static final DateTimeFormatter NSE_DAY = DateTimeFormatter.ofPattern("dd-MMM-yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter SHORT = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);

    /** One stock's past. */
    static final class History {
        final TreeMap<LocalDate, Double> daily = new TreeMap<>();
        double yearLow = Double.NaN, yearHigh = Double.NaN, dayLow = Double.NaN, dayHigh = Double.NaN;
        String lastDividend;
        /** A split or bonus since the quantities were written down. */
        String split;
    }

    static final class Story {
        String title, source, when;
    }

    private StocksExtras() {
    }

    static void daily(String symbol, History h) throws Exception {
        JSONObject r = StocksData.chart(symbol, "1y", "1d", null);
        JSONArray ts = r.getJSONArray("timestamp"), closes = closes(r);
        JSONObject meta = r.getJSONObject("meta");
        h.yearLow = meta.optDouble("fiftyTwoWeekLow");
        h.yearHigh = meta.optDouble("fiftyTwoWeekHigh");
        h.dayLow = meta.optDouble("regularMarketDayLow");
        h.dayHigh = meta.optDouble("regularMarketDayHigh");
        h.daily.clear();
        for (int i = 0; i < ts.length(); i++) {
            if (!closes.isNull(i)) h.daily.put(StocksData.dayOf(ts.getLong(i) * 1000), closes.getDouble(i));
        }
        JSONObject events = r.optJSONObject("events");
        if (events == null) return;
        JSONObject div = events.optJSONObject("dividends");
        long newest = 0;
        if (div != null) for (java.util.Iterator<String> it = div.keys(); it.hasNext(); ) {
            JSONObject d = div.getJSONObject(it.next());
            if (d.getLong("date") <= newest) continue;
            newest = d.getLong("date");
            h.lastDividend = "Last dividend " + StockMath.rupees(StocksData.paisa(d.getDouble("amount"))) + " a share, "
                    + StocksData.dayOf(newest * 1000).format(SHORT);
        }
        JSONObject splits = events.optJSONObject("splits");
        LocalDate since = BuildConfig.HOLDINGS_AS_OF.isEmpty() ? LocalDate.MAX : LocalDate.parse(BuildConfig.HOLDINGS_AS_OF);
        if (splits != null) for (java.util.Iterator<String> it = splits.keys(); it.hasNext(); ) {
            JSONObject sp = splits.getJSONObject(it.next());
            LocalDate day = StocksData.dayOf(sp.getLong("date") * 1000);
            if (day.isAfter(since)) h.split = "Split or bonus " + sp.optString("splitRatio") + " on " + day.format(SHORT)
                    + ": the share count here needs updating";
        }
    }

    private static JSONArray closes(JSONObject r) throws Exception {
        return r.getJSONObject("indicators").getJSONArray("quote").getJSONObject(0).getJSONArray("close");
    }

    // ---- headlines ---------------------------------------------------------------------------------------

    /** Quote pages, and pieces telling people what to buy or sell, are left out. */
    private static final Pattern NOT_NEWS = Pattern.compile("share price|stock price|live nse|live bse|quote|price today|market cap"
            + "|\\bbuy\\b|\\bsell\\b|should you|target|multibagger|stocks? to (watch|buy)|recommend|simply wall st", Pattern.CASE_INSENSITIVE);

    static List<Story> news(StockMath.Holding h) throws Exception {
        StringBuilder any = new StringBuilder();
        for (String w : h.words) any.append(any.length() == 0 ? "" : " OR ").append('"').append(w.trim()).append('"');
        String xml = get("https://news.google.com/rss/search?q=" + android.net.Uri.encode("(" + any
                + ") (share OR shares OR stock OR results OR dividend OR order OR production) when:7d") + "&hl=en-IN&gl=IN&ceid=IN:en");
        List<Story> out = new ArrayList<>();
        for (Map<String, String> item : items(xml)) {
            String t = item.getOrDefault("title", "");
            if (NOT_NEWS.matcher(t).find()) continue;
            boolean about = false;
            for (String w : h.words) if (t.toLowerCase(Locale.ROOT).contains(w.trim().toLowerCase(Locale.ROOT))) about = true;
            if (!about) continue;
            Story s = new Story();
            int dash = t.lastIndexOf(" - ");
            s.title = dash > 20 ? t.substring(0, dash) : t;
            s.source = dash > 20 ? t.substring(dash + 3) : "";
            try {
                s.when = java.time.ZonedDateTime.parse(item.getOrDefault("pubDate", ""), DateTimeFormatter.RFC_1123_DATE_TIME)
                        .withZoneSameInstant(StocksData.INDIA).format(DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH));
            } catch (java.time.DateTimeException e) {
                s.when = "";
            }
            out.add(s);
            if (out.size() == 3) break;
        }
        return out;
    }

    // ---- company events, from the NSE's own feeds ----------------------------------------------------------

    private static final String[][] FEEDS = {
            {"Corporate_action", ""}, {"Board_Meetings", "Board meeting: "}, {"Online_announcements", "NSE filing: "}};
    private static final Pattern EX_DATE = Pattern.compile("Ex-Date:\\s*(\\d{2}-[A-Za-z]{3}-\\d{4})");
    private static final Pattern PURPOSE = Pattern.compile("PURPOSE:\\s*([^|]+)");

    /**
     * The events seen so far per symbol, soonest first, as "date|text". The NSE's feeds hold only the latest few, so
     * each one found is kept until ten days after its date.
     */
    static Map<String, List<String>> events(Context c, List<StockMath.Profile> profiles) {
        SharedPreferences p = c.getSharedPreferences("stocks", Context.MODE_PRIVATE);
        TreeMap<String, String> kept = new TreeMap<>();   // "2026-01-01|SYMBOL|text"
        try {
            JSONArray a = new JSONArray(p.getString("events", "[]"));
            for (int i = 0; i < a.length(); i++) kept.put(a.getString(i), "");
        } catch (Exception ignored) {
        }
        for (String[] feed : FEEDS) {
            try {
                for (Map<String, String> item : items(get("https://nsearchives.nseindia.com/content/RSS/" + feed[0] + ".xml"))) {
                    String title = item.getOrDefault("title", "").trim(), text = item.getOrDefault("description", "").trim();
                    for (StockMath.Profile pr : profiles) for (StockMath.Holding h : pr.holdings) {
                        // The whole company name, so a similarly named company does not match.
                        if (!title.equalsIgnoreCase(h.company) && !title.toLowerCase(Locale.ROOT).startsWith(h.company.toLowerCase(Locale.ROOT) + " -")) continue;
                        LocalDate day = LocalDate.now(StocksData.INDIA);
                        Matcher ex = EX_DATE.matcher(title);
                        String say;
                        if (ex.find()) {
                            day = LocalDate.parse(ex.group(1), NSE_DAY);
                            Matcher why = PURPOSE.matcher(text);
                            say = (why.find() ? sentence(why.group(1).trim()) : "Corporate action") + ", ex-date " + day.format(SHORT);
                        } else {
                            Matcher d = Pattern.compile("\\d{2}-[A-Za-z]{3}-\\d{4}").matcher(item.getOrDefault("pubDate", ""));
                            if (d.find()) day = LocalDate.parse(d.group(), NSE_DAY);
                            say = feed[1] + (text.length() > 120 ? text.substring(0, 117) + "…" : text);
                        }
                        kept.put(day + "|" + h.symbol + "|" + say.replace('|', ' '), "");
                    }
                }
            } catch (Exception e) {
                Log.e(TAG, "NSE feed " + feed[0] + " failed: " + e);
            }
        }
        Map<String, List<String>> out = new HashMap<>();
        JSONArray save = new JSONArray();
        String oldest = LocalDate.now(StocksData.INDIA).minusDays(10).toString();
        for (String k : kept.keySet()) {
            if (k.compareTo(oldest) < 0) continue;
            save.put(k);
            String[] f = k.split("\\|", 3);
            out.computeIfAbsent(f[1], x -> new ArrayList<>()).add(f[2]);
        }
        p.edit().putString("events", save.toString()).apply();
        return out;
    }

    /** "INTERIM DIVIDEND - RS 3 PER SHARE" as "Interim dividend - ₹3 per share". */
    private static String sentence(String s) {
        String low = s.toLowerCase(Locale.ENGLISH).replaceAll("\\br[se]\\.? ?(?=\\d)", "₹");
        return low.substring(0, 1).toUpperCase(Locale.ENGLISH) + low.substring(1);
    }

    // ---- fetching ----------------------------------------------------------------------------------------

    private static String get(String url) throws Exception {
        HttpURLConnection h = StocksData.open(url);
        try {
            return StocksData.body(h);
        } finally {
            h.disconnect();
        }
    }

    /** Each RSS item's title, description and pubDate. */
    private static List<Map<String, String>> items(String xml) throws Exception {
        List<Map<String, String>> out = new ArrayList<>();
        XmlPullParser x = Xml.newPullParser();
        x.setInput(new StringReader(xml));
        Map<String, String> item = null;
        for (int e = x.getEventType(); e != XmlPullParser.END_DOCUMENT; e = x.next()) {
            if (e == XmlPullParser.START_TAG) {
                String n = x.getName();
                if (n.equals("item")) item = new HashMap<>();
                else if (item != null && (n.equals("title") || n.equals("description") || n.equals("pubDate"))) item.put(n, x.nextText().trim());
            } else if (e == XmlPullParser.END_TAG && x.getName().equals("item") && item != null) {
                out.add(item);
                item = null;
            }
        }
        return out;
    }
}
