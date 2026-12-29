package com.gathin.homeplus;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * My stocks, opened with OK on Home's stocks card: totals, each profile and each stock on one screen. Whatever the
 * remote is on (the totals, a profile or a stock) is what the facts, events and headlines below are about.
 * Current prices every 15 seconds while the NSE is open; the official closes otherwise. Information only.
 */
public class StocksActivity extends Activity {
    private static final int GREEN = 0xFF34D399, RED = 0xFFF87171, SOFT = 0xB3FFFFFF;
    private static final long LIVE_MS = 15_000L, NEWS_MS = 30 * 60_000L, AWAKE_MS = 30 * 60_000L;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH);

    /** A line of the table, or the totals: what it covers and the texts to fill. */
    private static final class Row {
        String title;
        final List<StockMath.Holding> holdings = new ArrayList<>();
        View view;
        TextView price, change, day, value, overall, note;
        View bar;
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private ExecutorService io;
    private final List<StockMath.Profile> profiles = StocksData.profiles();
    private final List<Row> rows = new ArrayList<>();
    private Row picked;
    private StocksData.Snapshot snap;
    // Filled on the io thread, handed over whole to the main one.
    private Map<String, StocksExtras.History> history = new HashMap<>();
    private Map<String, List<StocksExtras.Story>> news = new HashMap<>();
    private Map<String, List<String>> events = new HashMap<>();
    private boolean shown;
    private long newsAt, lastKey;
    private LocalDate dailyFor;
    private TextView status;
    private TextView[] tileValue = new TextView[4], tileNote = new TextView[4];
    private LinearLayout facts, side;
    private float d;
    private Typeface regular, medium;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        d = getResources().getDisplayMetrics().density;
        regular = getResources().getFont(R.font.outfit_regular);
        medium = getResources().getFont(R.font.outfit_medium);
        setContentView(build());
        lastKey = SystemClock.elapsedRealtime();
    }

    @Override
    protected void onStart() {
        super.onStart();
        shown = true;
        io = Executors.newSingleThreadExecutor();
        snap = StocksData.cached(this);
        if (snap != null) showPrices();
        main.post(tick);
    }

    @Override
    protected void onStop() {
        shown = false;
        main.removeCallbacks(tick);
        io.shutdownNow();
        super.onStop();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        lastKey = SystemClock.elapsedRealtime();
        return super.dispatchKeyEvent(e);
    }

    // ---- fetching ----------------------------------------------------------------------------------------

    private final Runnable tick = this::fetch;

    private void fetch() {
        if (!shown || io.isShutdown()) return;
        Map<String, StocksExtras.History> had = history;
        boolean wantNews = newsAt == 0 || SystemClock.elapsedRealtime() - newsAt > NEWS_MS;
        LocalDate hadDaily = dailyFor;
        io.execute(() -> {
            StocksData.Snapshot s = StocksData.refresh(getApplicationContext());
            main.post(() -> {
                if (!shown) return;
                snap = s;
                if (s != null) showPrices();
                main.removeCallbacks(tick);
                main.postDelayed(tick, StocksData.nextMs(s, LIVE_MS));
            });
            if (s == null) return;
            if (!s.day.equals(hadDaily) || wantNews) {
                Map<String, StocksExtras.History> now = new HashMap<>(had);
                boolean all = true;
                for (StockMath.Profile p : profiles) for (StockMath.Holding h : p.holdings) {
                    try {
                        StocksExtras.History n = new StocksExtras.History();
                        StocksExtras.daily(h.symbol, n);
                        now.put(h.symbol, n);
                    } catch (Exception e) {
                        all = false;
                        android.util.Log.e("Stocks", "history " + h.symbol + " failed: " + e);
                    }
                }
                boolean gotAll = all;
                main.post(() -> {
                    history = now;
                    if (gotAll) dailyFor = s.day;
                    if (shown) showPrices();
                });
            }
            if (!wantNews) return;
            Map<String, List<StocksExtras.Story>> stories = new HashMap<>();
            for (StockMath.Profile p : profiles) for (StockMath.Holding h : p.holdings) {
                try {
                    stories.put(h.symbol, StocksExtras.news(h));
                } catch (Exception e) {
                    android.util.Log.e("Stocks", "news " + h.symbol + " failed: " + e);
                }
            }
            Map<String, List<String>> ev = StocksExtras.events(getApplicationContext(), profiles);
            main.post(() -> {
                news = stories;
                events = ev;
                newsAt = SystemClock.elapsedRealtime();
                if (shown) showSide();
            });
        });
    }

    // ---- showing -----------------------------------------------------------------------------------------

    private StockMath.Totals totals(List<StockMath.Holding> of) {
        StockMath.Totals t = new StockMath.Totals();
        for (StockMath.Holding h : of) t.add(h, snap.prices.get(h.symbol).quote);
        return t;
    }

    private void showPrices() {
        status.setText((snap.kind == StocksData.LIVE && !snap.stale ? "● " : "") + snap.label());
        status.setTextColor(snap.stale || snap.lagMs > 120_000 ? 0xFFE9C46A : snap.kind == StocksData.LIVE ? GREEN : 0xE6FFFFFF);
        // The screen stays on while prices are moving and someone has used the remote in the last half hour.
        boolean awake = snap.kind == StocksData.LIVE && SystemClock.elapsedRealtime() - lastKey < AWAKE_MS;
        if (awake) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        double widest = 1;
        for (StocksData.Price p : snap.prices.values()) widest = Math.max(widest, Math.abs(change(p.quote)));
        for (Row r : rows) {
            StockMath.Totals t = totals(r.holdings);
            if (r.note == null && r.price == null) {   // the totals
                tileValue[0].setText(StockMath.rupees(t.value));
                tileNote[0].setText(rows.size() - 1 - profiles.size() + " stocks");
                fill(tileValue[1], StockMath.signed(t.day), t.day.signum());
                fill(tileNote[1], pct(t.dayPct(), t.day.signum()), t.day.signum());
                fill(tileValue[2], StockMath.signed(t.overall()), t.overall().signum());
                fill(tileNote[2], pct(t.overallPct(), t.overall().signum()), t.overall().signum());
                tileValue[3].setText(StockMath.rupees(t.invested));
                tileNote[3].setText("cost of all shares");
                continue;
            }
            fill(r.day, StockMath.signed(t.day), t.day.signum());
            r.value.setText(StockMath.rupees(t.value));
            fill(r.overall, StockMath.signed(t.overall()) + "  " + pct(t.overallPct(), t.overall().signum()), t.overall().signum());
            if (r.note != null) {
                r.note.setText(trendLine(r, t));
                continue;
            }
            StocksData.Price p = snap.prices.get(r.holdings.get(0).symbol);
            int sign = p.quote.price.compareTo(p.quote.previous);
            r.price.setText(StockMath.rupees(p.quote.price) + (snap.kind != StocksData.LIVE ? ""
                    : !p.day.equals(snap.day) ? "  no trade yet" : "  " + Instant.ofEpochMilli(p.at).atZone(StocksData.INDIA).format(CLOCK)));
            double c = change(p.quote);
            fill(r.change, pct(c, sign), sign);
            r.bar.getLayoutParams().width = Math.max(px(2), Math.round(px(60) * (float) (Math.abs(c) / widest)));
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(px(3));
            g.setColor(colour(sign));
            r.bar.setBackground(g);
            r.bar.requestLayout();
        }
        showDetail();
    }

    private static double change(StockMath.Quote q) {
        return StockMath.pct(q.price.subtract(q.previous), q.previous);
    }

    /** "Mostly SYMBOL · 5 days ▼ 1.90%": which stock moved the day's total most, and the week. Facts only. */
    private String trendLine(Row r, StockMath.Totals t) {
        StringBuilder b = new StringBuilder();
        StockMath.Holding most = null;
        java.math.BigDecimal top = java.math.BigDecimal.ZERO;
        for (StockMath.Holding h : r.holdings) {
            StockMath.Quote q = snap.prices.get(h.symbol).quote;
            java.math.BigDecimal move = h.qty.multiply(q.price.subtract(q.previous));
            if (move.signum() == t.day.signum() && move.abs().compareTo(top) > 0) {
                top = move.abs();
                most = h;
            }
        }
        if (most != null) b.append("Mostly ").append(most.name);
        double[] v = series(r.holdings, 6, true);
        if (v.length == 6) {
            double c = (v[5] - v[0]) / v[0] * 100;
            b.append(b.length() > 0 ? " · " : "").append("5 days ").append(pct(c, (int) Math.signum(c)));
        }
        return b.toString();
    }

    /** What today's shares were worth (or their profit or loss) at each of the last n daily closes; the newest price last. */
    private double[] series(List<StockMath.Holding> of, int n, boolean value) {
        TreeSet<LocalDate> days = new TreeSet<>();
        for (StockMath.Holding h : of) {
            StocksExtras.History x = history.get(h.symbol);
            if (x == null || x.daily.isEmpty()) return new double[0];
            days.addAll(x.daily.keySet());
        }
        days.add(snap.day);
        // Start where every stock has a price.
        for (StockMath.Holding h : of) days = new TreeSet<>(days.tailSet(history.get(h.symbol).daily.firstKey()));
        List<LocalDate> list = new ArrayList<>(days);
        list = list.subList(Math.max(0, list.size() - n), list.size());
        double[] out = new double[list.size()];
        for (int i = 0; i < out.length; i++) for (StockMath.Holding h : of) {
            double price = list.get(i).equals(snap.day) ? snap.prices.get(h.symbol).quote.price.doubleValue()
                    : history.get(h.symbol).daily.floorEntry(list.get(i)).getValue();
            out[i] += h.qty.doubleValue() * price - (value ? 0 : h.invested.doubleValue());
        }
        return out;
    }

    /** What is known about the picked stock, or one line for each stock of a profile or the totals. */
    private void showDetail() {
        if (snap == null) return;
        facts.removeAllViews();
        facts.addView(text(picked.title, 13, 0xFFFFFFFF, medium));
        boolean one = picked.holdings.size() == 1;
        for (StockMath.Holding h : picked.holdings) {
            StocksExtras.History x = history.get(h.symbol);
            if (x == null) {
                addLine(facts, "Loading…", SOFT, 1);
                break;
            }
            String day = String.format(Locale.ENGLISH, "₹%,.2f to ₹%,.2f", x.dayLow, x.dayHigh);
            String year = String.format(Locale.ENGLISH, "₹%,.2f to ₹%,.2f", x.yearLow, x.yearHigh);
            if (one) {
                addLine(facts, "Average cost   ₹" + String.format(Locale.ENGLISH, "%,.2f", h.invested.divide(h.qty, 2, java.math.RoundingMode.HALF_UP)), 0xE6FFFFFF, 1);
                addLine(facts, "Day's range   " + day, 0xE6FFFFFF, 1);
                addLine(facts, "52-week range   " + year, 0xE6FFFFFF, 1);
                double[] v = series(picked.holdings, 6, true);
                if (v.length == 6) {
                    double c = (v[5] - v[0]) / v[0] * 100;
                    addLine(facts, "Over 5 market days   " + pct(c, (int) Math.signum(c)), colour((int) Math.signum(c)), 1);
                }
                if (x.lastDividend != null) addLine(facts, x.lastDividend, 0xE6FFFFFF, 2);
            } else {
                addLine(facts, h.name + "   52 weeks " + year, 0xE6FFFFFF, 1);
            }
        }
        showSide();
    }

    private void showSide() {
        side.removeAllViews();
        if (picked == null) return;
        int room = 4;
        boolean one = picked.holdings.size() == 1;
        side.addView(text("Events and news", 13, 0xFFFFFFFF, medium));
        for (StockMath.Holding h : picked.holdings) {
            StocksExtras.History x = history.get(h.symbol);
            if (x != null && x.split != null) {
                sideLine((one ? "" : h.name + ": ") + x.split, 0xFFE9C46A, 2);
                room--;
            }
            List<String> ev = events.get(h.symbol);
            if (ev != null) for (int i = 0; i < Math.min(ev.size(), one ? 2 : 1); i++) {
                sideLine((one ? "" : h.name + ": ") + ev.get(i), 0xFFE9C46A, 2);
                room--;
            }
        }
        int before = room;
        for (int i = 0; i < 3 && room > 0; i++) for (StockMath.Holding h : picked.holdings) {
            List<StocksExtras.Story> st = news.get(h.symbol);
            if (st == null || i >= st.size() || room <= 0) continue;
            StocksExtras.Story s = st.get(i);
            sideLine(s.title + "  (" + s.source + (s.when.isEmpty() ? "" : ", " + s.when) + ")", 0xE6FFFFFF, 2);
            room--;
        }
        if (room == before) sideLine(newsAt == 0 ? "Loading headlines…" : "No headlines this week", SOFT, 1);
    }

    private void sideLine(String s, int colour, int lines) {
        addLine(side, s, colour, lines);
    }

    private void addLine(LinearLayout to, String s, int colour, int lines) {
        TextView t = text(s, 12, colour, regular);
        t.setSingleLine(false);
        t.setMaxLines(lines);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = px(5);
        to.addView(t, lp);
    }

    private static int colour(int sign) {
        return sign > 0 ? GREEN : sign < 0 ? RED : SOFT;
    }

    private static String pct(double v, int sign) {
        return (sign > 0 ? "▲ " : sign < 0 ? "▼ " : "• ") + String.format(Locale.ENGLISH, "%.2f%%", Math.abs(v));
    }

    private static void fill(TextView t, String s, int sign) {
        t.setText(s);
        t.setTextColor(colour(sign));
    }

    // ---- building ----------------------------------------------------------------------------------------

    private int px(float dp) {
        return Math.round(dp * d);
    }

    private TextView text(String s, float sp, int colour, Typeface face) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(colour);
        t.setTypeface(face);
        t.setSingleLine(true);
        t.setIncludeFontPadding(false);
        t.setFontFeatureSettings("tnum");
        return t;
    }

    /** A tonal surface with a white rim when the remote is on it. */
    private StateListDrawable surface(int colour, float radius) {
        StateListDrawable s = new StateListDrawable();
        GradientDrawable on = new GradientDrawable(), off = new GradientDrawable();
        on.setCornerRadius(px(radius));
        on.setColor(0xFF3A3D47);
        on.setStroke(px(2), 0xFFFFFFFF);
        off.setCornerRadius(px(radius));
        off.setColor(colour);
        s.addState(new int[] {android.R.attr.state_focused}, on);
        s.addState(new int[] {}, off);
        return s;
    }

    private void focusable(Row r, View v) {
        r.view = v;
        v.setFocusable(true);
        v.setOnFocusChangeListener((x, focused) -> {
            if (!focused || picked == r) return;
            picked = r;
            showDetail();
        });
        rows.add(r);
    }

    private View build() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(px(34), px(16), px(34), px(12));

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        // The date sits by the title: the TV draws its mute sign over the top right corner.
        head.addView(text("My stocks", 20, 0xFFFFFFFF, medium));
        status = text("Getting prices…", 13, 0xE6FFFFFF, medium);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-2, -2);
        sl.setMarginStart(px(18));
        head.addView(status, sl);
        root.addView(head, new LinearLayout.LayoutParams(-1, px(28)));

        // The totals.
        Row all = new Row();
        all.title = "All stocks";
        for (StockMath.Profile p : profiles) all.holdings.addAll(p.holdings);
        LinearLayout tiles = new LinearLayout(this);
        tiles.setBackground(surface(0xFF262830, 20));
        tiles.setPadding(px(18), px(8), px(18), px(8));
        String[] names = {"Current value", "Day gain", "Overall profit or loss", "Invested"};
        for (int i = 0; i < 4; i++) {
            LinearLayout t = new LinearLayout(this);
            t.setOrientation(LinearLayout.VERTICAL);
            t.addView(text(names[i], 11, SOFT, regular));
            tileValue[i] = text("", 19, 0xFFFFFFFF, medium);
            tileNote[i] = text("", 11, SOFT, regular);
            t.addView(tileValue[i]);
            t.addView(tileNote[i]);
            tiles.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        }
        focusable(all, tiles);
        picked = all;
        root.addView(tiles, below(6));

        // Column names, then each profile with its stocks.
        LinearLayout cols = line(null, 16);
        for (int i = 0; i < COLUMNS.length; i++) cell(cols, text(COLUMNS[i], 10, SOFT, regular), i);
        root.addView(cols, below(6));
        for (StockMath.Profile p : profiles) {
            Row r = new Row();
            r.title = p.name;
            r.holdings.addAll(p.holdings);
            LinearLayout v = line(surface(0xFF262830, 14), 27);
            cell(v, text(p.name, 13, 0xFFFFFFFF, medium), 0);
            r.note = text("", 11, 0xD9FFFFFF, regular);
            v.addView(r.note, new LinearLayout.LayoutParams(0, -2, WIDTHS[1] + WIDTHS[2]));
            numbers(r, v, medium);
            focusable(r, v);
            root.addView(v, below(4));
            for (StockMath.Holding h : p.holdings) {
                Row s = new Row();
                s.title = h.name;
                s.holdings.add(h);
                LinearLayout w = line(surface(0x00000000, 14), 27);
                LinearLayout name = new LinearLayout(this);
                name.setGravity(Gravity.CENTER_VERTICAL);
                name.addView(text(h.name, 13, 0xFFFFFFFF, regular));
                name.addView(text("   " + StockMath.rupees(h.qty).replaceAll("^₹|\\.00$", "") + " at ₹"
                        + String.format(Locale.ENGLISH, "%,.2f", h.invested.divide(h.qty, 2, java.math.RoundingMode.HALF_UP)), 10, SOFT, regular));
                cell(w, name, 0);
                s.price = text("", 13, 0xFFFFFFFF, medium);
                cell(w, s.price, 1);
                LinearLayout ch = new LinearLayout(this);
                ch.setGravity(Gravity.CENTER_VERTICAL);
                s.change = text("", 12, SOFT, regular);
                ch.addView(s.change, new LinearLayout.LayoutParams(px(58), -2));
                s.bar = new View(this);
                ch.addView(s.bar, new LinearLayout.LayoutParams(px(2), px(6)));
                cell(w, ch, 2);
                numbers(s, w, regular);
                focusable(s, w);
                root.addView(w, below(1));
            }
        }

        // Facts about what the remote is on, and what is going on with the company.
        LinearLayout bottom = new LinearLayout(this);
        facts = new LinearLayout(this);
        facts.setOrientation(LinearLayout.VERTICAL);
        facts.setBackground(surface(0xFF262830, 20));
        facts.setPadding(px(18), px(9), px(16), px(8));
        bottom.addView(facts, new LinearLayout.LayoutParams(0, -1, 1));

        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setBackground(surface(0xFF262830, 20));
        right.setPadding(px(16), px(9), px(16), px(8));
        side = new LinearLayout(this);
        side.setOrientation(LinearLayout.VERTICAL);
        right.addView(side, new LinearLayout.LayoutParams(-1, 0, 1));
        right.addView(text("Information only, not investment advice.", 10, SOFT, regular));
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(0, -1, 1.7f);
        rl.setMarginStart(px(10));
        bottom.addView(right, rl);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, 0, 1);
        bl.topMargin = px(8);
        root.addView(bottom, bl);
        return root;
    }

    private static final String[] COLUMNS = {"Stock", "Price", "Change", "Day gain", "Current value", "Overall profit or loss"};
    private static final float[] WIDTHS = {1.55f, 1.15f, 1.15f, 0.95f, 1.0f, 1.45f};

    private LinearLayout line(android.graphics.drawable.Drawable back, int height) {
        LinearLayout l = new LinearLayout(this);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setPadding(px(18), 0, px(12), 0);
        l.setMinimumHeight(px(height));
        if (back != null) l.setBackground(back);
        return l;
    }

    private void cell(LinearLayout to, View v, int column) {
        to.addView(v, new LinearLayout.LayoutParams(0, -2, WIDTHS[column]));
    }

    private void numbers(Row r, LinearLayout to, Typeface face) {
        r.day = text("", 12.5f, SOFT, face);
        r.value = text("", 12.5f, 0xFFFFFFFF, face);
        r.overall = text("", 12.5f, SOFT, face);
        cell(to, r.day, 3);
        cell(to, r.value, 4);
        cell(to, r.overall, 5);
    }

    private LinearLayout.LayoutParams below(float gap) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = px(gap);
        return lp;
    }
}
