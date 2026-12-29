package com.gathin.homeinfo;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;

import org.json.JSONArray;

/**
 * What Home shows (the launcher's info_package): rows of kind "news" (the ticker), "rate" and "word" (the line under
 * it). Each query also starts a refresh when the data is stale. Exported without a permission: it holds only public
 * headlines, a public rate and the word of the day.
 */
public class InfoProvider extends ContentProvider {
    static final Uri ITEMS = Uri.parse("content://com.gathin.homeinfo/items");

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
        MatrixCursor c = new MatrixCursor(new String[] {"kind", "text"});
        if (getContext() == null) return c;
        // content://com.gathin.homeinfo/prayers/2027-01-15: the stored times of one day, to check them over adb.
        java.util.List<String> path = uri.getPathSegments();
        if (path.size() == 2 && path.get(0).equals("prayers")) {
            try {
                java.util.List<String[]> day = Prayers.day(getContext(), java.time.LocalDate.parse(path.get(1)));
                if (day != null) for (String[] t : day) c.addRow(new Object[] {"prayer", t[0] + "|" + t[1] + "|" + t[2]});
            } catch (java.time.format.DateTimeParseException ignored) {
            }
            return c;
        }
        SharedPreferences p = Fetch.prefs(getContext());
        try {
            JSONArray news = new JSONArray(p.getString("news", "[]"));
            for (int i = 0; i < news.length(); i++) c.addRow(new Object[] {"news", news.getString(i)});
        } catch (org.json.JSONException ignored) {
        }
        String rate = p.getString("rate", "");
        if (!rate.isEmpty()) c.addRow(new Object[] {"rate", rate});
        c.addRow(new Object[] {"word", Words.today()});
        c.addRow(new Object[] {"quran", Words.quranToday()});
        try {
            JSONArray stocks = new JSONArray(p.getString("stocks", "[]"));
            for (int i = 0; i < stocks.length(); i++) c.addRow(new Object[] {"stock", stocks.getString(i)});
        } catch (org.json.JSONException ignored) {
        }
        try {
            JSONArray sn = new JSONArray(p.getString("stock_news", "[]"));
            for (int i = 0; i < sn.length(); i++) c.addRow(new Object[] {"stock_news", sn.getString(i)});
            JSONArray picks = new JSONArray(p.getString("picks", "[]"));
            for (int i = 0; i < picks.length(); i++) c.addRow(new Object[] {"pick", picks.getString(i)});
            JSONArray stories = new JSONArray(p.getString("stories", "[]"));
            for (int i = 0; i < stories.length(); i++) c.addRow(new Object[] {"story", stories.getString(i)});
        } catch (org.json.JSONException ignored) {
        }
        String weather = p.getString("weather", "");
        if (!weather.isEmpty()) c.addRow(new Object[] {"weather", weather});
        Prayers.keepScheduled(getContext());
        // Today's times as "name|begins|iqama", tomorrow's Fajr, and the next adhan.
        java.util.List<String[]> today = Prayers.day(getContext(), java.time.LocalDate.now());
        if (today != null) for (String[] t : today) c.addRow(new Object[] {"prayer", t[0] + "|" + t[1] + "|" + t[2]});
        java.util.List<String[]> tomorrow = Prayers.day(getContext(), java.time.LocalDate.now().plusDays(1));
        if (tomorrow != null && !tomorrow.isEmpty()) {
            String[] f = tomorrow.get(0);
            c.addRow(new Object[] {"prayer_tomorrow", f[0] + "|" + f[1] + "|" + f[2]});
        }
        c.addRow(new Object[] {"prayer_label", Place.label(getContext())});
        // Nobody has said where the TV is: Home opens LocationActivity.
        if (Place.needed(getContext())) c.addRow(new Object[] {"location_needed", "1"});
        // Calculated times: the calendar screensaver works out its months for the same place.
        if (Place.ALADHAN.equals(Place.source(getContext()))) {
            c.addRow(new Object[] {"prayer_place", Place.city(getContext()) + "|" + Place.country(getContext()) + "|"
                    + Place.method(getContext()) + "|" + Place.school(getContext())});
        }
        // Where the weather is for, "lat|lon|town|C or F", once Fetch has looked it up.
        if (!p.getString("lat", "").isEmpty()) {
            c.addRow(new Object[] {"coords", p.getString("lat", "") + "|" + p.getString("lon", "") + "|"
                    + p.getString("town", "") + "|" + ("celsius".equals(getContext().getString(R.string.temperature_unit)) ? "C" : "F")});
        }
        boolean on = Prayers.enabled(getContext());
        c.addRow(new Object[] {"adhan_enabled", on ? "1" : "0"});
        c.addRow(new Object[] {"adhan_test", "1"});   // call("test_adhan") works
        String next = Prayers.next(getContext());
        if (on && !next.isEmpty()) c.addRow(new Object[] {"adhan_next", next});
        c.setNotificationUri(getContext().getContentResolver(), ITEMS);
        Fetch.refreshIfStale(getContext());
        return c;
    }

    private static final String HOME = "com.gathin.homeplus";

    /**
     * call("set_adhan", "1" or "0"): Home's adhan switch.
     * call("test_adhan"): plays the adhan once now; "started" false with a "reason" (playing or prayer) when it may not.
     */
    @Override
    public android.os.Bundle call(String method, String arg, android.os.Bundle extras) {
        android.os.Bundle out = new android.os.Bundle();
        if ("set_adhan".equals(method) && getContext() != null) {
            Prayers.setEnabled(getContext(), "1".equals(arg));
            getContext().getContentResolver().notifyChange(ITEMS, null);
            out.putBoolean("enabled", Prayers.enabled(getContext()));
        }
        if ("test_adhan".equals(method) && getContext() != null) {
            // Sounds on the TV, so only Home may ask (getCallingPackage is checked by the system against the caller).
            if (!HOME.equals(getCallingPackage())) throw new SecurityException("test_adhan is for " + HOME);
            String no = AdhanService.startTest(getContext());
            out.putBoolean("started", no == null);
            if (no != null) out.putString("reason", no);
        }
        return out;
    }

    /** content://com.gathin.homeinfo/poster/<name> (a pick's poster) or /story/<name> (a story's picture), read-only. */
    @Override
    public android.os.ParcelFileDescriptor openFile(Uri uri, String mode) throws java.io.FileNotFoundException {
        String name = uri.getLastPathSegment();
        if (getContext() == null || name == null || !name.matches("[0-9a-f\\-]{1,12}\\.img")
                || uri.getPathSegments().size() != 2) {
            throw new java.io.FileNotFoundException(String.valueOf(uri));
        }
        String kind = uri.getPathSegments().get(0);
        String folder = "poster".equals(kind) ? "posters" : "story".equals(kind) ? "stories" : null;
        if (folder == null) throw new java.io.FileNotFoundException(String.valueOf(uri));
        java.io.File f = new java.io.File(new java.io.File(getContext().getFilesDir(), folder), name);
        return android.os.ParcelFileDescriptor.open(f, android.os.ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public String getType(Uri uri) { return null; }
    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int delete(Uri uri, String s, String[] a) { return 0; }
    @Override public int update(Uri uri, ContentValues v, String s, String[] a) { return 0; }
}
