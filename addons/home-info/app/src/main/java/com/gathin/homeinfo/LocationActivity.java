package com.gathin.homeinfo;

import android.app.Activity;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * "Where are you?": asks for the city, country and calculation method, shows today's times for them, and saves them
 * only when the person agrees. The city and country are filled in from the internet connection as a first guess.
 */
public class LocationActivity extends Activity {
    /** api.aladhan.com's calculation methods. */
    private static final int[] METHODS = {2, 3, 1, 4, 5, 8, 9, 10, 11, 13, 15, 16};
    private static final String[] METHOD_NAMES = {"ISNA (North America)", "Muslim World League",
            "Karachi (India, Pakistan, Bangladesh)", "Umm al-Qura (Makkah)", "Egyptian", "Gulf", "Kuwait", "Qatar",
            "Singapore", "Turkey (Diyanet)", "Moonsighting Committee", "Dubai"};

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private EditText city, country;
    private Button method, school, check, use;
    private TextView result;
    private int chosenMethod, chosenSchool;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);
        chosenMethod = Place.method(this);
        chosenSchool = Place.school(this);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xFF0B1220);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setGravity(Gravity.CENTER_HORIZONTAL);
        list.setPadding(dp(48), dp(28), dp(48), dp(28));
        scroll.addView(list);
        setContentView(scroll);

        list.addView(text("Where are you?", 30, 0xFFFFFFFF));
        list.addView(text("Prayer times and the adhan follow this place.", 17, 0xB3FFFFFF));
        city = field(list, "City", EditorInfo.IME_ACTION_NEXT);
        country = field(list, "Country", EditorInfo.IME_ACTION_DONE);
        method = button(list, "", v -> {
            chosenMethod = METHODS[(index(chosenMethod) + 1) % METHODS.length];
            changed();
        });
        school = button(list, "", v -> {
            chosenSchool = 1 - chosenSchool;
            changed();
        });
        check = button(list, "Show today's times", v -> check());
        result = text("", 18, 0xFFE9C46A);
        list.addView(result);
        use = button(list, "Use these times", v -> {
            Place.save(this, typed(city), typed(country), chosenMethod, chosenSchool);
            done();
        });
        if (Place.saved(this) && !Place.ASK.equals(Place.builtIn(this))) {
            button(list, "Go back to this build's own times", v -> {
                Place.clear(this);
                done();
            });
        }
        changed();
        if (!Place.needed(this)) {
            city.setText(Place.city(this));
            country.setText(Place.country(this));
        } else {
            guess();
        }
        city.requestFocus();
    }

    @Override
    protected void onDestroy() {
        io.shutdownNow();
        super.onDestroy();
    }

    private void done() {
        getContentResolver().notifyChange(InfoProvider.ITEMS, null);
        Fetch.refreshIfStale(this);
        finish();
    }

    /** A changed choice makes the times shown out of date. */
    private void changed() {
        method.setText("Method: " + METHOD_NAMES[index(chosenMethod)]);
        school.setText("Asr: " + (chosenSchool == 1 ? "Hanafi (later)" : "Standard (Shafi'i, Maliki, Hanbali)"));
        if (use != null) {
            use.setVisibility(View.GONE);
            result.setText("");
        }
    }

    private static int index(int method) {
        for (int i = 0; i < METHODS.length; i++) if (METHODS[i] == method) return i;
        return 0;
    }

    /** The town of the internet connection, to save typing; it can be wrong, so it stays editable. */
    private void guess() {
        io.execute(() -> {
            try {
                JSONObject ip = new JSONObject(get("https://ipwho.is/?fields=success,city,country"));
                if (!ip.optBoolean("success")) return;
                runOnUiThread(() -> {
                    if (typed(city).isEmpty() && typed(country).isEmpty()) {
                        city.setText(ip.optString("city"));
                        country.setText(ip.optString("country"));
                    }
                });
            } catch (Exception ignored) {
                // No guess: the fields stay empty.
            }
        });
    }

    private void check() {
        String c = typed(city), k = typed(country);
        use.setVisibility(View.GONE);
        if (c.isEmpty() || k.isEmpty()) {
            result.setText("Type the city and the country first.");
            return;
        }
        result.setText("Checking…");
        int m = chosenMethod, s = chosenSchool;
        io.execute(() -> {
            String shown;
            boolean found = false;
            try {
                LocalDate today = LocalDate.now();
                Uri uri = Uri.parse("https://api.aladhan.com/v1/timingsByCity/" + today.getDayOfMonth() + "-"
                                + today.getMonthValue() + "-" + today.getYear()).buildUpon()
                        .appendQueryParameter("city", c).appendQueryParameter("country", k)
                        .appendQueryParameter("method", String.valueOf(m)).appendQueryParameter("school", String.valueOf(s))
                        .build();
                JSONObject data = new JSONObject(get(uri.toString())).getJSONObject("data");
                JSONObject t = data.getJSONObject("timings");
                StringBuilder all = new StringBuilder();
                for (String n : new String[] {"Fajr", "Sunrise", "Dhuhr", "Asr", "Maghrib", "Isha"}) {
                    all.append(all.length() == 0 ? "" : "   ").append(n).append(' ').append(t.getString(n).substring(0, 5));
                }
                String zone = data.getJSONObject("meta").optString("timezone");
                shown = c + ", " + k + " today\n" + all + warning(zone);
                found = true;
            } catch (Exception e) {
                shown = "No times for that place. Check the spelling and the internet connection.";
            }
            String text = shown;
            boolean ok = found;
            runOnUiThread(() -> {
                // Only if nothing was changed while it was being looked up.
                if (!c.equals(typed(city)) || !k.equals(typed(country)) || m != chosenMethod || s != chosenSchool) return;
                result.setText(text);
                if (ok) {
                    use.setVisibility(View.VISIBLE);
                    use.requestFocus();
                }
            });
        });
    }

    /** The adhan's alarms follow the TV's own clock, so a different time zone there would sound it at the wrong time. */
    private static String warning(String zone) {
        try {
            if (ZonedDateTime.now(ZoneId.of(zone)).getOffset().equals(ZonedDateTime.now().getOffset())) return "";
            return "\nThe TV's time zone is " + ZoneId.systemDefault().getId() + ", but this place uses " + zone
                    + ". Change it in the TV's date and time settings first.";
        } catch (java.time.DateTimeException e) {
            return "";
        }
    }

    private static String get(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10_000);
        c.setReadTimeout(20_000);
        c.setRequestProperty("User-Agent", "HomeInfo/1.0 (Android TV)");
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] b = new byte[16384];
            for (int n; (n = in.read(b)) > 0; ) buf.write(b, 0, n);
            return buf.toString("UTF-8");
        } finally {
            c.disconnect();
        }
    }

    private static String typed(EditText e) {
        return e.getText().toString().trim();
    }

    private TextView text(String s, int sp, int colour) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(colour);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(4), 0, dp(4));
        return t;
    }

    private EditText field(LinearLayout list, String hint, int action) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        e.setImeOptions(action);
        e.setTextColor(0xFFFFFFFF);
        e.setHintTextColor(0x80FFFFFF);
        e.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            public void onTextChanged(CharSequence s, int a, int b, int c) {
                if (use != null) {
                    use.setVisibility(View.GONE);
                    result.setText("");
                }
            }

            public void afterTextChanged(android.text.Editable s) {
            }
        });
        list.addView(e, new LinearLayout.LayoutParams(dp(420), -2));
        return e;
    }

    private Button button(LinearLayout list, String s, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setOnClickListener(click);
        list.addView(b, new LinearLayout.LayoutParams(dp(420), -2));
        return b;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
