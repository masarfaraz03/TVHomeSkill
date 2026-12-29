package com.gathin.homeplus;

import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.net.Uri;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;
import android.service.dreams.DreamService;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.InputStream;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Home Plus's screensaver: photos of mosques and holy places (Wikimedia Commons, credited on screen) and the drawn
 * holy places, each drifting and zooming slowly before it crossfades to the next, under glass
 * tiles for the date and Hijri calendar, the weather and Wi-Fi, IACC prayer times, headlines, what is playing and
 * the markets. Any key wakes the TV. The tiles drift a little every minute so nothing burns in.
 */
public class HomeDream extends DreamService {
    private static final Uri NOW = Uri.parse("content://com.gathin.nowplaying/now");
    private static final Uri INFO = Uri.parse("content://com.gathin.homeinfo/items");
    private static final long PICTURE_MS = 20_000, FADE_MS = 2500, NEWS_MS = 7_000, DATA_MS = 60_000;
    private static final Pattern HEADLINE = Pattern.compile("^([A-Za-z]+): (.+?)(?: \\(([^()]+)\\))?$");

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Random random = new Random();
    private ImageView picA, picB;
    private boolean aOnTop = true;
    /** Asset paths, shuffled each time the screensaver starts, and each one's caption (place, author, licence). */
    private final List<String> pictures = new ArrayList<>();
    private final java.util.Map<String, String> captions = new java.util.HashMap<>();
    private TextView credit, zone, condition;
    private int picture;
    private View tiles;
    private TextView hijri, event, weatherIcon, temp, weather, wifi, nextPrayer, prayers, nowApp, nowTitle, nowArtist;
    private LinearLayout news;
    private View nowCard;
    private LinearLayout markets;
    private final List<String> headlines = new ArrayList<>();
    private int headline;
    private boolean running;
    private String zoneText = "", town = "";

    private final Runnable nextPicture = this::nextPicture;
    private final Runnable nextNews = this::nextNews;
    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            if (!running) return;
            load();
            drift();
            main.postDelayed(this, DATA_MS);
        }
    };

    @Override
    public void onAttachedToWindow() {
        super.onAttachedToWindow();
        setInteractive(false);
        setFullscreen(true);
        setScreenBright(true);
        setContentView(R.layout.dream);
        picA = findViewById(R.id.picA);
        picB = findViewById(R.id.picB);
        tiles = findViewById(R.id.tiles);
        hijri = findViewById(R.id.dHijri);
        event = findViewById(R.id.dEvent);
        weatherIcon = findViewById(R.id.dWeatherIcon);
        temp = findViewById(R.id.dTemp);
        weather = findViewById(R.id.dWeather);
        wifi = findViewById(R.id.dWifi);
        nextPrayer = findViewById(R.id.dNextPrayer);
        prayers = findViewById(R.id.dPrayers);
        news = findViewById(R.id.dNews);
        nowCard = findViewById(R.id.dNowCard);
        nowApp = findViewById(R.id.dNowApp);
        nowTitle = findViewById(R.id.dNowTitle);
        nowArtist = findViewById(R.id.dNowArtist);
        markets = findViewById(R.id.dMarkets);
        credit = findViewById(R.id.dCredit);
        zone = findViewById(R.id.dZone);
        condition = findViewById(R.id.dCondition);
        // The photos with their credits, then the drawn holy places.
        try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(getAssets().open("photos/CREDITS.txt"), "UTF-8"))) {
            for (String line; (line = r.readLine()) != null; ) {
                if (line.startsWith("#") || line.trim().isEmpty()) continue;
                String[] c = line.split("\\|");
                if (c.length < 4) continue;
                String path = "photos/" + c[0];
                pictures.add(path);
                captions.put(path, c[1] + "  ·  Photo: " + c[2] + "  ·  " + c[3] + ", Wikimedia Commons");
            }
        } catch (Exception ignored) {
        }
        try {
            String[] all = getAssets().list("wallpapers");
            if (all != null) for (String w : all) pictures.add("wallpapers/" + w);
        } catch (Exception ignored) {
        }
    }

    @Override
    public void onDreamingStarted() {
        super.onDreamingStarted();
        running = true;
        java.util.Collections.shuffle(pictures, random);
        picture = 0;
        show(picA, 0);
        main.postDelayed(nextPicture, PICTURE_MS);
        main.post(refresh);
        main.postDelayed(nextNews, NEWS_MS);
    }

    @Override
    public void onDreamingStopped() {
        running = false;
        main.removeCallbacksAndMessages(null);
        super.onDreamingStopped();
    }

    @Override
    public void onDetachedFromWindow() {
        io.shutdownNow();
        super.onDetachedFromWindow();
    }

    // ---- pictures -------------------------------------------------------------------------------------

    /**
     * Loads a picture and sets it moving: a slow zoom from one size to another while it pans a little in a random
     * direction, over the time it is on screen (the Ken Burns way), so the background is never still.
     */
    private void show(ImageView view, int index) {
        if (pictures.isEmpty()) return;
        String path = pictures.get(index % pictures.size());
        int screen = getResources().getDisplayMetrics().widthPixels;
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            try (InputStream in = getAssets().open(path)) {
                BitmapFactory.decodeStream(in, null, o);
            }
            int sample = 1;
            while (o.outWidth / (sample * 2) >= screen) sample *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = sample;
            // Photos keep full colour; the flat drawings can use half the memory.
            o.inPreferredConfig = path.startsWith("photos/") ? Bitmap.Config.ARGB_8888 : Bitmap.Config.RGB_565;
            try (InputStream in = getAssets().open(path)) {
                view.setImageBitmap(BitmapFactory.decodeStream(in, null, o));
            }
        } catch (Exception ignored) {
        }
        float d = getResources().getDisplayMetrics().density;
        float from = 1.04f + random.nextFloat() * 0.06f, to = 1.14f + random.nextFloat() * 0.08f;
        if (random.nextBoolean()) { float t = from; from = to; to = t; }   // sometimes zooming out instead
        double angle = random.nextDouble() * Math.PI * 2;
        float panX = (float) Math.cos(angle) * 34 * d, panY = (float) Math.sin(angle) * 20 * d;
        view.animate().cancel();
        view.setScaleX(from);
        view.setScaleY(from);
        view.setTranslationX(-panX);
        view.setTranslationY(-panY);
        view.animate().scaleX(to).scaleY(to).translationX(panX).translationY(panY).setDuration(PICTURE_MS + FADE_MS + 500)
                .setInterpolator(new android.view.animation.LinearInterpolator()).start();
        String caption = captions.get(path);
        credit.animate().cancel();
        credit.animate().alpha(0f).setDuration(400).withEndAction(() -> {
            credit.setText(caption == null ? "" : caption);
            credit.setVisibility(caption == null ? View.GONE : View.VISIBLE);
            credit.animate().alpha(1f).setDuration(600).start();
        }).start();
    }

    /**
     * The layers never change order (picture A, picture B, the shading, the tiles): B fades in over A, or fades out
     * to show the new picture loaded into A underneath.
     */
    private void nextPicture() {
        if (!running || pictures.size() < 2) return;
        main.postDelayed(nextPicture, PICTURE_MS);
        picture++;
        if (aOnTop) {
            show(picB, picture);
            picB.setAlpha(0f);
            picB.setAlpha(0f);
            ViewFade.in(picB, FADE_MS, () -> picA.setImageDrawable(null));
        } else {
            show(picA, picture);
            ViewFade.out(picB, FADE_MS, () -> picB.setImageDrawable(null));
        }
        aOnTop = !aOnTop;
    }

    private void drift() {
        float d = getResources().getDisplayMetrics().density;
        tiles.animate().translationX((random.nextFloat() * 2 - 1) * 14 * d)
                .translationY((random.nextFloat() * 2 - 1) * 10 * d).setDuration(2000).start();
    }

    // ---- data ------------------------------------------------------------------------------------------

    private void load() {
        hijri.setText(Hijri.today(getSharedPreferences("home", MODE_PRIVATE).getInt("hijri_adjust", getResources().getInteger(R.integer.hijri_adjust))));
        String ev = Hijri.event(getSharedPreferences("home", MODE_PRIVATE).getInt("hijri_adjust", getResources().getInteger(R.integer.hijri_adjust)));
        event.setText(ev);
        event.setVisibility(ev.isEmpty() ? View.GONE : View.VISIBLE);
        wifi.setText("📶  " + wifiName());
        java.util.TimeZone tz = java.util.TimeZone.getDefault();
        boolean dst = tz.inDaylightTime(new java.util.Date());
        int off = tz.getOffset(System.currentTimeMillis()) / 60000;
        zoneText = tz.getDisplayName(dst, java.util.TimeZone.LONG, Locale.ENGLISH) + "  ·  "
                + tz.getDisplayName(dst, java.util.TimeZone.SHORT, Locale.ENGLISH)
                + String.format(Locale.ENGLISH, "  ·  UTC%s%d%s", off < 0 ? "−" : "+", Math.abs(off) / 60,
                Math.abs(off) % 60 == 0 ? "" : String.format(Locale.ENGLISH, ":%02d", Math.abs(off) % 60));
        zone.setText(zoneText + (town.isEmpty() ? "" : "  ·  " + town));
        io.execute(() -> {
            List<String> heads = new ArrayList<>(), stocks = new ArrayList<>(), times = new ArrayList<>();
            String w = null, tomorrowFajr = null, label = null;
            try (Cursor c = getContentResolver().query(INFO, new String[] {"kind", "text"}, null, null, null)) {
                while (c != null && c.moveToNext()) {
                    String kind = c.getString(0), text = c.getString(1);
                    switch (kind) {
                        case "news": heads.add(text); break;
                        case "stock": stocks.add(text); break;
                        case "weather": w = text; break;
                        case "prayer": times.add(text); break;
                        case "prayer_tomorrow": tomorrowFajr = text; break;
                        case "prayer_label": label = text; break;
                        default:
                    }
                }
            } catch (RuntimeException ignored) {
            }
            String[] now = null;
            boolean playing = false;
            try (Cursor c = getContentResolver().query(NOW, null, null, null, null)) {
                if (c != null && c.moveToFirst()) {
                    playing = c.getInt(c.getColumnIndexOrThrow("playing")) == 1;
                    int k = c.getColumnIndex("kind");
                    now = new String[] {c.getString(c.getColumnIndexOrThrow("app")), c.getString(c.getColumnIndexOrThrow("title")),
                            c.getString(c.getColumnIndexOrThrow("artist")), k >= 0 ? c.getString(k) : "music"};
                }
            } catch (RuntimeException ignored) {
            }
            String weatherRow = w, tf = tomorrowFajr, lb = label;
            String[] nowRow = now;
            boolean p = playing;
            main.post(() -> {
                if (!running) return;
                showWeather(weatherRow);
                if (lb != null) ((TextView) findViewById(R.id.dPrayerLabel)).setText((lb + " prayer times").toUpperCase(Locale.ROOT));
                showPrayers(times, tf);
                showMarkets(HomeOptions.MARKET ? stocks : new ArrayList<>());
                if (!heads.equals(headlines)) {
                    headlines.clear();
                    headlines.addAll(heads);
                    headline = 0;
                    showNews();
                }
                // Only music that is playing, or a video to come back to.
                boolean show = nowRow != null && (p || "video".equals(nowRow[3]));
                nowCard.setVisibility(show ? View.VISIBLE : View.GONE);
                if (show) {
                    nowApp.setText(((p ? "NOW PLAYING · " : "CONTINUE WATCHING · ") + nowRow[0]).toUpperCase(Locale.ROOT));
                    nowTitle.setText(nowRow[1] == null ? nowRow[0] : "⁨" + nowRow[1] + "⁩");
                    nowArtist.setText(nowRow[2] == null ? "" : "⁨" + nowRow[2] + "⁩");
                }
            });
        });
    }

    private void showWeather(String row) {
        if (row == null) {
            temp.setText("—");
            condition.setText("");
            weather.setText("Weather loading…");
            return;
        }
        String[] p = row.split("\\|");
        if (p.length < 5) return;
        int code;
        try {
            code = Integer.parseInt(p[2]);
        } catch (NumberFormatException e) {
            code = -1;
        }
        weatherIcon.setText(icon(code));
        temp.setText(p[1] + "°" + (p.length > 5 ? p[5] : "F"));
        condition.setText(describe(code));
        weather.setText("High " + p[3] + "°  ·  Low " + p[4] + "°" + (p[0].isEmpty() ? "" : "  ·  " + p[0]));
        if (!p[0].equals(town)) {
            town = p[0];
            zone.setText(zoneText + (town.isEmpty() ? "" : "  ·  " + town));
        }
    }

    /** "Next: Isha 6:45 PM · iqamah 8:00 PM", and the day's five times in two short lines. */
    private void showPrayers(List<String> rows, String tomorrowFajr) {
        if (rows.isEmpty()) {
            nextPrayer.setText("Times loading…");
            return;
        }
        LocalTime now = LocalTime.now();
        String next = null;
        StringBuilder all = new StringBuilder();
        int n = 0;
        for (String r : rows) {
            String[] p = r.split("\\|");
            if (p.length < 3) continue;
            if (!p[0].equals("Sunrise")) {
                if (n > 0) all.append(n == 3 ? "\n" : "  ·  ");
                all.append(p[0]).append(' ').append(ampm(p[1]));
                n++;
                if (next == null && LocalTime.parse(p[1]).isAfter(now)) {
                    next = "Next: " + p[0] + " " + ampm(p[1]) + " · iqamah " + ampm(p[2]);
                }
            }
        }
        if (next == null && tomorrowFajr != null) {
            String[] p = tomorrowFajr.split("\\|");
            next = "Next: Fajr " + ampm(p[1]) + " tomorrow  ·  iqamah " + ampm(p[2]);
        }
        nextPrayer.setText(next == null ? "" : next);
        prayers.setText(all.toString());
    }

    private static String ampm(String hm) {
        LocalTime t = LocalTime.parse(hm);
        int h = t.getHour() % 12 == 0 ? 12 : t.getHour() % 12;
        return String.format(Locale.ENGLISH, "%d:%02d %s", h, t.getMinute(), t.getHour() < 12 ? "AM" : "PM");
    }

    private String marketsShown = "";
    private android.animation.ObjectAnimator marketsTicker;

    /** The markets along the bottom, running right to left without end when they are wider than the strip. */
    private void showMarkets(List<String> stocks) {
        String key = TextUtils.join("\n", stocks);
        if (key.equals(marketsShown)) return;
        marketsShown = key;
        if (marketsTicker != null) marketsTicker.cancel();
        markets.setTranslationX(0);
        markets.removeAllViews();
        addMarkets(stocks);
        View window = findViewById(R.id.dMarketsWindow);
        window.setVisibility(markets.getChildCount() == 0 ? View.GONE : View.VISIBLE);
        if (markets.getChildCount() == 0) return;
        float d = getResources().getDisplayMetrics().density;
        markets.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        int setWidth = markets.getMeasuredWidth() + Math.round(40 * d);
        int room = getResources().getDisplayMetrics().widthPixels - Math.round(120 * d);
        if (setWidth - Math.round(40 * d) <= room) return;   // it all fits: no need to move
        addMarkets(stocks);
        marketsTicker = android.animation.ObjectAnimator.ofFloat(markets, View.TRANSLATION_X, 0, -setWidth);
        marketsTicker.setDuration((long) (setWidth / (60 * d) * 1000));
        marketsTicker.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        marketsTicker.setInterpolator(new android.view.animation.LinearInterpolator());
        marketsTicker.start();
    }

    private void addMarkets(List<String> stocks) {
        float d = getResources().getDisplayMetrics().density;
        for (String st : stocks) {
            String[] p = st.split("\\|");
            if (p.length < 3) continue;
            double price, prev;
            try {
                price = Double.parseDouble(p[1]);
                prev = Double.parseDouble(p[2]);
            } catch (NumberFormatException e) {
                continue;
            }
            double pct = prev == 0 ? 0 : (price - prev) / prev * 100;
            int colour = pct > 0.005 ? 0xFF34D399 : pct < -0.005 ? 0xFFF87171 : 0xB3FFFFFF;
            String arrow = pct > 0.005 ? "▲" : pct < -0.005 ? "▼" : "•";
            TextView t = new TextView(this);
            android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder();
            String cur = p.length > 3 ? p[3] : "INR";
            String sign = "INR".equals(cur) ? "₹" : "USD".equals(cur) ? "$" : cur + " ";
            sb.append(p[0]).append(String.format(Locale.ENGLISH, " %s%,.2f ", sign, price));
            int start = sb.length();
            sb.append(String.format(Locale.ENGLISH, "%s%.2f%%", arrow, Math.abs(pct)));
            sb.setSpan(new android.text.style.ForegroundColorSpan(colour), start, sb.length(), 0);
            t.setText(sb);
            t.setTextColor(0xF2FFFFFF);
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            t.setSingleLine(true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            if (markets.getChildCount() > 0) lp.setMarginStart(Math.round(28 * d));
            markets.addView(t, lp);
        }
    }

    /** Every few seconds the list glides up by one headline; the top one goes round to the bottom. */
    private void nextNews() {
        if (!running) return;
        main.postDelayed(nextNews, NEWS_MS);
        View window = findViewById(R.id.dNewsWindow);
        if (news.getChildCount() < 2 || news.getHeight() <= window.getHeight()) return;
        View first = news.getChildAt(0);
        news.animate().translationY(-first.getHeight()).setDuration(1400)
                .setInterpolator(new android.view.animation.PathInterpolator(0.45f, 0f, 0.25f, 1f))
                .withEndAction(() -> {
                    news.removeViewAt(0);
                    news.addView(first);
                    news.setTranslationY(0);
                }).start();
    }

    /** Every headline, each in full on as many lines as it needs: a coloured topic, the title, the source. */
    private void showNews() {
        news.animate().cancel();
        news.setTranslationY(0);
        news.removeAllViews();
        if (headlines.isEmpty()) {
            news.addView(line("Headlines will appear once the TV is online."));
            return;
        }
        for (String h : headlines) {
            Matcher m = HEADLINE.matcher(h);
            android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder();
            if (m.find()) {
                sb.append(m.group(1).toUpperCase(Locale.ROOT));
                sb.setSpan(new android.text.style.ForegroundColorSpan(topicColour(m.group(1))), 0, sb.length(), 0);
                sb.setSpan(new android.text.style.RelativeSizeSpan(0.68f), 0, sb.length(), 0);
                sb.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, sb.length(), 0);
                sb.append("   ").append(m.group(2));
                if (m.group(3) != null) {
                    int st = sb.length();
                    sb.append("  ·  ").append(m.group(3));
                    sb.setSpan(new android.text.style.ForegroundColorSpan(0x8CFFFFFF), st, sb.length(), 0);
                    sb.setSpan(new android.text.style.RelativeSizeSpan(0.8f), st, sb.length(), 0);
                }
            } else {
                sb.append(h);
            }
            news.addView(line(sb));
        }
    }

    private TextView line(CharSequence text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(0xF2FFFFFF);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        t.setLineSpacing(0, 1.12f);
        float d = getResources().getDisplayMetrics().density;
        t.setPadding(0, Math.round(7 * d), 0, Math.round(7 * d));
        return t;
    }

    private static int topicColour(String topic) {
        switch (topic.toLowerCase(Locale.ROOT)) {
            case "world": return 0xFFF87171;
            case "india": return 0xFFFBBF24;
            case "us": return 0xFF60A5FA;
            case "tech": return 0xFF2DD4BF;
            case "geopolitics": return 0xFFA78BFA;
            default: return 0xFFCBD5E1;
        }
    }

    private String wifiName() {
        try {
            WifiManager wm = getApplicationContext().getSystemService(WifiManager.class);
            WifiInfo info = wm == null ? null : wm.getConnectionInfo();
            String ssid = info == null ? null : info.getSSID();
            if (ssid != null && !ssid.contains("unknown ssid")) return "Connected to " + ssid.replace("\"", "");
        } catch (SecurityException ignored) {
        }
        return "Wi-Fi";
    }

    /** WMO weather codes (Open-Meteo) as a symbol and a word. */
    private static String icon(int c) {
        if (c == 0) return LocalTime.now().getHour() >= 18 || LocalTime.now().getHour() < 6 ? "🌙" : "☀️";
        if (c <= 2) return "⛅";
        if (c == 3) return "☁️";
        if (c == 45 || c == 48) return "🌫️";
        if (c >= 51 && c <= 67 || c >= 80 && c <= 82) return "🌧️";
        if (c >= 71 && c <= 77 || c == 85 || c == 86) return "❄️";
        if (c >= 95) return "⛈️";
        return "🌡️";
    }

    private static String describe(int c) {
        if (c == 0) return "Clear";
        if (c == 1) return "Mostly clear";
        if (c == 2) return "Partly cloudy";
        if (c == 3) return "Cloudy";
        if (c == 45 || c == 48) return "Fog";
        if (c >= 51 && c <= 57) return "Drizzle";
        if (c >= 61 && c <= 67) return "Rain";
        if (c >= 71 && c <= 77) return "Snow";
        if (c >= 80 && c <= 82) return "Showers";
        if (c == 85 || c == 86) return "Snow showers";
        if (c >= 95) return "Thunderstorm";
        return "—";
    }
}
