package com.gathin.homeplus;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Prices for the owner's Indian stocks, fetched by the TV itself. While the NSE is open: Yahoo Finance's current
 * price, against the previous official close. Otherwise the official closes from the NSE's own end-of-day file
 * (sec_bhavdata_full), which also gives the previous close. Only stock symbols ever leave the TV.
 */
final class StocksData {
    static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");
    private static final String TAG = "Stocks";
    private static final DateTimeFormatter FILE_DAY = DateTimeFormatter.ofPattern("ddMMyyyy", Locale.ENGLISH);
    private static final DateTimeFormatter SHORT = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH);
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH);

    /** Where a price comes from. */
    static final int LIVE = 0, OFFICIAL = 1, PENDING = 2;

    static final class Price {
        StockMath.Quote quote;
        /** When this price was made, in ms; the market day it belongs to. */
        long at;
        LocalDate day;
    }

    static final class Snapshot {
        final Map<String, Price> prices = new HashMap<>();
        /** LIVE: the market is open. OFFICIAL: NSE closes. PENDING: closed, but the NSE has not put out its file yet. */
        int kind;
        /** The market day shown. */
        LocalDate day;
        /** How far the newest price was behind the real time when it was fetched (LIVE only). */
        long lagMs;
        long fetchedAt;
        /** The last fetch failed, so this is the one before it. */
        boolean stale;

        /** "LIVE · 11:42 AM India", "NSE close · Thu 24 Dec". */
        String label() {
            String s;
            if (kind == LIVE) {
                long newest = 0;
                for (Price p : prices.values()) newest = Math.max(newest, p.at);
                String at = Instant.ofEpochMilli(newest).atZone(INDIA).format(CLOCK) + " India";
                s = lagMs > 120_000 ? "Delayed " + Math.round(lagMs / 60_000.0) + " min · " + at : "Live · " + at;
            } else if (kind == OFFICIAL) {
                s = "NSE close · " + day.format(SHORT);
            } else {
                s = "Closed · last price " + day.format(SHORT) + ", official close not out yet";
            }
            return stale ? "Offline · saved: " + s : s;
        }
    }

    private static Snapshot last;

    private StocksData() {
    }

    static List<StockMath.Profile> profiles() {
        return StockMath.parse(BuildConfig.HOLDINGS);
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("stocks", Context.MODE_PRIVATE);
    }

    /** The newest prices held, from this run or the one before; null if there have never been any. */
    static synchronized Snapshot cached(Context c) {
        if (last == null) last = load(c);
        return last;
    }

    /** Fetches now, on the caller's background thread. Falls back to the saved prices, marked stale. */
    static synchronized Snapshot refresh(Context c) {
        try {
            Snapshot s = fetch(c);
            last = s;
            save(c, s);
            return s;
        } catch (Exception e) {
            Log.e(TAG, "refresh failed: " + e);
            Snapshot s = cached(c);
            if (s != null) s.stale = true;
            return s;
        }
    }

    /** How long to wait before the next refresh: often while the market is open, seldom otherwise. */
    static long nextMs(Snapshot s, long liveMs) {
        if (s == null || s.stale) return 60_000L;
        if (s.kind == LIVE) return liveMs;
        java.time.ZonedDateTime now = java.time.ZonedDateTime.now(INDIA);
        int m = now.getHour() * 60 + now.getMinute();
        // Around the opening bell look every minute, so the view turns live by itself.
        if (now.getDayOfWeek().getValue() <= 5 && m >= 9 * 60 + 10 && m <= 9 * 60 + 30) return 60_000L;
        return s.kind == PENDING ? 10 * 60_000L : 15 * 60_000L;
    }

    private static Snapshot fetch(Context c) throws Exception {
        Set<String> symbols = new HashSet<>();
        for (StockMath.Profile p : profiles()) for (StockMath.Holding h : p.holdings) symbols.add(h.symbol);
        long[] serverTime = {System.currentTimeMillis()};
        Map<String, JSONObject> charts = new HashMap<>();
        LocalDate day = null, before = null;
        boolean open = false;
        long newest = 0;
        for (String sym : symbols) {
            JSONObject r = chart(sym, "10d", "1d", serverTime);
            charts.put(sym, r);
            JSONObject meta = r.getJSONObject("meta");
            long at = meta.getLong("regularMarketTime") * 1000;
            newest = Math.max(newest, at);
            LocalDate d = dayOf(at);
            if (day == null || d.isAfter(day)) day = d;
            JSONObject hours = meta.getJSONObject("currentTradingPeriod").getJSONObject("regular");
            if (serverTime[0] >= hours.getLong("start") * 1000 && serverTime[0] < hours.getLong("end") * 1000) open = true;
        }
        // On a holiday the hours can say open, but no price is from today.
        open = open && day.equals(dayOf(serverTime[0]));
        for (JSONObject r : charts.values()) {
            JSONArray ts = r.getJSONArray("timestamp");
            for (int i = 0; i < ts.length(); i++) {
                LocalDate d = dayOf(ts.getLong(i) * 1000);
                if (d.isBefore(day) && (before == null || d.isAfter(before))) before = d;
            }
        }
        Snapshot s = new Snapshot();
        s.day = day;
        s.fetchedAt = serverTime[0];
        Map<String, BigDecimal[]> official = open ? null : closes(c, day, symbols);
        s.kind = open ? LIVE : official != null ? OFFICIAL : PENDING;
        Map<String, BigDecimal[]> earlier = official != null ? null : closes(c, before, symbols);
        if (official == null && earlier == null) throw new IOException("no official previous close for " + before);
        for (String sym : symbols) {
            Price p = new Price();
            if (official != null) {
                BigDecimal[] row = official.get(sym);   // {previous close, close}
                p.quote = new StockMath.Quote(row[1], row[0]);
                p.day = day;
                p.at = day.atTime(15, 30).atZone(INDIA).toInstant().toEpochMilli();
            } else {
                JSONObject meta = charts.get(sym).getJSONObject("meta");
                BigDecimal previous = earlier.get(sym)[1];
                p.at = meta.getLong("regularMarketTime") * 1000;
                p.day = dayOf(p.at);
                // Not traded yet today: still at the previous close, so no gain or loss for the day.
                p.quote = new StockMath.Quote(p.day.equals(day) ? paisa(meta.getDouble("regularMarketPrice")) : previous, previous);
            }
            s.prices.put(sym, p);
        }
        if (open) s.lagMs = Math.max(0, serverTime[0] - newest);
        return s;
    }

    /** Yahoo sends binary fractions (65.0999984); NSE prices are whole paise. */
    static BigDecimal paisa(double d) {
        return BigDecimal.valueOf(d).setScale(2, RoundingMode.HALF_UP);
    }

    static LocalDate dayOf(long ms) {
        return Instant.ofEpochMilli(ms).atZone(INDIA).toLocalDate();
    }

    /**
     * {previous close, close} per symbol from the NSE's file for that day, kept once fetched; null if the NSE has not
     * published it. Any other failure is thrown, so a bad connection is never taken for "not published".
     */
    private static Map<String, BigDecimal[]> closes(Context c, LocalDate day, Set<String> symbols) throws Exception {
        if (day == null) return null;
        SharedPreferences p = prefs(c);
        String saved = p.getString("nse:" + day, null);
        Map<String, BigDecimal[]> out = new HashMap<>();
        if (saved != null) {
            JSONObject o = new JSONObject(saved);
            for (String sym : symbols) {
                JSONArray a = o.optJSONArray(sym);
                if (a != null) out.put(sym, new BigDecimal[] {new BigDecimal(a.getString(0)), new BigDecimal(a.getString(1))});
            }
            if (out.size() == symbols.size()) return out;
            out.clear();
        }
        HttpURLConnection h = open("https://nsearchives.nseindia.com/products/content/sec_bhavdata_full_" + day.format(FILE_DAY) + ".csv");
        try {
            if (h.getResponseCode() == 404) return null;
            // SYMBOL, SERIES, DATE1, PREV_CLOSE, OPEN_PRICE, HIGH_PRICE, LOW_PRICE, LAST_PRICE, CLOSE_PRICE, …
            String want = day.format(DateTimeFormatter.ofPattern("dd-MMM-yyyy", Locale.ENGLISH));
            try (BufferedReader in = new BufferedReader(new InputStreamReader(h.getInputStream(), StandardCharsets.UTF_8))) {
                String head = in.readLine();
                if (head == null || !head.replace(" ", "").startsWith("SYMBOL,SERIES,DATE1,PREV_CLOSE,OPEN_PRICE,HIGH_PRICE,LOW_PRICE,LAST_PRICE,CLOSE_PRICE")) {
                    throw new IOException("the NSE file has changed: " + head);
                }
                for (String line; (line = in.readLine()) != null; ) {
                    int comma = line.indexOf(',');
                    if (comma < 0 || !symbols.contains(line.substring(0, comma).trim())) continue;
                    String[] f = line.split(",");
                    String series = f[1].trim();
                    if (!(series.equals("EQ") || series.equals("BE")) || !f[2].trim().equalsIgnoreCase(want)) continue;
                    out.put(f[0].trim(), new BigDecimal[] {new BigDecimal(f[3].trim()), new BigDecimal(f[8].trim())});
                }
            }
        } finally {
            h.disconnect();
        }
        if (out.size() != symbols.size()) throw new IOException("the NSE file for " + day + " lacks some of the stocks");
        JSONObject o = new JSONObject();
        for (Map.Entry<String, BigDecimal[]> e : out.entrySet()) {
            o.put(e.getKey(), new JSONArray().put(e.getValue()[0].toPlainString()).put(e.getValue()[1].toPlainString()));
        }
        SharedPreferences.Editor ed = p.edit().putString("nse:" + day, o.toString());
        // The last ten days are plenty.
        TreeMap<String, Object> days = new TreeMap<>();
        for (String k : p.getAll().keySet()) if (k.startsWith("nse:")) days.put(k, k);
        while (days.size() > 9) ed.remove(days.pollFirstEntry().getKey());
        ed.apply();
        return out;
    }

    /** One symbol's chart from Yahoo Finance; the answer's Date header is the clock, as the TV's may be off. */
    static JSONObject chart(String symbol, String range, String interval, long[] serverTime) throws Exception {
        return chartOf(symbol + ".NS", range, interval, serverTime);
    }

    static JSONObject chartOf(String yahooSymbol, String range, String interval, long[] serverTime) throws Exception {
        HttpURLConnection h = open("https://query1.finance.yahoo.com/v8/finance/chart/" + yahooSymbol + "?range=" + range
                + "&interval=" + interval + "&events=div,splits");
        try {
            String text = body(h);
            if (serverTime != null && h.getDate() > 0) serverTime[0] = h.getDate();
            return new JSONObject(text).getJSONObject("chart").getJSONArray("result").getJSONObject(0);
        } finally {
            h.disconnect();
        }
    }

    static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setConnectTimeout(10_000);
        h.setReadTimeout(15_000);
        h.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 11; TV) HomePlus/1.0");
        return h;
    }

    static String body(HttpURLConnection h) throws IOException {
        if (h.getResponseCode() != 200) throw new FileNotFoundException(h.getURL().getHost() + " answered " + h.getResponseCode());
        try (InputStream in = h.getInputStream()) {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] b = new byte[16384];
            for (int n; (n = in.read(b)) > 0; ) buf.write(b, 0, n);
            return buf.toString("UTF-8");
        }
    }

    private static void save(Context c, Snapshot s) throws Exception {
        JSONObject prices = new JSONObject();
        for (Map.Entry<String, Price> e : s.prices.entrySet()) {
            Price p = e.getValue();
            prices.put(e.getKey(), new JSONArray().put(p.quote.price.toPlainString()).put(p.quote.previous.toPlainString())
                    .put(p.at).put(p.day.toString()));
        }
        prefs(c).edit().putString("snapshot", new JSONObject().put("kind", s.kind).put("day", s.day.toString())
                .put("lag", s.lagMs).put("at", s.fetchedAt).put("prices", prices).toString()).apply();
    }

    private static Snapshot load(Context c) {
        try {
            JSONObject o = new JSONObject(prefs(c).getString("snapshot", ""));
            Snapshot s = new Snapshot();
            s.kind = o.getInt("kind");
            s.day = LocalDate.parse(o.getString("day"));
            s.lagMs = o.getLong("lag");
            s.fetchedAt = o.getLong("at");
            JSONObject prices = o.getJSONObject("prices");
            for (StockMath.Profile pr : profiles()) for (StockMath.Holding h : pr.holdings) {
                JSONArray a = prices.getJSONArray(h.symbol);
                Price p = new Price();
                p.quote = new StockMath.Quote(new BigDecimal(a.getString(0)), new BigDecimal(a.getString(1)));
                p.at = a.getLong(2);
                p.day = LocalDate.parse(a.getString(3));
                s.prices.put(h.symbol, p);
            }
            // A live price from an earlier run is only ever a saved one until the next fetch.
            s.stale = s.kind == LIVE;
            return s;
        } catch (Exception e) {
            return null;
        }
    }
}
