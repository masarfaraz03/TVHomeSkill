package com.gathin.homeinfo;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.text.Html;
import android.util.Log;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * IACC (Islamic Association of Collin County, planomasjid.org) prayer times: the monthly table its website
 * publishes, kept for this month and next, and an exact alarm for the next adhan at each prayer's start time.
 */
final class Prayers {
    static final String[] NAMES = {"Fajr", "Dhuhr", "Asr", "Maghrib", "Isha"};
    /** Columns of the IACC table: Date, Day, then begins/iqama pairs with Sunrise after Fajr. */
    private static final int[] BEGINS = {2, 5, 7, 9, 11}, IQAMA = {3, 6, 8, 10, 12};
    private static final long REFRESH_MS = 24 * 3_600_000L;
    private static final Pattern ROW = Pattern.compile("<tr[^>]*>(.*?)</tr>", Pattern.DOTALL);
    private static final Pattern CELL = Pattern.compile("<td[^>]*>(.*?)</td>", Pattern.DOTALL);
    private static final Pattern HEADING = Pattern.compile("<h4>\\s*([A-Za-z]+)\\s+(\\d{4})\\s*</h4>");
    private static final DateTimeFormatter AMPM = DateTimeFormatter.ofPattern("hh:mm a", Locale.ENGLISH);

    private Prayers() {
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences("prayers", Context.MODE_PRIVATE);
    }

    static boolean stale(Context ctx) {
        SharedPreferences p = prefs(ctx);
        return System.currentTimeMillis() - p.getLong("at", 0) > REFRESH_MS
                || !p.getString("days", "{}").contains(LocalDate.now().plusMonths(1).withDayOfMonth(1).toString());
    }

    /** This month's and next month's times, merged into {"2026-11-02": {"Fajr": ["05:38","06:00"], ...}}. */
    static void fetch(Context ctx) {
        if ("aladhan".equals(ctx.getString(R.string.prayer_source))) {
            fetchAladhan(ctx);
            return;
        }
        try {
            JSONObject days = new JSONObject(prefs(ctx).getString("days", "{}"));
            LocalDate today = LocalDate.now();
            for (LocalDate month : new LocalDate[] {today.withDayOfMonth(1), today.plusMonths(1).withDayOfMonth(1)}) {
                String html = post("https://planomasjid.org/monthly-prayer-schedule-" + month.getYear() + "/",
                        String.format(Locale.ENGLISH, "months=%02d", month.getMonthValue()));
                if (html == null) continue;
                Matcher h = HEADING.matcher(html);
                if (!h.find() || !h.group(2).equals(String.valueOf(month.getYear()))
                        || !h.group(1).equalsIgnoreCase(month.getMonth().getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH))) {
                    continue;   // the site answered with another month: keep what we have
                }
                Matcher r = ROW.matcher(html);
                while (r.find()) {
                    List<String> cells = new ArrayList<>();
                    Matcher c = CELL.matcher(r.group(1));
                    while (c.find()) cells.add(Html.fromHtml(c.group(1), Html.FROM_HTML_MODE_LEGACY).toString().trim());
                    if (cells.size() < 13) continue;
                    int day;
                    try {
                        day = Integer.parseInt(cells.get(0));
                    } catch (NumberFormatException e) {
                        continue;
                    }
                    JSONObject times = new JSONObject();
                    for (int i = 0; i < NAMES.length; i++) {
                        times.put(NAMES[i], new org.json.JSONArray()
                                .put(hm(cells.get(BEGINS[i]))).put(hm(cells.get(IQAMA[i]))));
                    }
                    times.put("Sunrise", new org.json.JSONArray().put(hm(cells.get(4))).put(hm(cells.get(4))));
                    days.put(month.withDayOfMonth(day).toString(), times);
                }
            }
            // Drop days before yesterday.
            for (Iterator<String> it = days.keys(); it.hasNext(); ) {
                if (LocalDate.parse(it.next()).isBefore(today.minusDays(1))) it.remove();
            }
            if (days.length() > 0) {
                prefs(ctx).edit().putString("days", days.toString()).putLong("at", System.currentTimeMillis()).apply();
            }
        } catch (Exception e) {
            Log.e(Fetch.TAG, "IACC times failed: " + e);
        }
        schedule(ctx);
    }

    /**
     * Calculated times for the city in theme_settings.xml from api.aladhan.com (no key): this month and next. There
     * is no iqamah in a calculation, so the iqamah column repeats the start time.
     */
    private static void fetchAladhan(Context ctx) {
        try {
            JSONObject days = new JSONObject(prefs(ctx).getString("days", "{}"));
            LocalDate today = LocalDate.now();
            for (LocalDate month : new LocalDate[] {today.withDayOfMonth(1), today.plusMonths(1).withDayOfMonth(1)}) {
                android.net.Uri uri = android.net.Uri.parse("https://api.aladhan.com/v1/calendarByCity/" + month.getYear()
                        + "/" + month.getMonthValue()).buildUpon()
                        .appendQueryParameter("city", ctx.getString(R.string.prayer_city))
                        .appendQueryParameter("country", ctx.getString(R.string.prayer_country))
                        .appendQueryParameter("method", String.valueOf(ctx.getResources().getInteger(R.integer.prayer_method)))
                        .appendQueryParameter("school", String.valueOf(ctx.getResources().getInteger(R.integer.prayer_school)))
                        .build();
                String body = get(uri.toString());
                if (body == null) continue;
                org.json.JSONArray data = new JSONObject(body).getJSONArray("data");
                for (int i = 0; i < data.length(); i++) {
                    JSONObject d = data.getJSONObject(i);
                    String[] g = d.getJSONObject("date").getJSONObject("gregorian").getString("date").split("-");
                    LocalDate date = LocalDate.of(Integer.parseInt(g[2]), Integer.parseInt(g[1]), Integer.parseInt(g[0]));
                    JSONObject t = d.getJSONObject("timings");
                    JSONObject times = new JSONObject();
                    for (String n : new String[] {"Fajr", "Sunrise", "Dhuhr", "Asr", "Maghrib", "Isha"}) {
                        String hm = t.getString(n).substring(0, 5);   // "05:01 (IST)" -> "05:01"
                        times.put(n, new org.json.JSONArray().put(hm).put(hm));
                    }
                    days.put(date.toString(), times);
                }
            }
            for (Iterator<String> it = days.keys(); it.hasNext(); ) {
                if (LocalDate.parse(it.next()).isBefore(today.minusDays(1))) it.remove();
            }
            if (days.length() > 0) {
                prefs(ctx).edit().putString("days", days.toString()).putLong("at", System.currentTimeMillis()).apply();
            }
        } catch (Exception e) {
            Log.e(Fetch.TAG, "Aladhan times failed: " + e);
        }
        schedule(ctx);
    }

    private static String get(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10_000);
        c.setReadTimeout(20_000);
        c.setRequestProperty("User-Agent", "HomeInfo/1.0 (Android TV)");
        try {
            if (c.getResponseCode() != 200) return null;
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream buf = new ByteArrayOutputStream();
                byte[] b = new byte[16384];
                for (int n; (n = in.read(b)) > 0; ) buf.write(b, 0, n);
                return buf.toString("UTF-8");
            }
        } finally {
            c.disconnect();
        }
    }

    /** "05:38 AM" -> "05:38", "05:37 PM" -> "17:37". */
    private static String hm(String ampm) {
        return LocalTime.parse(ampm.toUpperCase(Locale.ENGLISH), AMPM).toString();
    }

    /** {name, begins, iqama} for the five prayers (and Sunrise) of a day, or null when the table lacks it. */
    static List<String[]> day(Context ctx, LocalDate date) {
        try {
            JSONObject days = new JSONObject(prefs(ctx).getString("days", "{}"));
            JSONObject t = days.optJSONObject(date.toString());
            if (t == null) return null;
            List<String[]> out = new ArrayList<>();
            for (String n : new String[] {"Fajr", "Sunrise", "Dhuhr", "Asr", "Maghrib", "Isha"}) {
                org.json.JSONArray a = t.optJSONArray(n);
                if (a != null) out.add(new String[] {n, a.getString(0), a.getString(1)});
            }
            return out;
        } catch (Exception e) {
            return null;
        }
    }

    /** The owner's switch on Home: off cancels the pending adhan and schedules none. */
    static boolean enabled(Context ctx) {
        return prefs(ctx).getBoolean("enabled", true);
    }

    static void setEnabled(Context ctx, boolean on) {
        prefs(ctx).edit().putBoolean("enabled", on).apply();
        if (on) {
            schedule(ctx);
        } else {
            ctx.getSystemService(AlarmManager.class).cancel(PendingIntent.getBroadcast(ctx, 1,
                    new Intent(ctx, AdhanService.AdhanReceiver.class),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
            ctx.stopService(new Intent(ctx, AdhanService.class));
            Log.e(Fetch.TAG, "adhan turned off");
        }
    }

    /** One exact alarm for the next adhan (each prayer's start time); the receiver sets the following one. */
    static void schedule(Context ctx) {
        if (!enabled(ctx)) return;
        LocalDateTime now = LocalDateTime.now();
        for (int add = 0; add < 3; add++) {
            List<String[]> times = day(ctx, now.toLocalDate().plusDays(add));
            if (times == null) continue;
            for (String[] t : times) {
                if (t[0].equals("Sunrise")) continue;
                LocalDateTime at = now.toLocalDate().plusDays(add).atTime(LocalTime.parse(t[1]));
                if (!at.isAfter(now)) continue;
                long ms = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
                AlarmManager am = ctx.getSystemService(AlarmManager.class);
                PendingIntent pi = PendingIntent.getBroadcast(ctx, 1,
                        new Intent(ctx, AdhanService.AdhanReceiver.class).putExtra("prayer", t[0]).putExtra("at", ms),
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms, pi);
                prefs(ctx).edit().putString("next", t[0] + "|" + t[1] + "|" + at.toLocalDate()).apply();
                Log.e(Fetch.TAG, "adhan scheduled: " + t[0] + " " + at);
                return;
            }
        }
    }

    static String next(Context ctx) {
        return prefs(ctx).getString("next", "");
    }

    private static String post(String url, String body) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10_000);
        c.setReadTimeout(20_000);
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 11; TV) HomeInfo/1.0");
        c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
        try (OutputStream out = c.getOutputStream()) {
            out.write(body.getBytes("UTF-8"));
        }
        try {
            if (c.getResponseCode() != 200) return null;
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream buf = new ByteArrayOutputStream();
                byte[] b = new byte[16384];
                for (int n; (n = in.read(b)) > 0; ) buf.write(b, 0, n);
                return buf.toString("UTF-8");
            }
        } finally {
            c.disconnect();
        }
    }
}
