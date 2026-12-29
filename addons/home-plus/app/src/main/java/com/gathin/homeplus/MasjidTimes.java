package com.gathin.homeplus;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.Html;
import android.util.Log;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The masjid's (IACC, planomasjid.org) adhan and iqama times for December 2026 to December 2027, for CalendarDream.
 * All of them ship in assets/calendar/times.json, so the calendar works offline. When online, refresh() reads the
 * masjid's monthly table again, the page the prayer app (Home Info) uses, and takes over what changed. A month is
 * only taken if it is complete and sensible; otherwise the stored one stays.
 *
 * When the prayer app is set to another place, none of that is used: the thirteen months from this one are calculated
 * for that place (api.aladhan.com), with no iqama or Jumu'ah times. With no place set at all there are no times.
 */
final class MasjidTimes {
    private static final YearMonth MASJID_FIRST = YearMonth.of(2026, 12), MASJID_LAST = YearMonth.of(2027, 12);
    /** The months the calendar offers; set by the constructor. */
    static YearMonth FIRST = MASJID_FIRST, LAST = MASJID_LAST;
    /** True: times are calculated for a place, so there is no iqama and no Jumu'ah time to show. */
    static boolean calculated;
    /** True: the prayer app has not been told where the TV is. */
    static boolean unset;
    static final String[] PRAYERS = {"Fajr", "Dhuhr", "Asr", "Maghrib", "Isha"};
    /** A day's eleven times, in the order of the masjid's table: begins and iqama in turn, with Sunrise after Fajr. */
    private static final int[] ADHAN = {0, 3, 5, 7, 9}, IQAMA = {1, 4, 6, 8, 10};
    /** Daylight saving time 2027: the Jumu'ah times change with it (the masjid's printed March 2027 page). */
    private static final LocalDate DST_FROM = LocalDate.of(2027, 3, 14), DST_TO = LocalDate.of(2027, 11, 7);

    private static final String TAG = "HomeCalendar";
    private static final long DAY_MS = 24 * 3_600_000L, RETRY_MS = 3_600_000L;
    private static final int FIRST_PAGE = 2026;
    private static final Pattern ROW = Pattern.compile("<tr[^>]*>(.*?)</tr>", Pattern.DOTALL);
    private static final Pattern CELL = Pattern.compile("<td[^>]*>(.*?)</td>", Pattern.DOTALL);
    private static final Pattern HEADING = Pattern.compile("<h4>\\s*([A-Za-z]+)\\s+(\\d{4})\\s*</h4>");
    private static final Pattern TIME = Pattern.compile("(\\d{1,2}):(\\d{2})\\s*([AP])M", Pattern.CASE_INSENSITIVE);

    private final Context ctx;
    /** Minutes after midnight, per day. */
    private volatile Map<LocalDate, int[]> days = new TreeMap<>();

    /** "city|country|method|school" for calculated times, or null for the masjid's. */
    private String place;

    MasjidTimes(Context ctx) {
        this.ctx = ctx.getApplicationContext();
        readPlace();
        calculated = place != null;
        FIRST = calculated ? YearMonth.now() : MASJID_FIRST;
        LAST = calculated ? FIRST.plusMonths(12) : MASJID_LAST;
        if (unset) return;
        if (!calculated) {
            try (InputStream in = ctx.getAssets().open("calendar/times.json")) {
                days = parse(read(in), true);
            } catch (Exception e) {
                Log.e(TAG, "stored times unreadable: " + e);
            }
        }
        File f = file();
        if (f.exists()) {
            try (InputStream in = new FileInputStream(f)) {
                Map<LocalDate, int[]> all = new TreeMap<>(days);
                all.putAll(parse(read(in), !calculated));
                days = all;
            } catch (Exception e) {
                Log.e(TAG, "updated times unreadable, using the built-in ones: " + e);
            }
        }
    }

    /** Asks the prayer app where the TV is. Without that app, the masjid's times as before. */
    private void readPlace() {
        unset = false;
        try (android.database.Cursor c = ctx.getContentResolver().query(
                android.net.Uri.parse("content://com.gathin.homeinfo/items"), new String[] {"kind", "text"}, null, null, null)) {
            while (c != null && c.moveToNext()) {
                if ("prayer_place".equals(c.getString(0))) place = c.getString(1);
                if ("location_needed".equals(c.getString(0))) unset = true;
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "prayer app not read: " + e);
        }
    }

    private File file() {
        // Each place has its own file, so one place's times are never shown for another.
        return new File(ctx.getFilesDir(), place == null ? "calendar_times.json"
                : "calendar_times_" + Integer.toHexString(place.hashCode()) + ".json");
    }

    private static Map<LocalDate, int[]> parse(String json, boolean masjid) throws Exception {
        JSONObject o = new JSONObject(json);
        Map<LocalDate, int[]> out = new TreeMap<>();
        for (java.util.Iterator<String> it = o.keys(); it.hasNext(); ) {
            String k = it.next();
            String[] p = o.getString(k).split(" ");
            int[] t = new int[11];
            for (int i = 0; i < 11; i++) t[i] = Integer.parseInt(p[i].substring(0, 2)) * 60 + Integer.parseInt(p[i].substring(2));
            if (!masjid || sensible(t)) out.put(LocalDate.parse(k), t);
        }
        return out;
    }

    // ---- what the screen shows -----------------------------------------------------------------------------

    int adhan(LocalDate d, int prayer) {
        int[] t = days.get(d);
        return t == null ? -1 : t[ADHAN[prayer]];
    }

    int iqama(LocalDate d, int prayer) {
        int[] t = days.get(d);
        return t == null ? -1 : t[IQAMA[prayer]];
    }

    /** The two Jumu'ah times on a date: 1:00 and 2:15, or 1:45 and 3:00 during daylight saving time. */
    static String[] jumuah(LocalDate d) {
        if (calculated || unset) return null;
        return !d.isBefore(DST_FROM) && d.isBefore(DST_TO) ? new String[] {"1:45", "3:00"} : new String[] {"1:00", "2:15"};
    }

    /** True if Maghrib's iqama is seven minutes after its adhan on every day of the month, as the printed note says. */
    boolean maghribSevenAfter(YearMonth m) {
        if (calculated || unset) return false;
        for (int k = 1; k <= m.lengthOfMonth(); k++) {
            if (iqama(m.atDay(k), 3) - adhan(m.atDay(k), 3) != 7) return false;
        }
        return true;
    }

    /** "6:30", without AM or PM: each prayer's part of the day is plain. */
    static String clock(int minutes) {
        if (minutes < 0) return "—";
        int h = minutes / 60 % 12;
        return String.format(Locale.ENGLISH, "%d:%02d", h == 0 ? 12 : h, minutes % 60);
    }

    // ---- the daily check -----------------------------------------------------------------------------------

    private SharedPreferences prefs() {
        return ctx.getSharedPreferences("calendar", Context.MODE_PRIVATE);
    }

    /**
     * About once a day: this month, the next, and one other in turn, so every month is looked at again within two
     * weeks. Call it off the main thread. True if a time changed.
     */
    boolean refresh() {
        if (unset) return false;
        if (calculated) return calculate();
        SharedPreferences p = prefs();
        long now = System.currentTimeMillis(), tried = p.getLong("tried", 0), ok = p.getLong("ok", 0);
        if (now >= tried && now - tried < RETRY_MS || now >= ok && now - ok < DAY_MS) return false;
        p.edit().putLong("tried", now).apply();
        YearMonth here = YearMonth.now();
        int turn = p.getInt("turn", 0);
        YearMonth[] ask = {here, here.plusMonths(1), YearMonth.of(2027, turn % 12 + 1)};
        Map<LocalDate, int[]> all = new TreeMap<>(days);
        int read = 0, changed = 0;
        for (int i = 0; i < ask.length; i++) {
            YearMonth m = ask[i];
            if (m.isBefore(FIRST) || m.isAfter(LAST) || i == 2 && (m.equals(ask[0]) || m.equals(ask[1]))) continue;
            try {
                Map<LocalDate, int[]> got = month(m);
                if (got == null) continue;
                read++;
                for (Map.Entry<LocalDate, int[]> e : got.entrySet()) {
                    if (!java.util.Arrays.equals(e.getValue(), all.get(e.getKey()))) changed++;
                }
                all.putAll(got);
            } catch (Exception e) {
                Log.w(TAG, m + " not read: " + e);
            }
        }
        Log.i(TAG, "checked the masjid's site: " + read + " months read, " + changed + " days changed");
        if (read > 0) p.edit().putLong("ok", now).putInt("turn", turn + 1).apply();
        if (changed == 0) return false;
        days = all;
        save(all);
        return true;
    }

    /** Calculated times do not change, so only months not stored yet are asked for. */
    private boolean calculate() {
        String[] p = place.split("\\|");
        Map<LocalDate, int[]> all = new TreeMap<>(days);
        boolean changed = false;
        for (YearMonth m = FIRST; !m.isAfter(LAST); m = m.plusMonths(1)) {
            if (all.containsKey(m.atEndOfMonth())) continue;
            try {
                android.net.Uri uri = android.net.Uri.parse("https://api.aladhan.com/v1/calendarByCity/" + m.getYear() + "/"
                        + m.getMonthValue()).buildUpon().appendQueryParameter("city", p[0])
                        .appendQueryParameter("country", p[1]).appendQueryParameter("method", p[2])
                        .appendQueryParameter("school", p[3]).build();
                HttpURLConnection c = (HttpURLConnection) new URL(uri.toString()).openConnection();
                c.setConnectTimeout(10_000);
                c.setReadTimeout(20_000);
                String body;
                try (InputStream in = c.getInputStream()) {
                    body = read(in);
                } finally {
                    c.disconnect();
                }
                org.json.JSONArray data = new JSONObject(body).getJSONArray("data");
                for (int i = 0; i < data.length(); i++) {
                    JSONObject timings = data.getJSONObject(i).getJSONObject("timings");
                    int[] t = new int[11];
                    for (int k = 0; k < 5; k++) t[ADHAN[k]] = t[IQAMA[k]] = minutes(timings.getString(PRAYERS[k]));
                    t[2] = minutes(timings.getString("Sunrise"));
                    all.put(m.atDay(i + 1), t);
                }
                changed = true;
            } catch (Exception e) {
                Log.w(TAG, m + " not calculated: " + e);
                break;
            }
        }
        if (!changed) return false;
        days = all;
        save(all);
        return true;
    }

    /** "05:01 (IST)" -> 301. */
    private static int minutes(String s) {
        return Integer.parseInt(s.substring(0, 2)) * 60 + Integer.parseInt(s.substring(3, 5));
    }

    private void save(Map<LocalDate, int[]> all) {
        try {
            JSONObject o = new JSONObject();
            for (Map.Entry<LocalDate, int[]> e : all.entrySet()) {
                StringBuilder s = new StringBuilder();
                for (int t : e.getValue()) s.append(s.length() == 0 ? "" : " ").append(String.format(Locale.ENGLISH, "%02d%02d", t / 60, t % 60));
                o.put(e.getKey().toString(), s.toString());
            }
            File tmp = new File(ctx.getFilesDir(), "calendar_times.tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(o.toString().getBytes("UTF-8"));
            }
            if (!tmp.renameTo(file())) Log.e(TAG, "updated times not saved");
        } catch (Exception e) {
            Log.e(TAG, "updated times not saved: " + e);
        }
    }

    /** One month from the masjid's site, or null if it is not there, not complete, or does not look right. */
    private Map<LocalDate, int[]> month(YearMonth m) throws Exception {
        // The page's address carries a year, but the site goes on using an older page: its heading decides.
        for (int year = m.getYear(); year >= FIRST_PAGE; year--) {
            String html = post("https://planomasjid.org/monthly-prayer-schedule-" + year + "/",
                    String.format(Locale.ENGLISH, "months=%02d", m.getMonthValue()));
            Matcher h = html == null ? null : HEADING.matcher(html);
            if (h == null || !h.find() || !h.group(2).equals(String.valueOf(m.getYear()))
                    || !h.group(1).equalsIgnoreCase(m.getMonth().getDisplayName(TextStyle.FULL, Locale.ENGLISH))) continue;
            Map<LocalDate, int[]> got = table(html, m);
            if (got == null) Log.w(TAG, m + ": the site's table does not look right, keeping the stored times");
            return got;
        }
        return null;
    }

    private Map<LocalDate, int[]> table(String html, YearMonth m) {
        Map<LocalDate, int[]> out = new TreeMap<>();
        Matcher r = ROW.matcher(html);
        while (r.find()) {
            List<String> c = new ArrayList<>();
            Matcher cell = CELL.matcher(r.group(1));
            while (cell.find()) c.add(Html.fromHtml(cell.group(1), Html.FROM_HTML_MODE_LEGACY).toString().trim());
            if (c.size() < 13 || !c.get(0).matches("\\d{1,2}")) continue;
            int day = Integer.parseInt(c.get(0));
            if (day < 1 || day > m.lengthOfMonth()) return null;
            LocalDate d = m.atDay(day);
            if (!c.get(1).regionMatches(true, 0, name(d.getDayOfWeek()), 0, 3)) return null;
            int[] t = new int[11];
            for (int i = 0; i < 11; i++) {
                Matcher x = TIME.matcher(c.get(i + 2));
                if (!x.matches()) return null;
                t[i] = Integer.parseInt(x.group(1)) % 12 * 60 + Integer.parseInt(x.group(2)) + (x.group(3).equalsIgnoreCase("P") ? 720 : 0);
            }
            int[] old = days.get(d);
            if (!sensible(t)) return null;
            // The sun does not move: an adhan more than a quarter of an hour from the stored one is a mistake.
            if (old != null) for (int i : ADHAN) if (Math.abs(t[i] - old[i]) > 15) return null;
            out.put(d, t);
        }
        return out.size() == m.lengthOfMonth() ? out : null;
    }

    private static String name(DayOfWeek d) {
        return d.getDisplayName(TextStyle.SHORT, Locale.ENGLISH);
    }

    /** The prayers in order, and each iqama from its adhan to three hours later. */
    private static boolean sensible(int[] t) {
        for (int i = 0; i < 5; i++) {
            if (t[ADHAN[i]] < 0 || t[IQAMA[i]] >= 1440 || t[IQAMA[i]] < t[ADHAN[i]] || t[IQAMA[i]] - t[ADHAN[i]] > 180) return false;
            if (i > 0 && t[ADHAN[i]] <= t[ADHAN[i - 1]]) return false;
        }
        return t[2] > t[0] && t[2] < t[3];
    }

    private static String post(String url, String body) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setConnectTimeout(10_000);
            c.setReadTimeout(20_000);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 11; TV) HomePlus/1.0");
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            try (OutputStream out = c.getOutputStream()) {
                out.write(body.getBytes("UTF-8"));
            }
            if (c.getResponseCode() != 200) return null;
            try (InputStream in = c.getInputStream()) {
                return read(in);
            }
        } finally {
            c.disconnect();
        }
    }

    static String read(InputStream in) throws java.io.IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        byte[] b = new byte[16384];
        for (int n; (n = in.read(b)) > 0; ) buf.write(b, 0, n);
        return buf.toString("UTF-8");
    }
}
