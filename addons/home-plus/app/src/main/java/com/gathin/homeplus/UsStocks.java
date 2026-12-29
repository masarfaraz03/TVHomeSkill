package com.gathin.homeplus;

import android.content.Context;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The owner's US stocks and the price each open sell order waits for. The TV has no link to the broker: quantities,
 * costs and sell prices are a dated copy in us_stocks.txt in this app's own folder, put there over ADB (see README).
 * Prices come from Yahoo Finance, by symbol only. Nothing here can place or change an order.
 */
final class UsStocks {
    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");
    private static final DateTimeFormatter SHORT = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH);

    static final class Stock {
        String symbol;
        BigDecimal qty, cost, sell;   // sell: null without an open sell order
        BigDecimal price, previous;

        BigDecimal day() {
            return qty.multiply(price.subtract(previous));
        }

        BigDecimal profit() {
            return qty.multiply(price.subtract(cost));
        }

        double dayPct() {
            return StockMath.pct(price.subtract(previous), previous);
        }

        /** How far the price still has to rise to reach the sell price, in percent of the price now. */
        double gapPct() {
            return StockMath.pct(sell.subtract(price), price);
        }
    }

    static final class Snapshot {
        final List<Stock> stocks = new ArrayList<>();
        LocalDate asOf, day;
        boolean live, stale;
        long at, lagMs;

        String label() {
            String s = !live ? "US close · " + day.format(SHORT)
                    : (lagMs > 120_000 ? "Delayed " + Math.round(lagMs / 60_000.0) + " min · " : "Live · ")
                    + Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH));
            return stale ? "Offline · saved: " + s : s;
        }
    }

    private static Snapshot last;

    private UsStocks() {
    }

    private static Snapshot read(Context c) throws Exception {
        File f = new File(c.getExternalFilesDir(null), "us_stocks.txt");
        if (!f.exists()) return null;
        Snapshot s = new Snapshot();
        for (String line : new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).split("\n")) {
            line = line.trim();
            if (line.startsWith("asof=")) s.asOf = LocalDate.parse(line.substring(5));
            else if (!line.isEmpty()) {
                String[] p = line.split("\\|");
                Stock st = new Stock();
                st.symbol = p[0];
                st.qty = new BigDecimal(p[1]);
                st.cost = new BigDecimal(p[2]);
                st.sell = p.length > 3 && !p[3].isEmpty() ? new BigDecimal(p[3]) : null;
                s.stocks.add(st);
            }
        }
        return s.stocks.isEmpty() || s.asOf == null ? null : s;
    }

    /** Fresh prices, on a background thread; the last ones marked stale if that fails; null if there are none. */
    static synchronized Snapshot refresh(Context c) {
        try {
            Snapshot s = read(c);
            if (s == null) return last = null;
            long[] now = {System.currentTimeMillis()};
            boolean open = false;
            List<JSONObject> charts = new ArrayList<>();
            for (Stock st : s.stocks) {
                JSONObject r = StocksData.chartOf(st.symbol, "10d", "1d", now);
                charts.add(r);
                JSONObject meta = r.getJSONObject("meta"), hours = meta.getJSONObject("currentTradingPeriod").getJSONObject("regular");
                s.at = Math.max(s.at, meta.getLong("regularMarketTime") * 1000);
                if (now[0] >= hours.getLong("start") * 1000 && now[0] < hours.getLong("end") * 1000) open = true;
            }
            s.day = dayOf(s.at);
            s.live = open && s.day.equals(dayOf(now[0]));
            s.lagMs = Math.max(0, now[0] - s.at);
            for (int i = 0; i < s.stocks.size(); i++) {
                Stock st = s.stocks.get(i);
                JSONObject r = charts.get(i), meta = r.getJSONObject("meta");
                JSONArray ts = r.getJSONArray("timestamp"), closes = r.getJSONObject("indicators").getJSONArray("quote").getJSONObject(0).getJSONArray("close");
                for (int k = ts.length() - 1; k >= 0 && st.previous == null; k--) {
                    if (dayOf(ts.getLong(k) * 1000).isBefore(s.day) && !closes.isNull(k)) st.previous = cents(closes.getDouble(k));
                }
                if (st.previous == null) throw new java.io.IOException("no previous close for " + st.symbol);
                st.price = cents(meta.getDouble("regularMarketPrice"));
                // Not traded yet today: the price is still the previous close.
                if (dayOf(meta.getLong("regularMarketTime") * 1000).isBefore(s.day)) st.previous = st.price;
            }
            return last = s;
        } catch (Exception e) {
            Log.e("Stocks", "US refresh failed: " + e);
            if (last != null) last.stale = true;
            return last;
        }
    }

    static long nextMs(Snapshot s) {
        if (s == null) return 15 * 60_000L;
        if (s.live || s.stale) return 60_000L;
        ZonedDateTime n = ZonedDateTime.now(NEW_YORK);
        int m = n.getHour() * 60 + n.getMinute();
        return n.getDayOfWeek().getValue() <= 5 && m >= 9 * 60 + 25 && m <= 9 * 60 + 45 ? 60_000L : 15 * 60_000L;
    }

    /** Yahoo's binary fractions back to the price itself; US shares can trade at a hundredth of a cent. */
    private static BigDecimal cents(double d) {
        return BigDecimal.valueOf(d).setScale(4, RoundingMode.HALF_UP);
    }

    private static LocalDate dayOf(long ms) {
        return Instant.ofEpochMilli(ms).atZone(NEW_YORK).toLocalDate();
    }

    static String dollars(BigDecimal v) {
        BigDecimal a = v.abs().stripTrailingZeros();
        if (a.scale() < 2) a = a.setScale(2, RoundingMode.UNNECESSARY);
        return (v.signum() < 0 ? "-" : "") + "$" + a.toPlainString();
    }

    static String signed(BigDecimal v) {
        return (v.signum() > 0 ? "+" : "") + dollars(v);
    }
}
