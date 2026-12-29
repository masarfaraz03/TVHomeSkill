package com.gathin.homeplus;

import android.content.Context;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * The greeting over Home the first time it is seen each morning; any button closes it. It is part of Home's own window,
 * so the Azaan screen, which is another, always comes over it. A line without real data is left out.
 */
final class Morning extends FrameLayout {
    private final TextView hello, clock, date;
    private final LinearLayout rows;
    private final float density;

    Morning(Context c) {
        super(c);
        density = getResources().getDisplayMetrics().density;
        setBackgroundColor(0xFF0A0B0E);
        ImageView picture = new ImageView(c);
        picture.setScaleType(ImageView.ScaleType.CENTER_CROP);
        try {
            String[] all = c.getAssets().list("wallpapers");
            if (all != null && all.length > 0) {
                java.util.Arrays.sort(all);
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inPreferredConfig = android.graphics.Bitmap.Config.RGB_565;
                try (java.io.InputStream in = c.getAssets().open("wallpapers/" + all[LocalDateTime.now().getDayOfYear() % all.length])) {
                    picture.setImageBitmap(BitmapFactory.decodeStream(in, null, o));
                }
            }
        } catch (java.io.IOException noPicture) { }
        addView(picture, new LayoutParams(-1, -1));
        View shade = new View(c);
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[] {0xF50A0B0E, 0xE00A0B0E, 0x590A0B0E}));
        addView(shade, new LayoutParams(-1, -1));

        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        hello = text(24, 0xFFE9C46A, R.font.outfit_medium);
        clock = text(84, Color.WHITE, R.font.outfit_light);
        clock.setIncludeFontPadding(false);
        date = text(18, 0xD9FFFFFF, R.font.outfit_regular);
        rows = new LinearLayout(c);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setPadding(0, dp(18), 0, 0);
        TextView close = text(13, 0x99FFFFFF, R.font.outfit_regular);
        close.setText("Press any button to go to Home");
        close.setPadding(0, dp(20), 0, 0);
        for (View v : new View[] {hello, clock, date, rows, close}) col.addView(v);
        addView(col, new LayoutParams(dp(660), -2, Gravity.CENTER_VERTICAL | Gravity.START));
        ((LayoutParams) col.getLayoutParams()).setMarginStart(dp(56));
        setAlpha(0f);
        animate().alpha(1f).setDuration(600).start();
    }

    void time(String who, String hijri) {
        LocalDateTime now = LocalDateTime.now();
        int h = now.getHour();
        hello.setText((h < 12 ? "Good morning" : h < 17 ? "Good afternoon" : "Good evening") + (who.isEmpty() ? "" : ", " + who));
        clock.setText(now.format(DateTimeFormatter.ofPattern("h:mm", Locale.ENGLISH)));
        date.setText(now.format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH)) + "  ·  " + hijri);
    }

    /** One line: what it is about, the main fact, and a smaller remark in its own colour. Null facts are left out. */
    void lines(Object[][] all) {
        rows.removeAllViews();
        for (Object[] l : all) {
            if (l == null || l[1] == null) continue;
            LinearLayout row = new LinearLayout(getContext());
            row.setPadding(0, dp(7), 0, dp(7));
            row.setGravity(Gravity.TOP);
            TextView name = text(14, 0x99FFFFFF, R.font.outfit_medium);
            name.setText((String) l[0]);
            name.setPadding(0, dp(3), 0, 0);
            row.addView(name, new LinearLayout.LayoutParams(dp(104), -2));
            LinearLayout both = new LinearLayout(getContext());
            both.setOrientation(LinearLayout.VERTICAL);
            TextView main = text(18, Color.WHITE, R.font.outfit_regular);
            main.setText((String) l[1]);
            both.addView(main);
            if (l[2] != null) {
                TextView more = text(14, (Integer) l[3], R.font.outfit_regular);
                more.setText((String) l[2]);
                both.addView(more);
            }
            row.addView(both, new LinearLayout.LayoutParams(0, -2, 1f));
            rows.addView(row);
        }
    }

    private TextView text(float sp, int colour, int font) {
        TextView t = new TextView(getContext());
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(colour);
        t.setTypeface(getResources().getFont(font));
        t.setFontFeatureSettings("tnum");
        return t;
    }

    private int dp(float v) { return Math.round(v * density); }

    /**
     * Now and today where the TV is, from Open-Meteo (free, no key): {"68°F and clear in Town", "High 72° · low 41° ·
     * 0% chance of rain"}; null if it can't be had. The prayer app says where: "lat|lon|town|C or F".
     */
    static String[] weather(android.content.Context ctx) {
        try {
            String at = null;
            try (android.database.Cursor c = ctx.getContentResolver().query(
                    android.net.Uri.parse("content://com.gathin.homeinfo/items"), new String[] {"kind", "text"}, null, null, null)) {
                while (c != null && c.moveToNext()) if ("coords".equals(c.getString(0))) at = c.getString(1);
            }
            if (at == null) at = BuildConfig.WEATHER_PLACE;
            if (at.isEmpty()) return null;
            String[] p = at.split("\\|", -1);
            boolean celsius = "C".equals(p[3]);
            JSONObject o = new JSONObject(StocksData.body(StocksData.open("https://api.open-meteo.com/v1/forecast?latitude=" + p[0]
                    + "&longitude=" + p[1] + "&current=temperature_2m,weather_code&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max"
                    + "&temperature_unit=" + (celsius ? "celsius" : "fahrenheit") + "&timezone=auto&forecast_days=1")));
            JSONObject c = o.getJSONObject("current"), d = o.getJSONObject("daily");
            return new String[] {Math.round(c.getDouble("temperature_2m")) + "°" + p[3] + " and " + sky(c.getInt("weather_code"))
                    + (p[2].isEmpty() ? "" : " in " + p[2]),
                    "High " + Math.round(d.getJSONArray("temperature_2m_max").getDouble(0)) + "°  ·  low " + Math.round(d.getJSONArray("temperature_2m_min").getDouble(0))
                            + "°  ·  " + d.getJSONArray("precipitation_probability_max").optInt(0) + "% chance of rain"};
        } catch (Exception e) {
            Log.w("Morning", "no weather: " + e);
            return null;
        }
    }

    private static String sky(int c) {
        return c == 0 ? "clear" : c <= 2 ? "partly cloudy" : c == 3 ? "cloudy" : c <= 48 ? "foggy" : c <= 57 ? "drizzling"
                : c <= 67 ? "raining" : c <= 77 ? "snowing" : c <= 82 ? "showery" : c <= 86 ? "snow showers" : "stormy";
    }
}
