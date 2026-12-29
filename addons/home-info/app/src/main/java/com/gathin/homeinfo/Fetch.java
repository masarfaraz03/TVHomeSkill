package com.gathin.homeinfo;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;
import android.util.Xml;

import org.json.JSONArray;
import org.json.JSONObject;
import org.xmlpull.v1.XmlPullParser;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Fetches headlines and the USD/INR rate when they are stale, keeps them in preferences, and tells Home. Runs only
 * when Home (or the Today page) asks: no background job, no schedule of its own.
 */
final class Fetch {
    static final String TAG = "HomeInfo";
    private static final long NEWS_MS = 30 * 60_000L, RATE_MS = 6 * 3_600_000L;
    /** Stocks, their news and the USD/INR rate: off, the owner wants no market information on the TV. */
    private static final boolean MARKET = false;
    private static final int PER_FEED = 3;
    private static final long STOCKS_MS = 15 * 60_000L, WEATHER_MS = 30 * 60_000L, STOCK_NEWS_MS = 60 * 60_000L;

    /** {Yahoo Finance symbol, the name shown}, from theme_settings.xml (stocks). */
    static String[][] stocks(Context ctx) {
        String[] items = ctx.getResources().getStringArray(R.array.stocks);
        String[][] out = new String[items.length][];
        for (int i = 0; i < items.length; i++) {
            String[] p = items[i].split("\\|");
            out[i] = new String[] {p[0].trim(), p.length > 1 ? p[1].trim() : p[0].trim()};
        }
        return out;
    }

    /** {label, Google News RSS URL}: wars and strikes, India, the US, technology, geopolitics. */
    private static final String[][] FEEDS = {
            {"World", "https://news.google.com/rss/search?q=war+OR+airstrike+OR+missile+strike+OR+ceasefire+when:1d&hl=en-US&gl=US&ceid=US:en"},
            {"India", "https://news.google.com/rss?hl=en-IN&gl=IN&ceid=IN:en"},
            {"US", "https://news.google.com/rss?hl=en-US&gl=US&ceid=US:en"},
            {"Tech", "https://news.google.com/rss/headlines/section/topic/TECHNOLOGY?hl=en-US&gl=US&ceid=US:en"},
            {"Geopolitics", "https://news.google.com/rss/search?q=geopolitics+OR+sanctions+OR+diplomacy+OR+%22foreign+policy%22+OR+%22G20%22+OR+%22UN+Security+Council%22+when:1d&hl=en-US&gl=US&ceid=US:en"},
    };

    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final AtomicBoolean RUNNING = new AtomicBoolean();

    private Fetch() {
    }

    static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences("info", Context.MODE_PRIVATE);
    }

    /** Starts a refresh in the background if anything is stale; Home hears about it through notifyChange. */
    static void refreshIfStale(Context ctx) {
        SharedPreferences p = prefs(ctx);
        long now = System.currentTimeMillis();
        boolean news = now - p.getLong("news_at_v2", 0) > NEWS_MS;
        boolean rate = MARKET && now - p.getLong("rate_at", 0) > RATE_MS;
        boolean stocks = MARKET && now - p.getLong("stocks_at_v2", 0) > STOCKS_MS;
        boolean weather = now - p.getLong("weather_at", 0) > WEATHER_MS;
        boolean prayers = Prayers.stale(ctx);
        boolean stockNews = MARKET && now - p.getLong("stock_news_at_v3", 0) > STOCK_NEWS_MS;
        boolean picks = now - p.getLong("picks_at_v4", 0) > Picks.REFRESH_MS;
        boolean stories = now - p.getLong("stories_at", 0) > Stories.REFRESH_MS;
        if (!news && !rate && !stocks && !weather && !prayers && !stockNews && !picks && !stories) return;
        if (!RUNNING.compareAndSet(false, true)) return;
        Context app = ctx.getApplicationContext();
        IO.execute(() -> {
            try {
                String before = stored(app);
                if (news) fetchNews(app);
                if (rate) fetchRate(app);
                if (stocks) fetchStocks(app);
                if (weather) fetchWeather(app);
                if (prayers) Prayers.fetch(app);
                if (stockNews) fetchStockNews(app);
                before = notifyIfChanged(app, before);
                // Pictures last: they take longest, and everything above is already on screen.
                if (stories) {
                    Stories.fetch(app);
                    before = notifyIfChanged(app, before);
                }
                if (picks) {
                    Picks.fetch(app);
                    notifyIfChanged(app, before);
                }
            } finally {
                RUNNING.set(false);
            }
        });
    }

    /**
     * Tells Home only when something it shows is different. Home reads again when told, and a read starts the next
     * refresh, so telling it after a failed fetch would repeat that fetch without a pause.
     */
    private static String notifyIfChanged(Context ctx, String before) {
        String now = stored(ctx);
        if (!now.equals(before)) ctx.getContentResolver().notifyChange(InfoProvider.ITEMS, null);
        return now;
    }

    /** Everything fetched, without the times of fetching. */
    private static String stored(Context ctx) {
        StringBuilder all = new StringBuilder(Prayers.stored(ctx));
        SharedPreferences p = prefs(ctx);
        for (String key : new String[] {"news", "rate", "stocks", "weather", "stock_news", "stories", "picks"}) {
            all.append('\n').append(p.getString(key, ""));
        }
        return all.toString();
    }

    private static void fetchNews(Context ctx) {
        List<String> all = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (String[] feed : FEEDS) {
            try {
                int taken = 0;
                for (String title : titles(get(feed[1]))) {
                    String key = title.toLowerCase(Locale.ROOT);
                    if (!seen.add(key)) continue;
                    all.add(feed[0] + ": " + title);
                    if (++taken == PER_FEED) break;
                }
            } catch (Exception e) {
                Log.e(TAG, "feed " + feed[0] + " failed: " + e);
            }
        }
        if (all.isEmpty()) return;   // offline: keep the last headlines
        prefs(ctx).edit().putString("news", new JSONArray(all).toString())
                .putLong("news_at_v2", System.currentTimeMillis()).apply();
    }

    private static void fetchRate(Context ctx) {
        try {
            JSONObject o = new JSONObject(new String(get("https://open.er-api.com/v6/latest/USD"), "UTF-8"));
            double inr = o.getJSONObject("rates").getDouble("INR");
            String day = LocalDate.now().format(DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH));
            String text = String.format(Locale.ENGLISH, "1 USD = ₹%.2f INR (%s)", inr, day);
            prefs(ctx).edit().putString("rate", text).putLong("rate_at", System.currentTimeMillis()).apply();
        } catch (Exception e) {
            Log.e(TAG, "rate failed: " + e);
        }
    }

    /**
     * Each symbol's latest price against the previous trading day's close, as "name|price|previous". Yahoo
     * Finance's chart endpoint (no key): five daily bars; the previous close is the bar before the one for the
     * latest trading day.
     */
    private static void fetchStocks(Context ctx) {
        JSONArray out = new JSONArray();
        for (String[] st : stocks(ctx)) {
            try {
                JSONObject r = new JSONObject(new String(get("https://query1.finance.yahoo.com/v8/finance/chart/"
                        + st[0] + "?range=5d&interval=1d"), "UTF-8")).getJSONObject("chart").getJSONArray("result").getJSONObject(0);
                JSONObject meta = r.getJSONObject("meta");
                double price = meta.getDouble("regularMarketPrice");
                long marketTime = meta.optLong("regularMarketTime", 0);
                JSONArray ts = r.getJSONArray("timestamp");
                JSONArray closes = r.getJSONObject("indicators").getJSONArray("quote").getJSONObject(0).getJSONArray("close");
                java.time.ZoneId zone = java.time.ZoneId.of(meta.optString("exchangeTimezoneName", "Asia/Kolkata"));
                LocalDate marketDay = java.time.Instant.ofEpochSecond(marketTime).atZone(zone).toLocalDate();
                double previous = Double.NaN;
                for (int i = ts.length() - 1; i >= 0; i--) {
                    LocalDate day = java.time.Instant.ofEpochSecond(ts.getLong(i)).atZone(zone).toLocalDate();
                    if (day.isBefore(marketDay) && !closes.isNull(i)) {
                        previous = closes.getDouble(i);
                        break;
                    }
                }
                if (Double.isNaN(previous)) previous = meta.optDouble("chartPreviousClose", price);
                out.put(st[1] + "|" + price + "|" + previous + "|" + meta.optString("currency", "INR"));
            } catch (Exception e) {
                Log.e(TAG, "stock " + st[0] + " failed: " + e);
            }
        }
        if (out.length() == 0) return;
        prefs(ctx).edit().putString("stocks", out.toString()).putLong("stocks_at_v2", System.currentTimeMillis()).apply();
    }

    /**
     * The latest headline about each stock in the markets strip (Google News, India edition, last three days), as
     * "name|headline (source)". Currency pairs (INR=X) have no company news and are skipped.
     */
    private static void fetchStockNews(Context ctx) {
        JSONArray out = new JSONArray();
        String[] items = ctx.getResources().getStringArray(R.array.stocks);
        for (String item : items) {
            String[] st = item.split("\\|");
            // "-" as the words: no headlines for this one (the US funds, which have no daily news of their own).
            if (st[0].contains("=") || (st.length > 2 && st[2].trim().equals("-"))) continue;
            String name = (st.length > 1 ? st[1] : st[0]).trim();
            // Words a real headline about the company contains: the third field if given, else the name.
            String[] words = (st.length > 2 ? st[2] : name).split(",");
            try {
                StringBuilder any = new StringBuilder();
                for (String w : words) any.append(any.length() == 0 ? "" : " OR ").append('"').append(w.trim()).append('"');
                String q = "(" + any + ") (share OR stock OR shares OR results) when:3d";
                String url = "https://news.google.com/rss/search?q=" + android.net.Uri.encode(q) + "&hl=en-IN&gl=IN&ceid=IN:en";
                for (String t : titles(get(url))) {
                    String low = t.toLowerCase(Locale.ROOT);
                    // Price-quote pages and listings are not news.
                    if (low.contains("share price") || low.contains("stock price") || low.contains("live nse")
                            || low.contains("live bse") || low.contains("quote") || low.contains("price today")) continue;
                    boolean about = false;
                    for (String w : words) if (low.contains(w.trim().toLowerCase(Locale.ROOT))) about = true;
                    if (!about) continue;
                    out.put(name + "|" + t);
                    break;
                }
            } catch (Exception e) {
                Log.e(TAG, "stock news " + name + " failed: " + e);
            }
        }
        // Saved even when empty, so a quiet day does not keep old news on screen.
        prefs(ctx).edit().putString("stock_news", out.toString()).putLong("stock_news_at_v3", System.currentTimeMillis()).apply();
    }

    /**
     * The weather where the TV is: the town from the internet connection (ipwho.is), then the current temperature,
     * condition and today's high and low from Open-Meteo, in °F. Stored as "town|temp|code|high|low".
     */
    private static void fetchWeather(Context ctx) {
        try {
            SharedPreferences p = prefs(ctx);
            String lat = p.getString("lat", ""), lon = p.getString("lon", ""), town = p.getString("town", "");
            if (lat.isEmpty() || System.currentTimeMillis() - p.getLong("located_at", 0) > 24 * 3_600_000L) {
                JSONObject ip = new JSONObject(new String(get("https://ipwho.is/?fields=success,city,latitude,longitude"), "UTF-8"));
                if (ip.optBoolean("success")) {
                    lat = String.valueOf(ip.getDouble("latitude"));
                    lon = String.valueOf(ip.getDouble("longitude"));
                    town = ip.optString("city", "");
                    p.edit().putString("lat", lat).putString("lon", lon).putString("town", town)
                            .putLong("located_at", System.currentTimeMillis()).apply();
                }
            }
            if (lat.isEmpty()) return;
            JSONObject w = new JSONObject(new String(get("https://api.open-meteo.com/v1/forecast?latitude=" + lat
                    + "&longitude=" + lon + "&current=temperature_2m,weather_code&daily=temperature_2m_max,temperature_2m_min"
                    + "&temperature_unit=" + ctx.getString(R.string.temperature_unit) + "&timezone=auto&forecast_days=1"), "UTF-8"));
            JSONObject cur = w.getJSONObject("current");
            JSONObject daily = w.getJSONObject("daily");
            String text = town + "|" + Math.round(cur.getDouble("temperature_2m")) + "|" + cur.getInt("weather_code") + "|"
                    + Math.round(daily.getJSONArray("temperature_2m_max").getDouble(0)) + "|"
                    + Math.round(daily.getJSONArray("temperature_2m_min").getDouble(0)) + "|"
                    + ("celsius".equals(ctx.getString(R.string.temperature_unit)) ? "C" : "F");
            p.edit().putString("weather", text).putLong("weather_at", System.currentTimeMillis()).apply();
        } catch (Exception e) {
            Log.e(TAG, "weather failed: " + e);
        }
    }

    /** RSS item titles, "Headline - Source" turned into "Headline (Source)". */
    static List<String> titles(byte[] rss) throws Exception {
        List<String> out = new ArrayList<>();
        XmlPullParser x = Xml.newPullParser();
        x.setInput(new java.io.ByteArrayInputStream(rss), "UTF-8");
        boolean inItem = false;
        for (int e = x.getEventType(); e != XmlPullParser.END_DOCUMENT; e = x.next()) {
            if (e == XmlPullParser.START_TAG && "item".equals(x.getName())) inItem = true;
            else if (e == XmlPullParser.END_TAG && "item".equals(x.getName())) inItem = false;
            else if (e == XmlPullParser.START_TAG && inItem && "title".equals(x.getName())) {
                String t = x.nextText().trim();
                int dash = t.lastIndexOf(" - ");
                if (dash > 20) t = t.substring(0, dash) + " (" + t.substring(dash + 3) + ")";
                if (!t.isEmpty()) out.add(t);
            }
        }
        return out;
    }

    static byte[] get(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10_000);
        c.setReadTimeout(15_000);
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 11; TV) HomeInfo/1.0");
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] b = new byte[16384];
            for (int n; (n = in.read(b)) > 0; ) buf.write(b, 0, n);
            return buf.toByteArray();
        } finally {
            c.disconnect();
        }
    }
}
